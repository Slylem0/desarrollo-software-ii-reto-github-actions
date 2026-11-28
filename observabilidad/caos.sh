#!/usr/bin/env bash
# =============================================================================
# caos.sh — provoca fallos a propósito para VER cómo reacciona la observabilidad.
#
#   ./observabilidad/caos.sh            # menú de ayuda
#   ./observabilidad/caos.sh demo       # recorrido guiado (pulsa Enter entre pasos)
#
# Requiere que el stack esté levantado:
#   docker compose -f observabilidad/docker-compose.yml up -d --build
# =============================================================================
set -euo pipefail

SERVICIO=centro-misiones
GENERADOR=generador-trafico
PROM="http://localhost:${PUERTO_PROMETHEUS:-9090}"
GRAFANA="http://localhost:${PUERTO_GRAFANA:-3000}"

azul=$'\e[1;34m'; verde=$'\e[1;32m'; rojo=$'\e[1;31m'; ambar=$'\e[1;33m'; gris=$'\e[2m'; fin=$'\e[0m'
titulo() { printf '\n%s▶ %s%s\n' "$azul" "$*" "$fin"; }
nota()   { printf '%s  %s%s\n' "$gris" "$*" "$fin"; }

existe() { docker inspect "$1" >/dev/null 2>&1 || { echo "${rojo}No existe el contenedor $1. ¿Levantaste el stack?${fin}"; exit 1; }; }

# ---------------------------------------------------------------------------
estado() {
  titulo "Contenedores (fíjate en la columna STATUS: healthy / unhealthy / Paused)"
  docker ps -a --filter "label=com.docker.compose.project=centro-control" \
    --format 'table {{.Names}}\t{{.Status}}'
  titulo "Alertas en Prometheus"
  if command -v curl >/dev/null && curl -sf "$PROM/api/v1/alerts" -o /tmp/.caos-alertas.json 2>/dev/null; then
    if command -v python3 >/dev/null; then
      python3 - /tmp/.caos-alertas.json <<'PY'
import json, sys
a = json.load(open(sys.argv[1]))["data"]["alerts"]
if not a: print("  (ninguna: todo en orden)")
for x in a:
    color = "\033[1;31m" if x["state"] == "firing" else "\033[1;33m"
    print(f'  {color}{x["state"]:8}\033[0m {x["labels"]["alertname"]:22} {x["labels"].get("name", "")}')
PY
    else cat /tmp/.caos-alertas.json; echo; fi
    rm -f /tmp/.caos-alertas.json
  else
    nota "No pude consultar $PROM (¿Prometheus caído o sin curl en el host?)."
  fi
  nota "Dashboard: $GRAFANA   ·   Alertas: $PROM/alerts"
}

# El proceso sigue vivo pero NO responde (como un programa colgado).
# Docker ve que el healthcheck falla → "unhealthy". Prometheus no puede leer → up=0.
colgar() {
  existe "$SERVICIO"
  titulo "Congelando el proceso Java (SIGSTOP): vivo pero sin responder"
  # La señal se envía desde el host: el kernel ignora SIGSTOP/SIGKILL dirigidas al
  # PID 1 desde dentro de su propio contenedor (protección del proceso "init").
  docker kill --signal=SIGSTOP "$SERVICIO" >/dev/null
  nota "En ~15 s 'docker ps' mostrará (unhealthy) y la alerta ServicioCaido se disparará."
  nota "Ojo: restart: unless-stopped NO reinicia un contenedor unhealthy; eso lo hace un orquestador (Kubernetes, Swarm)."
  nota "Para volver: $0 reanudar"
}
reanudar() { existe "$SERVICIO"; titulo "Descongelando el proceso (SIGCONT)"; docker kill --signal=SIGCONT "$SERVICIO" >/dev/null || true; }

# docker pause congela todo el contenedor con el cgroup freezer.
pausar()    { existe "$SERVICIO"; titulo "docker pause $SERVICIO"; docker pause "$SERVICIO"; nota "Prometheus no podrá leer /metrics → ServicioCaido. Para volver: $0 despausar"; }
despausar() { existe "$SERVICIO"; titulo "docker unpause $SERVICIO"; docker unpause "$SERVICIO" || true; }

# Detener a mano: Docker NO lo reinicia (unless-stopped respeta tu decisión).
detener()  { existe "$SERVICIO"; titulo "docker stop $SERVICIO"; docker stop "$SERVICIO" >/dev/null; nota "up=0 → ServicioCaido en ~15 s. El generador empezará a quejarse en sus logs. Para volver: $0 arrancar"; }
arrancar() { existe "$SERVICIO"; titulo "docker start $SERVICIO"; docker start "$SERVICIO" >/dev/null; nota "Espera a ver (healthy) en 'docker ps'."; }

