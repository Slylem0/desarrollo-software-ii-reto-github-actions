# Observabilidad del Centro de control de misiones

Con **un solo comando** se levantan el servicio y todo lo necesario para ver, en vivo, si está sano, qué
decide y cuántos recursos gasta cada contenedor. Después rompemos cosas a propósito (`caos.sh`) y vemos
cómo reacciona todo.

```bash
docker compose -f observabilidad/docker-compose.yml up -d --build
```

> La primera vez tarda unos minutos: Gradle compila y **corre las pruebas** dentro de Docker.
> Si una prueba falla, la imagen no se construye.

Para apagarlo y borrar los datos guardados:

```bash
docker compose -f observabilidad/docker-compose.yml down -v
```

---

## 1. Las piezas

```
                ┌───────────────────┐  GET /evaluar   ┌──────────────────┐
                │ generador-trafico │ ──────────────▶ │  centro-misiones │◀── healthcheck de Docker
                │   (curl en bucle) │                 │  (Java, :8080)   │    (SaludCheck → /health)
                └───────────────────┘                 └────────┬─────────┘
                                                               │ GET /metrics cada 5 s
┌──────────┐  lee cgroups de cada contenedor  ┌──────────┐     ▼
│ cAdvisor │ ◀─────────────────────────────── │Prometheus│ ── evalúa alertas
│  (:8081) │ ───────── /metrics cada 5 s ───▶ │  (:9090) │
└──────────┘                                  └────┬─────┘
                                                   │ consultas PromQL
                                              ┌────▼─────┐
                                              │ Grafana  │  ← lo que se proyecta
                                              │  (:3000) │
                                              └──────────┘
```

| Pieza | Qué hace | Analogía |
|---|---|---|
| **centro-misiones** | Nuestro programa en modo servicio HTTP. Evalúa misiones (`/evaluar`), dice si está vivo (`/health`) y publica sus números (`/metrics`). | La nave |
| **generador-trafico** | Un contenedor con `curl` que manda misiones sin parar: ~60 % aprobadas, ~25 % rechazadas y ~15 % inválidas, con nombres ficticios. Así el tablero tiene vida. Arranca solo cuando el servicio está `healthy`. | Los pilotos de prueba |
| **cAdvisor** | Mide CPU, memoria, red y hora de arranque **de cada contenedor** leyendo los *cgroups* del kernel. No hace falta tocar el código. | El médico que toma el pulso a cada contenedor |
| **Prometheus** | Cada 5 s visita `/metrics` del servicio y de cAdvisor, guarda los números con su hora y revisa las reglas de alerta. | La caja negra |
| **Grafana** | Dibuja el tablero a partir de consultas a Prometheus. La fuente de datos y el tablero se cargan solos al arrancar (*provisioning*). | La pantalla del centro de control |

## 2. URLs

| Qué | URL | Notas |
|---|---|---|
| Dashboard | <http://localhost:3000> | Se entra **sin login** como *Viewer*. Para editar: `admin` / `admin`. |
| Prometheus | <http://localhost:9090> | Pestaña **Alerts** para ver las alertas; **Status → Targets** para ver si cada objetivo está `UP`. |
| cAdvisor | <http://localhost:8081> | Interfaz propia con gráficas por contenedor. |
| Servicio | <http://localhost:8080/health> · <http://localhost:8080/metrics> | Prueba: <http://localhost:8080/evaluar?nombre=Aurora&capacidad=1000&cargas=400,600> |

¿Algún puerto ocupado? Todos se pueden cambiar con variables de entorno:

```bash
PUERTO_GRAFANA=3001 PUERTO_SERVICIO=8085 docker compose -f observabilidad/docker-compose.yml up -d
```

Variables: `PUERTO_SERVICIO` (8080), `PUERTO_PROMETHEUS` (9090), `PUERTO_GRAFANA` (3000), `PUERTO_CADVISOR` (8081).

## 3. Qué mirar en el dashboard "Centro de control — salud de la misión"

Se refresca cada 5 s y muestra los últimos 15 minutos.

1. **Estado**: el semáforo **UP/DOWN**, el *uptime* (vuelve a 0 si el contenedor se reinicia), las misiones
   totales, el **% de aprobadas**, misiones por segundo y cuántas alertas están disparadas.
2. **Decisiones de misión**: las barras apiladas de aprobadas (verde), rechazadas (ámbar) e inválidas (rojo); la
   **latencia p50/p95** (la p95 significa que "el 95 % de las evaluaciones tarda menos que esto"); el indicador de
   **ocupación** de la última misión (más de 100 % = no despega) y las respuestas HTTP por ruta y código.
3. **Contenedores (cAdvisor)**: CPU, memoria, red y **reinicios** de cada contenedor del stack.
4. **JVM**: memoria *heap* usada frente a la máxima, e hilos activos del proceso Java.
5. **Alertas**: una línea de tiempo (ámbar = pendiente, rojo = disparada) y la tabla de alertas activas. Cuando
   una alerta se dispara, además aparece una marca vertical roja en las gráficas.

## 4. Alertas configuradas (`prometheus/alertas.yml`)

| Alerta | Se dispara cuando… | Espera (`for:`) |
|---|---|---|
| **ServicioCaido** | Prometheus no puede leer `/metrics` (`up == 0`) | 15 s |
| **TasaInvalidasAlta** | Más del 30 % de las misiones del último minuto son inválidas | 20 s |
| **LatenciaP95Alta** | La p95 de la evaluación supera 50 ms | 30 s |
| **MemoriaContenedorAlta** | Un contenedor usa más del 80 % de su límite de memoria (el servicio tiene `mem_limit: 512m`) | 30 s |
| **ContenedorReiniciado** | La hora de arranque de un contenedor cambió en los últimos 5 min | inmediata |

