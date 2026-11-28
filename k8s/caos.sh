#!/usr/bin/env bash
# Demo de caos: rompemos cosas EN VIVO y miramos en Grafana cómo el cluster se recupera solo.
#
#   k8s/caos.sh matar-pod                 Escena 1: borra una réplica al azar
#   k8s/caos.sh drenar-nodo [nodo]        Escena 2: saca un worker de servicio (por defecto mision-worker2)
#   k8s/caos.sh restaurar-nodo [nodo]     ...y lo devuelve, repartiendo otra vez las réplicas
#   k8s/caos.sh enfermar                  Escena 3: un pod empieza a responder /health = DOWN
#   k8s/caos.sh curar                     ...lo cura a mano (si no esperaste al reinicio)
#   k8s/caos.sh rafaga [segundos]         Escena 4: avalancha de misiones (por defecto 120 s)
#   k8s/caos.sh estado                    Muestra pods, nodos, HPA y alertas
set -euo pipefail

NS=mision
APP=app=centro-misiones
CTX=kind-mision
k() { kubectl --context "$CTX" "$@"; }

titulo() { printf '\n\033[1;35m### %s\033[0m\n' "$*"; }
mirar()  { printf '\033[0;36m👀 En Grafana: %s\033[0m\n' "$*"; }

pods() { k -n "$NS" get pods -l "$APP" -o wide; }

pod_al_azar() {
  k -n "$NS" get pods -l "$APP" --field-selector=status.phase=Running \
    -o jsonpath='{range .items[*]}{.metadata.name}{"\n"}{end}' | shuf -n1
}

# Muestra el estado de los pods cada 2 s durante N segundos (sin dejar procesos colgados).
vigilar() {
  local segundos=$1 fin=$((SECONDS + $1))
  while ((SECONDS < fin)); do
    printf '\033[2m--- t+%ss ---\033[0m\n' "$((segundos - (fin - SECONDS)))"
    k -n "$NS" get pods -l "$APP" -o custom-columns='POD:.metadata.name,LISTO:.status.containerStatuses[0].ready,REINICIOS:.status.containerStatuses[0].restartCount,FASE:.status.phase,NODO:.spec.nodeName' --no-headers
    sleep 2
  done
}

alertas() {
  # Le preguntamos a Prometheus a través del API server (proxy del Service), sin depender
  # del port-forward ni de herramientas dentro del contenedor. ALERTS es una serie más.
  k get --raw '/api/v1/namespaces/monitoring/services/kps-prometheus:9090/proxy/api/v1/query?query=ALERTS%7Balertname!~%22Watchdog%7CInfoInhibitor%22%7D' \
    | grep -o '"alertname":"[^"]*","alertstate":"[^"]*"' \
    | sed -E 's/"alertname":"([^"]*)","alertstate":"([^"]*)"/  \2\t\1/' | sort | uniq -c \
    | sed -E 's/^ *([0-9]+) +/  /; s/$//' || true
  k get --raw '/api/v1/namespaces/monitoring/services/kps-prometheus:9090/proxy/api/v1/query?query=ALERTS%7Balertname!~%22Watchdog%7CInfoInhibitor%22%7D' \
    | grep -q '"alertname"' || echo "  (sin alertas activas)"
}