# El proceso muere solo (no lo paramos nosotros): la política de reinicio actúa.
estrellar() {
  existe "$SERVICIO"
  titulo "Matando el proceso desde dentro (como si el programa se estrellara)"
  # SIGTERM desde dentro: la JVM tiene manejador de SIGTERM, así que el PID 1 sí la recibe
  # y termina por su cuenta. (Con 'docker kill' Docker lo trataría como parada manual
  # y NO lo reiniciaría.) Usamos el kill integrado de sh: la imagen JRE no trae procps.
  docker exec "$SERVICIO" sh -c 'kill -TERM 1' || true
  nota "Docker lo reinicia solo (restart: unless-stopped). Mira: el Uptime vuelve a 0,"
  nota "'Reinicios por contenedor' sube a 1 y salta la alerta ContenedorReiniciado."
}

# Ráfaga de misiones mal formadas → sube la tasa de inválidas → TasaInvalidasAlta.
rafaga() {
  local n="${1:-300}"
  existe "$GENERADOR"
  titulo "Enviando $n misiones inválidas (capacidad no numérica, negativa o pesos negativos)"
  docker exec -e N="$n" "$GENERADOR" sh -c '
    i=0
    while [ $i -lt $N ]; do
      case $((i % 3)) in
        0) q="nombre=Fantasma-$i&capacidad=mucha&cargas=10" ;;
        1) q="nombre=Fantasma-$i&capacidad=-500&cargas=10" ;;
        *) q="nombre=Fantasma-$i&capacidad=1000&cargas=10,-20" ;;
      esac
      curl -s -o /dev/null -m 2 "http://centro-misiones:8080/evaluar?$q"
      i=$((i+1))
    done'
  nota "Listo. En el panel 'Decisiones por resultado' crece la franja roja;"
  nota "si en el último minuto más del 30 % son inválidas, salta TasaInvalidasAlta (tras 20 s)."
}

recuperar() {
  titulo "Recuperando todo"
  docker unpause "$SERVICIO" >/dev/null 2>&1 || true
  docker kill --signal=SIGCONT "$SERVICIO" >/dev/null 2>&1 || true
  docker start "$SERVICIO" "$GENERADOR" >/dev/null 2>&1 || true
  nota "Esperando a que el servicio vuelva a estar healthy…"
  for _ in $(seq 1 30); do
    [ "$(docker inspect -f '{{.State.Health.Status}}' "$SERVICIO" 2>/dev/null)" = healthy ] && { echo "${verde}  ✔ $SERVICIO healthy${fin}"; return; }
    sleep 2
  done
  echo "${ambar}  Aún no está healthy; revisa 'docker logs $SERVICIO'.${fin}"
}

esperar_enter() { read -r -p "${ambar}  [Enter] para continuar…${fin} " _; }

demo() {
  titulo "DEMO GUIADA — abre $GRAFANA en el proyector"
  estado; esperar_enter
  colgar;  nota "Observa 'docker ps' y el panel Servicio (UP → DOWN)."; esperar_enter; estado; esperar_enter
  reanudar; nota "Vuelve a UP; en ~5-15 s Docker lo marca healthy otra vez."; esperar_enter
  rafaga 300; esperar_enter; estado; esperar_enter
  estrellar; esperar_enter; estado; esperar_enter
  detener; esperar_enter; estado; esperar_enter
  recuperar; estado
}

uso() {
  cat <<EOF
Uso: $0 <acción>

  estado            contenedores (healthy/unhealthy) y alertas activas
  colgar | reanudar congela/descongela el proceso Java → unhealthy + ServicioCaido
  pausar | despausar docker pause/unpause del servicio → ServicioCaido
  detener | arrancar docker stop/start del servicio → ServicioCaido
  estrellar         el proceso muere y Docker lo reinicia → ContenedorReiniciado
  rafaga [N]        N misiones inválidas (300 por defecto) → TasaInvalidasAlta
  recuperar         deshace todo lo anterior
  demo              recorrido guiado paso a paso
EOF
}

case "${1:-}" in
  estado|colgar|reanudar|pausar|despausar|detener|arrancar|estrellar|recuperar|demo) "$1" ;;
  rafaga) rafaga "${2:-300}" ;;
  *) uso ;;
esac
