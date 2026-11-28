#!/usr/bin/env bash
# Levanta TODO el Centro de misiones en Kubernetes local (kind) con un solo comando:
#   cluster de 3 nodos -> imagen de la app -> métricas, logs y trazas -> la app -> port-forwards.
#
# Uso:  k8s/levantar.sh
# Se puede correr varias veces: si algo ya existe, lo actualiza (helm upgrade / kubectl apply).
#
# Variables opcionales (por si un puerto está ocupado en tu computador):
#   PUERTO_GRAFANA=3000  PUERTO_PROMETHEUS=9090  PUERTO_SERVICIO=8080  PUERTO_ALERTMANAGER=9093
set -euo pipefail

CLUSTER=mision
IMAGEN=centro-misiones:k8s
IMAGEN_CURL=curlimages/curl:8.15.0
RAIZ="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
K8S="$RAIZ/k8s"
ESTADO="${XDG_RUNTIME_DIR:-/tmp}/mision-k8s"   # aquí guardamos los PID de los port-forwards

# Versiones fijas de los charts: así la demo sale igual hoy y el día de la presentación.
V_KPS=94.2.0          # kube-prometheus-stack
V_LOKI=7.7.0
V_TEMPO=1.24.4
V_ALLOY=1.16.0
V_METRICS_SERVER=3.14.0

paso() { printf '\n\033[1;36m==> %s\033[0m\n' "$*"; }
info() { printf '    %s\n' "$*"; }

# --- 0. Herramientas -------------------------------------------------------
paso "Comprobando herramientas"
for herramienta in docker kind kubectl helm; do
  command -v "$herramienta" >/dev/null || { echo "Falta '$herramienta'. Instálalo y vuelve a intentar." >&2; exit 1; }
done
docker info >/dev/null 2>&1 || { echo "Docker no responde. ¿Está iniciado?" >&2; exit 1; }
info "docker, kind, kubectl y helm listos"

# --- 1. Cluster ------------------------------------------------------------
paso "Cluster kind '$CLUSTER' (1 control-plane + 2 workers)"
if kind get clusters 2>/dev/null | grep -qx "$CLUSTER"; then
  info "ya existe, lo reutilizo"
else
  kind create cluster --config "$K8S/kind-cluster.yaml"
fi
kubectl config use-context "kind-$CLUSTER" >/dev/null
kubectl wait --for=condition=Ready nodes --all --timeout=180s

# --- 2. Imagen -------------------------------------------------------------
paso "Construyendo la imagen $IMAGEN (compila y corre las pruebas adentro)"
# --provenance=false: sin "attestation manifest". Con el almacén containerd de Docker,
# ese manifiesto extra hace fallar a kind load ("content digest ... not found").
docker build --provenance=false -f "$K8S/imagen/Dockerfile" -t "$IMAGEN" "$RAIZ"
docker image inspect "$IMAGEN_CURL" >/dev/null 2>&1 || docker pull "$IMAGEN_CURL"
paso "Cargando imágenes en los nodos (kind load: sin registro de por medio)"
# Exportamos solo la plataforma del equipo (docker save --platform) y la cargamos como
# archivo: evita el mismo error con imágenes multi-arquitectura como la de curl.
PLATAFORMA="linux/$(docker version --format '{{.Server.Arch}}')"
TMP_IMG=$(mktemp -d)
trap 'rm -rf -- "$TMP_IMG"' EXIT
for img in "$IMAGEN" "$IMAGEN_CURL"; do
  docker save --platform "$PLATAFORMA" -o "$TMP_IMG/imagen.tar" "$img"
  kind load image-archive "$TMP_IMG/imagen.tar" --name "$CLUSTER"
done

