# Centro de misiones en Kubernetes — observabilidad y caos en vivo

Esta carpeta monta el Centro de misiones en un **cluster de Kubernetes local** (hecho con
[kind](https://kind.sigs.k8s.io/)) y le pone encima los **tres pilares de la observabilidad**:
métricas, logs y trazas, todo en Grafana. Después lo rompemos a propósito con `caos.sh` y
miramos cómo **el cluster se arregla solo**.

```
                       ┌──────────────── namespace: mision ────────────────┐
 generador-trafico ──► │ Service centro-misiones ──► 3 pods (2 workers)    │
                       │   /evaluar  /health  /metrics      stdout (JSON)  │
                       └──────┬─────────────────┬──────────────┬───────────┘
              scrape /metrics │       trazas OTLP│         logs │ (Alloy, 1 por nodo)
                              ▼                 ▼              ▼
                         Prometheus           Tempo           Loki
                     (+ kube-state-metrics,     │              │
                       node-exporter, alertas)  │              │
                              └──────────► Grafana ◄───────────┘   Alertmanager ◄── Prometheus
```

## Las piezas, una por una

| Pieza | Qué es | Para qué la usamos |
|---|---|---|
| **kind** | "Kubernetes in Docker": cada nodo es un contenedor Docker | Un cluster de verdad (1 control-plane + 2 workers) en el portátil |
| **Deployment** (`app/10-deployment.yaml`) | "Quiero 3 copias de este pod, siempre" | Si una muere, crea otra. Las reparte entre los 2 workers (`topologySpreadConstraints`) |
| **Probes** | Preguntas periódicas a `/health` | *readiness*: ¿le mando tráfico? *liveness*: ¿lo reinicio? *startup*: dale tiempo a la JVM para arrancar |
| **Service** (`app/20-service.yaml`) | Nombre fijo `centro-misiones.mision:8080` | Reparte las peticiones solo entre pods **listos** |
| **PodDisruptionBudget** (`app/30-pdb.yaml`) | "Nunca menos de 2 disponibles" | En un `drain`, Kubernetes desaloja de a un pod |
| **HPA** (`app/40-hpa.yaml`) + metrics-server | Autoescalado por CPU | Si la CPU pasa del 60 % del request, sube de 3 a 5 réplicas |
| **generador-trafico** (`app/50-…`) | Un pod con `curl` en bucle | 2 misiones por segundo: 60 % aprobadas, 30 % rechazadas, 10 % inválidas |
| **Prometheus** + Operator | Base de datos de métricas | Visita `/metrics` cada 15 s. Lo configuramos con un **ServiceMonitor** |
| **kube-state-metrics** | Traduce el estado de Kubernetes a métricas | Réplicas listas, reinicios, pods por nodo |
| **node-exporter** / **cAdvisor** | Métricas de nodos y contenedores | CPU y memoria por pod y por nodo |
| **PrometheusRule** (`monitoring/alertas.yaml`) | Nuestras 5 alertas | `ServicioCaido`, `ReplicasIncompletas`, `PodReiniciando`, `TasaInvalidasAlta`, `LatenciaP95Alta` |
| **Alertmanager** | Recibe las alertas que disparan | Aquí solo las mostramos; en la vida real mandaría un correo o un Slack |
| **Alloy** (DaemonSet) | Un recolector en cada nodo | Lee los logs de los contenedores (`/var/log/pods`) y los empuja a Loki |
| **Loki** | Base de datos de logs | Como nuestros logs ya son JSON, se filtran por campo: `\| json \| resultado="RECHAZADA"` |
| **Tempo** + agente OpenTelemetry | Base de datos de trazas | El agente Java (en la imagen, activado por `JAVA_TOOL_OPTIONS`) crea una traza por cada petición, **sin tocar el código** |
| **Grafana** | La pantalla | Dashboard *Centro de misiones — salud del cluster* + Explore para logs y trazas |

Todo está configurado **liviano** (1 réplica por herramienta, sin discos persistentes,
retención de 6 h, límites de memoria pequeños) para que quepa en un portátil.

## Levantar y bajar

Necesitas `docker`, `kind`, `kubectl` y `helm` (en Arch: `sudo pacman -S kind helm kubectl`).

```bash
k8s/levantar.sh     # ~5-8 min la primera vez: crea el cluster, construye la imagen, instala todo
k8s/bajar.sh        # borra el cluster entero
```

`levantar.sh` deja abiertos estos accesos (si un puerto está ocupado usa el siguiente libre
+10000, por ejemplo 13000, y te lo avisa):

| Qué | URL |
|---|---|
| Grafana (admin / `mision`) | http://localhost:3000/d/centro-misiones |
| Prometheus | http://localhost:9090 (Status → Targets, Alerts) |
| Alertmanager | http://localhost:9093 |
| El servicio | http://localhost:8080/health |

Los puertos se pueden elegir: `PUERTO_GRAFANA=3001 k8s/levantar.sh`.

> **¿Por qué la imagen no se sube a Docker Hub?** `kind load docker-image` copia la imagen
> directo a los nodos del cluster. Por eso el Deployment usa `imagePullPolicy: IfNotPresent`.

## El dashboard: qué mirar

Arriba, seis números grandes: **réplicas listas** (verde = 3), **deseadas** (las que pide el
HPA), **reinicios** en la última hora, **nodos listos**, **decisiones por minuto** y
**alertas disparadas**. Debajo:

1. **Réplicas y nodos**: listas vs deseadas, cuántos pods hay en cada worker y los reinicios por pod.
2. **Misiones**: decisiones por minuto (verde aprobadas, ámbar rechazadas, rojo inválidas) y latencia p50/p95/p99.
3. **Recursos**: CPU y memoria por pod y por nodo.
4. **Logs, trazas y alertas**: los logs JSON en vivo, la tabla de alertas (`pending` → `FIRING`) y las últimas trazas de `/evaluar`.

**Saltar entre pilares** (lo que más impresiona):

- **Traza → logs**: abre una traza (clic en su ID en la tabla de trazas) → en el span, botón
  *Logs for this span*: muestra los logs **de ese pod** en ese momento.
- **Log → trazas**: en el panel de logs, despliega una línea `mision_evaluada` → botón
  *Ver trazas de esta misión*: busca en Tempo las peticiones con ese `nombre`.

## La demo de caos: cuatro escenas

Deja el dashboard abierto en una mitad de la pantalla y una terminal en la otra.

### Escena 1 — Matar un pod

```bash
k8s/caos.sh matar-pod
```

Borra una réplica al azar. **Qué mirar**: *Réplicas listas* baja de 3 a 2 y en ~10 s vuelve a 3.
*Decisiones por minuto* **no se corta**: el Service manda el tráfico a los pods que quedan.
El Deployment se dio cuenta de que faltaba uno y creó otro con un nombre nuevo.

### Escena 2 — Perder un nodo

```bash
k8s/caos.sh drenar-nodo          # saca a mision-worker2 de servicio
k8s/caos.sh restaurar-nodo       # lo devuelve y reparte otra vez las réplicas
```

`kubectl drain` es lo que se hace antes de apagar un servidor para mantenimiento.
**Qué mirar**: en *Pods listos por nodo* la barra de `mision-worker2` desaparece y la de
`mision-worker` crece. Gracias al **PodDisruptionBudget** los pods se desalojan **de a uno**:
nunca hay menos de 2 listos. *Nodos listos* baja a 2.

### Escena 3 — Pod enfermo

```bash
k8s/caos.sh enfermar
k8s/caos.sh curar                # opcional: cura a mano si no quieres esperar el reinicio
```

Crea el archivo `/tmp/enfermo` dentro de un pod: desde ese momento su `/health` responde
`503 {"estado":"DOWN",…}` (lo programamos en `ServicioMisiones.java` justo para esta escena).
**Qué mirar**:

1. La *readinessProbe* falla → el pod queda `LISTO=false` → el Service deja de mandarle tráfico
   (*Réplicas listas* = 2, alerta `ReplicasIncompletas`).
2. La *livenessProbe* falla 3 veces seguidas (~15 s) → **Kubernetes reinicia el contenedor**.
3. El contenedor nuevo arranca sin el archivo (vive en su disco temporal) → vuelve a estar sano.
4. *Reinicios* sube a 1 y la alerta **`PodReiniciando` pasa a FIRING**.

### Escena 4 — Ráfaga de misiones

```bash
k8s/caos.sh rafaga               # 120 s por defecto;  k8s/caos.sh rafaga 60
```

Un pod lanza miles de peticiones, la mitad inválidas. **Qué mirar**: *Decisiones por minuto*
se dispara, la CPU de los pods sube y el **HPA** pasa las réplicas deseadas de 3 a 5 (los pods
nuevos aparecen repartidos en los dos workers). En los logs llueven `mision_invalida` y la
alerta **`TasaInvalidasAlta` pasa a FIRING**. Al terminar, el HPA vuelve a 3 en 1-2 minutos.

`k8s/caos.sh estado` muestra en cualquier momento nodos, pods, HPA, PDB y alertas.

## Comandos `kubectl` para mostrar en vivo

```bash
kubectl get nodes                                    # los 3 nodos del cluster
kubectl -n mision get pods -o wide -w                # pods y en qué nodo están (-w = en vivo)
kubectl -n mision get deploy,rs,svc,hpa,pdb          # todos los objetos de la app
kubectl -n mision describe pod <pod>                 # eventos: "Liveness probe failed", "Killing"...
kubectl -n mision get events --sort-by=.lastTimestamp | tail -20
kubectl -n mision logs deploy/centro-misiones -f     # logs JSON de una réplica
kubectl -n mision logs <pod> --previous              # logs del contenedor ANTES del reinicio
kubectl top pods -n mision                           # CPU y memoria (viene de metrics-server)
kubectl top nodes
kubectl -n mision get endpointslices                 # qué pods está usando el Service ahora
kubectl get pods -A                                  # todo lo que corre en el cluster
```

Consultas útiles en Grafana → **Explore**:

```text
# Loki: misiones rechazadas
{namespace="mision", app="centro-misiones"} | json | resultado="RECHAZADA"
# Loki: inválidas, con su error
{namespace="mision", nivel="WARN"} | json | line_format "{{.error}}"
# Loki: misiones por minuto según resultado, calculado desde los logs
sum by (resultado) (count_over_time({namespace="mision"} | json | evento="mision_evaluada" [1m]))
# Tempo (TraceQL): peticiones a /evaluar que respondieron 400
{ resource.service.name = "centro-misiones" && span.http.response.status_code = 400 }
# Prometheus: réplicas listas
kube_deployment_status_replicas_ready{namespace="mision"}
```

## Archivos

```
k8s/
├── kind-cluster.yaml            cluster "mision": 1 control-plane + 2 workers
├── imagen/Dockerfile            2 etapas: JDK (compila + pruebas + agente OTel) → JRE, usuario no root
├── app/                         namespace, Deployment, Service, PDB, HPA, generador de tráfico
├── monitoring/
│   ├── kube-prometheus-stack.yaml   valores de Helm (Prometheus, Grafana, datasources Loki/Tempo)
│   ├── loki.yaml  tempo.yaml  alloy.yaml
│   ├── servicemonitor.yaml      Prometheus → /metrics
│   ├── alertas.yaml             PrometheusRule con las 5 alertas
│   └── dashboard/               dashboard JSON + kustomization que lo vuelve ConfigMap
├── levantar.sh  bajar.sh  caos.sh
└── README.md
```

## Si algo falla

- **Poca RAM**: todo el stack usa ~3 GB. Cierra pestañas del navegador. Si no alcanza, el
  plan B es quitar Tempo (`helm -n monitoring uninstall tempo`) o usar el Docker Compose de
  `observabilidad/`.
- **Un pod en `Pending`**: `kubectl describe pod <pod>` explica por qué (casi siempre memoria).
- **Grafana sin datos**: espera 30 s (Prometheus visita cada 15 s) y revisa en Prometheus →
  Status → Targets que `serviceMonitor/mision/centro-misiones` esté **UP**.
- **Se cortó un port-forward**: vuelve a correr `k8s/levantar.sh` (es idempotente) o abre uno a mano:
  `kubectl -n monitoring port-forward svc/kps-grafana 3000:80`.
- **Pendiente conocido**: los logs JSON todavía no incluyen el `traceId`, por eso el enlace
  log → traza busca por nombre de misión. Si `RegistroJson` agregara el `traceId` de la
  petición, el enlace abriría la traza exacta (el datasource ya está configurado para eso).