El `for:` evita falsas alarmas: la condición tiene que cumplirse **todo ese tiempo seguido**. Mientras tanto
la alerta está *pending* (ámbar) y después pasa a *firing* (rojo). En producción se usan minutos; aquí son
segundos para que se vea en la demo.

## 5. Modo caos: `caos.sh`

```bash
./observabilidad/caos.sh            # lista de acciones
./observabilidad/caos.sh demo       # recorrido guiado; pulsa Enter entre pasos
```

| Acción | Qué hace | Qué deberías ver |
|---|---|---|
| `estado` | Muestra los contenedores y las alertas activas | — |
| `colgar` / `reanudar` | Congela el proceso Java (SIGSTOP): sigue vivo pero no responde | En ~15 s `docker ps` dice **(unhealthy)**, el semáforo pasa a **DOWN** y se dispara **ServicioCaido** |
| `pausar` / `despausar` | `docker pause` del servicio | **ServicioCaido** |
| `detener` / `arrancar` | `docker stop` del servicio | **ServicioCaido**; el generador se queja en `docker logs generador-trafico` |
| `estrellar` | El proceso termina solo (SIGTERM desde dentro) | Docker lo **reinicia** solo, el *uptime* vuelve a 0, sube "Reinicios" y salta **ContenedorReiniciado** |
| `rafaga [N]` | Manda N misiones inválidas (300 por defecto) | Crece la franja roja y salta **TasaInvalidasAlta** |
| `recuperar` | Deshace todo y espera a que vuelva `healthy` | Todo en verde |

Dos detalles que vale la pena contar en la presentación:

- **`unhealthy` no significa "reiniciado".** Con `restart: unless-stopped`, Docker reinicia un contenedor cuyo
  proceso **termina**, pero **no** uno que está `unhealthy`. Reemplazar contenedores enfermos es trabajo de un
  orquestador como Kubernetes o Swarm. Por eso `colgar` y `estrellar` se comportan distinto.
- **Si lo paras tú, Docker no lo levanta.** Con `docker stop` (o `docker kill`), Docker entiende que lo
  detuviste a propósito y respeta tu decisión. Por eso `estrellar` hace que el proceso termine desde dentro.

## 6. Healthcheck, métrica y log: ¿en qué se diferencian?

Son tres formas de responder "¿cómo está el sistema?", cada una a una pregunta distinta:

| | **Healthcheck** | **Métrica** | **Log** |
|---|---|---|---|
| Pregunta | ¿Está vivo **ahora**? | ¿Cuánto / qué tan rápido, **a lo largo del tiempo**? | ¿Qué pasó **exactamente** en este evento? |
| Forma | Sí/no (código de salida 0 o 1) | Un número con hora (contador, gauge, histograma) | Una línea de texto (aquí, JSON) por evento |
| Quién lo usa | Docker (o un orquestador) para decidir | Prometheus + Grafana para gráficas y alertas | Una persona investigando un caso concreto |
| En este proyecto | `SaludCheck` llama a `/health` cada 5 s | `/metrics`: `misiones_evaluadas_total`, `mision_evaluacion_segundos`… | `docker logs centro-misiones`: `{"evento":"mision_evaluada",…}` |
| Ejemplo | "unhealthy desde hace 15 s" | "el 20 % de las misiones del último minuto fue inválida" | "la misión Vega-42 se rechazó con 1450 kg de 1200" |

Regla para recordarlo: **el healthcheck avisa, la métrica cuantifica y el log explica.**

Para ver los logs del servicio en vivo:

```bash
docker logs -f centro-misiones
```

## 7. Archivos

```
observabilidad/
├── Dockerfile                  # 2 etapas: compila y prueba con JDK; ejecuta con JRE como usuario sin root
├── Dockerfile.dockerignore     # solo envía a Docker lo que el build necesita
├── docker-compose.yml          # las 5 piezas, puertos configurables
├── generador.sh                # bucle de curl del generador de tráfico
├── caos.sh                     # demo de fallos
├── prometheus/
│   ├── prometheus.yml          # qué leer y cada cuánto (5 s)
│   └── alertas.yml             # reglas de alerta
└── grafana/
    ├── provisioning/           # fuente de datos y proveedor de dashboards (se cargan solos)
    └── dashboards/centro-control.json
```

## 8. Problemas comunes

- **"port is already allocated"**: cambia el puerto con la variable correspondiente (sección 2).
- **El dashboard sale vacío en "Contenedores"**: cAdvisor necesita acceso de solo lectura a `/sys`, `/var/lib/docker`
  y `/var/run`, y modo privilegiado. Funciona en Linux con Docker Engine. En Docker Desktop (Mac/Windows) puede
  mostrar menos datos.
- **El generador no arranca**: espera a que `centro-misiones` esté `healthy`. Revisa `docker logs centro-misiones`.
- **Validar la configuración sin levantar nada**:
  ```bash
  docker compose -f observabilidad/docker-compose.yml config -q
  docker run --rm -v "$PWD/observabilidad/prometheus:/etc/prometheus:ro" --entrypoint promtool \
    prom/prometheus:v3.5.0 check config /etc/prometheus/prometheus.yml
  ```
