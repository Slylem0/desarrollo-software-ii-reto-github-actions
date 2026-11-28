#!/bin/sh
# Generador de tráfico para la demo. Corre dentro de curlimages/curl.
# Mezcla misiones APROBADAS (~60 %), RECHAZADAS (~25 %) e INVÁLIDAS (~15 %).
# Nombres ficticios; ningún dato personal.
OBJETIVO="${OBJETIVO:-http://centro-misiones:8080}"
PAUSA="${PAUSA_SEGUNDOS:-0.5}"
NOMBRES="Aurora Boreal Cometa Nebulosa Orion Pegaso Quasar Vega Lyra Halcon Fenix Atlas Kepler Andromeda Sirio"

azar() { # número pseudoaleatorio entre 0 y $1-1 (sh puro, sin $RANDOM)
  od -An -N2 -tu2 /dev/urandom | tr -d ' ' | awk -v m="$1" '{print $1 % m}'
}
nombre() {
  n=$(azar 15); i=0
  for x in $NOMBRES; do [ "$i" -eq "$n" ] && { echo "$x-$(azar 900)"; return; }; i=$((i+1)); done
}

echo "generador: enviando misiones a $OBJETIVO cada ${PAUSA}s"
while true; do
  tipo=$(azar 100)
  cap=$(( ( $(azar 20) + 5 ) * 100 ))            # 500 .. 2400 kg
  a=$(( $(azar 40) * 10 )); b=$(( $(azar 40) * 10 ))
  if [ "$tipo" -lt 60 ]; then                      # cabe: total <= capacidad
    q="nombre=$(nombre)&capacidad=$cap&cargas=$(( cap / 3 )),$(( cap / 4 ))"
  elif [ "$tipo" -lt 85 ]; then                    # no cabe: total > capacidad
    q="nombre=$(nombre)&capacidad=$cap&cargas=$cap,$(( a + 50 )),$b"
  else                                             # inválida
    case $(azar 3) in
      0) q="nombre=$(nombre)&capacidad=abc&cargas=$a" ;;
      1) q="nombre=$(nombre)&capacidad=-$cap&cargas=$a" ;;
      *) q="nombre=$(nombre)&capacidad=$cap&cargas=$a,-$(( b + 10 ))" ;;
    esac
  fi
  curl -s -o /dev/null -m 3 "$OBJETIVO/evaluar?$q" || echo "generador: el servicio no responde"
  sleep "$PAUSA"
done