case "${1:-ayuda}" in
  matar-pod)
    titulo "Escena 1 — Matar un pod"
    victima=$(pod_al_azar)
    echo "Antes:"; pods
    echo; echo "💥 kubectl delete pod $victima"
    k -n "$NS" delete pod "$victima" --wait=false
    mirar "'Réplicas listas' baja de 3 a 2 y vuelve a 3. El tráfico NO se corta: el Service
          solo manda peticiones a los pods listos y el Deployment crea un reemplazo."
    vigilar 30
    k -n "$NS" rollout status deploy/centro-misiones --timeout=90s
    ;;

  drenar-nodo)
    nodo=${2:-mision-worker2}
    titulo "Escena 2 — Perder un nodo ($nodo)"
    echo "Antes:"; pods
    echo; echo "💥 kubectl drain $nodo --ignore-daemonsets --delete-emptydir-data"
    mirar "'Pods listos por nodo': todo se muda al otro worker. El PodDisruptionBudget
          (minAvailable: 2) obliga a desalojar de a uno: nunca quedan menos de 2 listas."
    k drain "$nodo" --ignore-daemonsets --delete-emptydir-data --timeout=180s
    k -n "$NS" rollout status deploy/centro-misiones --timeout=120s
    echo; echo "Después:"; pods
    echo; echo "Para devolverlo:  k8s/caos.sh restaurar-nodo $nodo"
    ;;

  restaurar-nodo)
    nodo=${2:-mision-worker2}
    titulo "Restaurar el nodo $nodo"
    k uncordon "$nodo"
    # Kubernetes no mueve pods que ya están sanos. Un rollout restart los recrea
    # de a uno (maxUnavailable: 0) y el topologySpreadConstraint los reparte otra vez.
    echo "Reparto las réplicas otra vez entre los dos workers (rollout restart, sin cortar el servicio)…"
    k -n "$NS" rollout restart deploy/centro-misiones
    k -n "$NS" rollout status deploy/centro-misiones --timeout=180s
    pods
    ;;

  enfermar)
    titulo "Escena 3 — Pod enfermo"
    victima=$(pod_al_azar)
    echo "💉 Enfermo a $victima: creo /tmp/enfermo y su /health empieza a responder 503 DOWN"
    k -n "$NS" exec "$victima" -- sh -c 'touch "${ARCHIVO_ENFERMO:-/tmp/enfermo}"'
    k -n "$NS" exec "$victima" -- bash -c 'exec 3<>/dev/tcp/127.0.0.1/8080; printf "GET /health HTTP/1.0\r\n\r\n" >&3; cat <&3' 2>/dev/null | tail -1 || true
    echo
    mirar "La readinessProbe falla al instante → LISTO=false (el Service deja de mandarle tráfico).
          La livenessProbe falla 3 veces (~15 s) → Kubernetes REINICIA el contenedor.
          'Reinicios' sube y la alerta PodReiniciando pasa a FIRING."
    vigilar 45
    echo; echo "Alertas:"; alertas
    ;;

  curar)
    titulo "Curar todos los pods"
    for p in $(k -n "$NS" get pods -l "$APP" -o jsonpath='{.items[*].metadata.name}'); do
      k -n "$NS" exec "$p" -- sh -c 'rm -f "${ARCHIVO_ENFERMO:-/tmp/enfermo}"' && echo "  $p sano"
    done
    ;;

  rafaga)
    segundos=${2:-120}
    titulo "Escena 4 — Ráfaga de misiones ($segundos s)"
    k -n "$NS" delete pod rafaga --ignore-not-found --wait=true >/dev/null
    # 6 procesos curl, cada uno con 8 conexiones en paralelo (-Z) = 48 peticiones a la vez.
    # Los "globs" de curl ([1-300]) generan 300 URLs por vuelta. La mitad son inválidas
    # (capacidad=cero) a propósito, para disparar la alerta TasaInvalidasAlta.
    k -n "$NS" run rafaga --image=curlimages/curl:8.15.0 --image-pull-policy=IfNotPresent \
      --restart=Never --labels=app=rafaga \
      --overrides='{"spec":{"securityContext":{"runAsNonRoot":true,"runAsUser":100}}}' \
      --command -- sh -c "
        URL=http://centro-misiones.mision.svc:8080/evaluar
        fin=\$((\$(date +%s) + $segundos))
        for w in 1 2 3 4 5 6; do
          ( while [ \$(date +%s) -lt \$fin ]; do
              curl -s -Z --parallel-max 8 -o /dev/null \"\$URL?nombre=Rafaga[1-300]&capacidad=1000&cargas=300,400\" \
                                   \"\$URL?nombre=Rafaga[1-300]&capacidad=cero&cargas=1\"
            done ) &
        done
        wait"
    mirar "'Decisiones por minuto' se dispara, la CPU por pod sube y el HPA agrega réplicas
          (deseadas 3 → 5). En los logs aparecen montones de mision_invalida y la alerta
          TasaInvalidasAlta pasa a FIRING. Al terminar, el HPA vuelve a 3 (~1-2 min)."
    fin=$((SECONDS + segundos))
    while ((SECONDS < fin)); do
      k -n "$NS" get hpa centro-misiones --no-headers \
        -o custom-columns='HPA:.metadata.name,CPU_ACTUAL:.status.currentMetrics[0].resource.current.averageUtilization,OBJETIVO:.spec.metrics[0].resource.target.averageUtilization,REPLICAS:.status.currentReplicas,DESEADAS:.status.desiredReplicas'
      sleep 10
    done
    k -n "$NS" delete pod rafaga --ignore-not-found --wait=false >/dev/null
    echo; echo "Alertas:"; alertas
    pods
    ;;

  estado)
    titulo "Estado"
    k get nodes
    echo; pods
    echo; k -n "$NS" get hpa,pdb
    echo; echo "Alertas:"; alertas
    ;;

  *)
    sed -n '2,11p' "$0" | sed 's/^# \{0,1\}//'
    ;;
esac
