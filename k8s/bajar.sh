#!/usr/bin/env bash
# Apaga todo: cierra los port-forwards y borra el cluster kind "mision" (con todo lo que tiene).
# La imagen centro-misiones:k8s queda en Docker, así la próxima vez levantar.sh es más rápido.
set -euo pipefail
CLUSTER=mision
ESTADO="${XDG_RUNTIME_DIR:-/tmp}/mision-k8s"

echo "==> Cerrando port-forwards"
for pidfile in "$ESTADO"/*.pid; do
  [[ -e "$pidfile" ]] || continue
  kill -- -"$(cat "$pidfile")" 2>/dev/null || true
  rm -f "$pidfile"
done

echo "==> Borrando el cluster kind '$CLUSTER'"
if kind get clusters 2>/dev/null | grep -qx "$CLUSTER"; then
  kind delete cluster --name "$CLUSTER"
else
  echo "    no existe, nada que borrar"
fi
echo "Listo."