# --- 3. Repos de Helm ------------------------------------------------------
paso "Repositorios de Helm"
helm repo add prometheus-community https://prometheus-community.github.io/helm-charts --force-update >/dev/null
helm repo add grafana https://grafana.github.io/helm-charts --force-update >/dev/null
helm repo add metrics-server https://kubernetes-sigs.github.io/metrics-server/ --force-update >/dev/null
helm repo update >/dev/null
info "prometheus-community, grafana, metrics-server"

# --- 4. metrics-server (lo necesita el HPA para leer la CPU de los pods) ----
# Como todo el monitoreo, va al control-plane: así drenar un worker no deja ciego al HPA.
paso "metrics-server"
# En kind los kubelets usan certificados autofirmados: --kubelet-insecure-tls lo permite.
helm upgrade --install metrics-server metrics-server/metrics-server --version "$V_METRICS_SERVER" \
  -n kube-system \
  --set 'args={--kubelet-insecure-tls,--metric-resolution=15s}' \
  --set resources.requests.cpu=20m --set resources.requests.memory=32Mi \
  --set resources.limits.memory=96Mi \
  --set-json 'nodeSelector={"node-role.kubernetes.io/control-plane":""}' \
  --set-json 'tolerations=[{"key":"node-role.kubernetes.io/control-plane","operator":"Exists","effect":"NoSchedule"}]'

# --- 5. Observabilidad -----------------------------------------------------
kubectl create namespace monitoring --dry-run=client -o yaml | kubectl apply -f - >/dev/null
paso "kube-prometheus-stack (Prometheus, Alertmanager, Grafana, kube-state-metrics, node-exporter)"
helm upgrade --install kps prometheus-community/kube-prometheus-stack --version "$V_KPS" \
  -n monitoring -f "$K8S/monitoring/kube-prometheus-stack.yaml" --wait --timeout 10m

paso "Loki (logs), Tempo (trazas) y Alloy (recolector de logs en cada nodo)"
helm upgrade --install loki grafana/loki --version "$V_LOKI" -n monitoring -f "$K8S/monitoring/loki.yaml"
helm upgrade --install tempo grafana/tempo --version "$V_TEMPO" -n monitoring -f "$K8S/monitoring/tempo.yaml"
helm upgrade --install alloy grafana/alloy --version "$V_ALLOY" -n monitoring -f "$K8S/monitoring/alloy.yaml"

# --- 6. La app -------------------------------------------------------------
paso "Centro de misiones (namespace mision)"
YA_EXISTIA=$(kubectl -n mision get deploy centro-misiones -o name 2>/dev/null || true)
kubectl apply -f "$K8S/app/"
kubectl apply -f "$K8S/monitoring/servicemonitor.yaml" -f "$K8S/monitoring/alertas.yaml"
kubectl apply -k "$K8S/monitoring/dashboard"
if [[ -n "$YA_EXISTIA" ]]; then
  # La etiqueta de la imagen no cambia (:k8s), así que forzamos que los pods usen la recién cargada.
  info "el Deployment ya existía: reinicio ordenado para usar la imagen nueva"
  kubectl -n mision rollout restart deploy/centro-misiones
fi

# --- 7. Esperar a que todo esté listo --------------------------------------
paso "Esperando a que todo esté Ready"
kubectl -n mision rollout status deploy/centro-misiones --timeout=180s
kubectl -n mision rollout status deploy/generador-trafico --timeout=120s
kubectl -n monitoring rollout status statefulset/loki --timeout=300s
kubectl -n monitoring rollout status statefulset/tempo --timeout=300s
kubectl -n monitoring rollout status daemonset/alloy --timeout=300s
# No usamos "kubectl wait --all": falla si un pod desaparece mientras espera
# (pasa a menudo: el HPA o un rollout borran pods). Preguntamos cada 5 s.
pods_no_listos() {
  kubectl get pods -A --field-selector=status.phase!=Succeeded --no-headers 2>/dev/null \
    | awk '{split($3, r, "/"); if (r[1] != r[2] || $4 != "Running") print "      " $1 "/" $2 " " $3 " " $4}'
}
limite=$((SECONDS + 300))
while pendientes=$(pods_no_listos) && [[ -n "$pendientes" ]]; do
  if ((SECONDS > limite)); then
    echo "Estos pods no quedaron listos en 5 minutos:" >&2; echo "$pendientes" >&2
    echo "Revisa con: kubectl describe pod -n <namespace> <pod>" >&2
    exit 1
  fi
  sleep 5
done
info "todos los pods Running y Ready"
echo
kubectl -n mision get pods -o wide

# --- 8. Port-forwards ------------------------------------------------------
# kubectl port-forward se corta si el pod de destino muere (¡y en la demo los matamos!),
# por eso cada uno corre dentro de un bucle que lo vuelve a abrir.
puerto_libre() {  # puerto_libre <preferido> -> imprime el preferido o el siguiente libre
  local p=$1
  while ss -ltnH "sport = :$p" 2>/dev/null | grep -q .; do p=$((p + 10000)); done
  echo "$p"
}
reenviar() {  # reenviar <nombre> <recurso> <puerto-local> <puerto-remoto>
  local nombre=$1 recurso=$2 local_=$3 remoto=$4
  setsid nohup bash -c "while true; do kubectl --context kind-$CLUSTER port-forward --address 127.0.0.1 $recurso $local_:$remoto; sleep 1; done" \
    >"$ESTADO/$nombre.log" 2>&1 &
  echo $! >"$ESTADO/$nombre.pid"
}

paso "Port-forwards"
mkdir -p "$ESTADO"
for pidfile in "$ESTADO"/*.pid; do  # cerrar los de una ejecución anterior
  [[ -e "$pidfile" ]] || continue
  kill -- -"$(cat "$pidfile")" 2>/dev/null || true
  rm -f "$pidfile"
done
sleep 1
P_GRAFANA=$(puerto_libre "${PUERTO_GRAFANA:-3000}")
P_PROM=$(puerto_libre "${PUERTO_PROMETHEUS:-9090}")
P_SERV=$(puerto_libre "${PUERTO_SERVICIO:-8080}")
P_AM=$(puerto_libre "${PUERTO_ALERTMANAGER:-9093}")
reenviar grafana       "-n monitoring svc/kps-grafana"      "$P_GRAFANA" 80
reenviar prometheus    "-n monitoring svc/kps-prometheus"   "$P_PROM"    9090
reenviar alertmanager  "-n monitoring svc/kps-alertmanager" "$P_AM"      9093
reenviar servicio      "-n mision svc/centro-misiones"      "$P_SERV"    8080
sleep 3

cat <<EOF

$(printf '\033[1;32m')Listo. El Centro de misiones corre en Kubernetes.$(printf '\033[0m')

  Grafana        http://localhost:$P_GRAFANA   (usuario admin / clave mision)
     Dashboard   http://localhost:$P_GRAFANA/d/centro-misiones
  Prometheus     http://localhost:$P_PROM     (Status > Targets, Alerts)
  Alertmanager   http://localhost:$P_AM
  Servicio       http://localhost:$P_SERV/health
                 http://localhost:$P_SERV/evaluar?nombre=Aurora&capacidad=1000&cargas=400,600

  Caos:          k8s/caos.sh matar-pod | drenar-nodo | restaurar-nodo | enfermar | curar | rafaga
  Apagar todo:   k8s/bajar.sh
EOF
for p in "$P_GRAFANA:${PUERTO_GRAFANA:-3000}" "$P_PROM:${PUERTO_PROMETHEUS:-9090}" "$P_SERV:${PUERTO_SERVICIO:-8080}" "$P_AM:${PUERTO_ALERTMANAGER:-9093}"; do
  [[ "${p%%:*}" == "${p##*:}" ]] || echo "  (Aviso: el puerto ${p##*:} estaba ocupado; usé ${p%%:*}.)"
done
