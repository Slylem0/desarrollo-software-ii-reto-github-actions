# Challenge: Centro de control de misiones · Grupo 10

[![CI](https://github.com/Slylem0/desarrollo-software-ii-reto-github-actions/actions/workflows/ci.yml/badge.svg?branch=equipo/mision)](https://github.com/Slylem0/desarrollo-software-ii-reto-github-actions/actions/workflows/ci.yml)
![Java 21](https://img.shields.io/badge/Java-21-orange)
![Docker](https://img.shields.io/badge/Docker-2%20etapas-blue)
![Kubernetes](https://img.shields.io/badge/Kubernetes-kind%203%20nodos-326ce5)

> **Entrega del Grupo 10** en la rama `equipo/mision`. Pull Request: [#1](https://github.com/Slylem0/desarrollo-software-ii-reto-github-actions/pull/1) · commit verificado por CI: `f396c32`.
> El enunciado original de la docente se conserva más abajo, a partir de [Proyecto base](#proyecto-base).

**En una frase:** completamos el centro de control para que decida si la carga de una misión cabe en la nave. Lo cubrimos con pruebas, lo automatizamos con GitHub Actions, lo empaquetamos en Docker y le agregamos observabilidad completa: salud, métricas, logs y trazas, en Docker Compose y en un cluster de Kubernetes que se recupera solo cuando lo rompemos.

| Parte del reto | Estado | Dónde |
|---|---|---|
| 2 · Regla de capacidad | ✅ | [`EvaluadorMision.java`](src/main/java/EvaluadorMision.java) |
| 3 · Pruebas automatizadas | ✅ 17 pruebas en verde | [`src/test/java/`](src/test/java) |
| 4 · GitHub Actions | ✅ workflow verde y reporte como artefacto | [`.github/workflows/ci.yml`](.github/workflows/ci.yml) |
| 5 · Docker | ✅ imagen de 2 etapas | [`Dockerfile`](Dockerfile) |
| 6 · API NASA | ✅ consulta real y caso sin red | [API NASA](#api-nasa-lo-que-observamos) |
| 7 · Entrega y ficha | ✅ | [Ficha de evidencias](#ficha-de-evidencias) |
| Extra · Compartir la imagen | ✅ `.tar` en [Google Drive](https://drive.google.com/file/d/1Rc-DtlBPl_3Db3mo2JS19Ut8uGQZBrRs/view?usp=sharing) | [Ficha](#ficha-de-evidencias) |
| Extra · Observabilidad | ✅ Docker Compose + Kubernetes | [Observabilidad](#observabilidad-extensión) |

## Equipo y reparto

| Integrante | Parte | Archivos | Explica en la presentación |
|---|---|---|---|
| **Devia-07** | Regla de capacidad y pruebas (secciones 2 y 3) | `EvaluadorMision.java`, `EvaluadorMisionTest.java` | Por qué se suma con `long` y qué riesgo cubre cada prueba |
| **Kesrigo01** | GitHub Actions y Dockerfile (secciones 4 y 5) | `.github/workflows/ci.yml`, `Dockerfile`, `.dockerignore` | Por qué `if: always()` y la diferencia entre imagen y contenedor |
| **Slylem0** | API NASA (sección 6), observabilidad, compartir la imagen y este README | `ServicioMisiones.java`, `Metricas.java`, `RegistroJson.java`, `SaludCheck.java`, `observabilidad/`, `k8s/` | Servidor local en la prueba frente a API real; salud, métrica y log; demo de caos |

## Arquitectura

```mermaid
flowchart LR
  subgraph App["Centro de control (Java 21)"]
    CLI["CentroControl<br/>consola"] --> EV["EvaluadorMision<br/>regla de capacidad"]
    SRV["ServicioMisiones<br/>--servicio :8080"] --> EV
    CLI --> GAL["GaleriaNasa<br/>HttpClient GET"]
    SRV --> MET["Metricas<br/>/metrics"]
    SRV --> LOG["RegistroJson<br/>logs JSON"]
  end
  GAL -- "HTTPS 200 / error" --> NASA[("API NASA<br/>images-api.nasa.gov")]
  GH["GitHub Actions<br/>Java 21 · gradle test"] -. "push / PR" .-> App
  MET -- "scrape" --> PROM[("Prometheus")]
  LOG -- "Alloy" --> LOKI[("Loki")]
  SRV -- "OTLP" --> TEMPO[("Tempo")]
  PROM --> GRAF["Grafana"]
  LOKI --> GRAF
  TEMPO --> GRAF
```

La **regla** es una sola clase, y la usan tanto la consola como el servicio HTTP. La **galería** de NASA es informativa y no participa en la decisión. La **observabilidad** observa al servicio desde afuera: nada de eso cambia cómo se decide una misión.

## Cómo ejecutarlo

Requisitos: Java 21 o superior, Git, Docker e internet para la primera descarga de Gradle y para la consulta real a NASA. Para Kubernetes también se necesitan `kind`, `kubectl` y `helm`.

### 1. Consola y pruebas

```bash
chmod +x gradlew
./gradlew clean test          # pruebas; reporte en build/reports/tests/test/index.html
./gradlew classes
java -cp build/classes/java/main CentroControl Aurora 1000 400 600   # APROBADA
java -cp build/classes/java/main CentroControl Aurora 1000 400 601   # RECHAZADA
java -cp build/classes/java/main CentroControl Aurora 1000 -1        # Datos inválidos
java -cp build/classes/java/main CentroControl --galeria             # consulta real a NASA
```

En Windows usen `gradlew.bat` en lugar de `./gradlew`.

### 2. Docker

```bash
docker build -t centro-misiones:1.0 .
docker run --rm centro-misiones:1.0 Aurora 1000 400 600   # APROBADA
docker run --rm centro-misiones:1.0 Aurora 1000 400 601   # RECHAZADA
```

**Imagen ya construida:** [`centro-misiones.tar` en Google Drive](https://drive.google.com/file/d/1Rc-DtlBPl_3Db3mo2JS19Ut8uGQZBrRs/view?usp=sharing) (117 MB, SHA-256 `0435ef98…3902`). Para usarla sin compilar nada, descárgala y ejecuta en la carpeta donde la guardaste:

```bash
docker load -i centro-misiones.tar
docker run --rm centro-misiones:1.0 Aurora 1000 400 600   # APROBADA
```

La generamos con `docker save -o centro-misiones.tar centro-misiones:1.0`, como explica la [Opción A](#opción-a-compartir-un-archivo-sin-publicar-en-un-registro).

### 3. Servicio observable

```bash
java -cp build/classes/java/main CentroControl --servicio            # escucha en :8080
curl -s localhost:8080/health
curl -s 'localhost:8080/evaluar?nombre=Aurora&capacidad=1000&cargas=400,600'
curl -s localhost:8080/metrics
```

### 4. Observabilidad con Docker Compose

```bash
docker compose -f observabilidad/docker-compose.yml up -d --build
# Grafana http://localhost:3000 · Prometheus http://localhost:9090
observabilidad/caos.sh demo
docker compose -f observabilidad/docker-compose.yml down -v
```

### 5. Observabilidad en Kubernetes

```bash
k8s/levantar.sh      # cluster kind de 3 nodos + app + Prometheus, Grafana, Loki y Tempo
k8s/caos.sh estado
k8s/caos.sh matar-pod | drenar-nodo | restaurar-nodo | enfermar | curar | rafaga
k8s/bajar.sh
```

El detalle está en [`observabilidad/README.md`](observabilidad/README.md) y en [`k8s/README.md`](k8s/README.md).

## Regla de capacidad y pruebas

`EvaluadorMision.puedeDespegar(mision)`:

1. Si la misión es nula, la capacidad es menor o igual a 0 o hay un peso negativo, lanza `IllegalArgumentException` con un mensaje claro.
2. Suma los pesos en `long`, porque varios `int` grandes desbordarían un `int` y darían un total falso.
3. Devuelve `true` si el total es menor o igual a la capacidad. Una lista vacía pesa 0 kg y se acepta.

| Prueba | Entrada | Esperado | Riesgo que cubre |
|---|---|---|---|
| `aceptaCargaExactamenteIgualALaCapacidad` | 1000 kg · [400, 600] | `true` | Usar `<` en lugar de `<=` |
| `aceptaCargaInferiorALaCapacidad` | 1000 kg · [400, 500] | `true` | Sumar mal |
| `rechazaCargaSuperiorALaCapacidad` | 1000 kg · [400, 601] | `false` | Dejar pasar 1 kg de sobrepeso |
| `aceptaListaVaciaConPesoTotalCeroSiCapacidadEsPositiva` | 1000 kg · [] | `true` | Fallar con una lista vacía |
| `rechazaCapacidadCeroONegativaConMensajeClaro` | 0 y −100 | excepción | Aceptar una nave sin capacidad |
| `rechazaPesosNegativosConMensajeClaro` | [400, −1] y [1500, −1] | excepción | Que un peso negativo reste del total |
| `rechazaMisionNula` | `null` | excepción | Un `NullPointerException` sin explicación |
| `noSeDesbordaAlSumarPesosEnterosGrandes` | 1000 kg · [MAX, MAX] | `false` | Que el desbordamiento de `int` apruebe la misión |

Además: `MisionTest` (la lista de cargas se copia), `GaleriaNasaTest` (cliente HTTP contra un servidor local), `ServicioMisionesTest`, `MetricasTest` y `SaludCheckTest` (el servicio observable).

## Ficha de evidencias

| Caso | Entrada | Esperado | Observado | Evidencia |
|---|---|---|---|---|
| Carga exacta | `Aurora 1000 400 600` | `APROBADA` | `APROBADA` | Consola, 2026-11-28 |
| Sobrepeso de 1 kg | `Aurora 1000 400 601` | `RECHAZADA` | `RECHAZADA: capacidad superada` | Consola, 2026-11-28 |
| Peso negativo | `Aurora 1000 -1` | Mensaje de datos inválidos | `Datos inválidos: Los pesos de la carga no pueden ser negativos (recibido: -1 kg).` (código de salida 2) | Consola, 2026-11-28 |
| Pruebas automatizadas | `./gradlew clean test` | Todo en verde | 17 pruebas, 0 fallos | `build/reports/tests/test/index.html` |
| GitHub Actions | `push` a `equipo/mision` | Workflow verde y reporte como artefacto | Ejecución [`46172653046`](https://github.com/Slylem0/desarrollo-software-ii-reto-github-actions/actions/runs/46172653046) sobre el commit `f396c32`: todos los pasos en `success` (20 s); artefacto `reporte-pruebas` (16,7 KB) | [Pestaña Actions](https://github.com/Slylem0/desarrollo-software-ii-reto-github-actions/actions/workflows/ci.yml) |
| Docker | `docker run --rm centro-misiones:1.0 Aurora 1000 400 600` y `… 400 601` | `APROBADA` / `RECHAZADA` | `APROBADA` / `RECHAZADA: capacidad superada`. La imagen corre las pruebas al construirse | Consola, 2026-11-28 |
| Compartir imagen (opción A) | `docker save -o centro-misiones.tar centro-misiones:1.0`, borrar la imagen y `docker load -i centro-misiones.tar` | La imagen cargada se ejecuta igual | Archivo de 117 MB; volvió con el mismo ID `b4e1a9ab81fa` y respondió `APROBADA`, `RECHAZADA` y datos inválidos | Consola, 2026-11-28 · [archivo en Drive](https://drive.google.com/file/d/1Rc-DtlBPl_3Db3mo2JS19Ut8uGQZBrRs/view?usp=sharing) |
| API NASA real | `CentroControl --galeria` | JSON con resultados | JSON con 3 elementos de 5940 coincidencias, en 2,6 s | Ver [API NASA](#api-nasa-lo-que-observamos) |
| API NASA sin red | `unshare -rn java … --galeria` | Mensaje de error, sin falso éxito | `No se pudo consultar la galería NASA.` (código de salida 3) | Consola, 2026-11-28 |
| Galería simulada | `GaleriaNasaTest` | El cliente devuelve el cuerpo del servidor local | Prueba en verde | Reporte de pruebas |
| Servicio HTTP | `/evaluar` con 400+600, 400+601 y −1 | 200 APROBADA · 200 RECHAZADA · 400 INVALIDA | Igual a lo esperado; `/metrics` contó 1 de cada una | `curl`, 2026-11-28 |
| Compose: salud | `docker compose … up` | Servicio `healthy` y 3 targets de Prometheus arriba | 5 contenedores arriba, servicio `(healthy)`, 3 de 3 targets arriba | `docker ps`, Prometheus |
| Compose: caos | `docker pause centro-misiones` | Alerta `ServicioCaido` y recuperación | `ServicioCaido` en `firing`; `healthy` de nuevo unos 7 s después de `unpause` | Prometheus `/alerts` |
| K8s: cluster | `k8s/levantar.sh` | 3 nodos, 3 réplicas listas y monitoreo arriba | 3 nodos; 3 de 3 réplicas repartidas en 2 workers; Prometheus, Alertmanager, Grafana, Loki, Tempo y Alloy en `Running` | `kubectl get pods -A`, 2026-11-28 |
| K8s: métricas, logs y trazas | Consultas en Prometheus, Loki y Tempo | Datos de la app en las 3 fuentes | `up` = 1 en las 3 réplicas; unas 7700 misiones contadas; p95 ≈ 0,1 ms; logs JSON filtrables en Loki; trazas `GET /` en Tempo | Grafana Explore, 2026-11-28 |
| K8s: matar un pod | `k8s/caos.sh matar-pod` | Se crea otro pod sin cortar el tráfico | Reemplazo automático, 0 peticiones fallidas | `kubectl get pods -w` |
| K8s: perder un nodo | `k8s/caos.sh drenar-nodo` | Las réplicas se mudan; el PDB mantiene al menos 2 | Mudanza al otro worker, 0 peticiones fallidas; con `restaurar-nodo` se reparten otra vez | `kubectl get pods -o wide` |
| K8s: ráfaga | `k8s/caos.sh rafaga` | El HPA agrega réplicas | CPU al 125 % del objetivo; el HPA pasó de 3 a 5 réplicas y volvió a 3; Tempo aguantó con muestreo (0 reinicios) | `kubectl get hpa` |

## API NASA: lo que observamos
**Qué hace `GaleriaNasa`** (`src/main/java/GaleriaNasa.java`):

| Aspecto | Valor en el código |
|---|---|
| Dirección | `https://images-api.nasa.gov/search?q=apollo&media_type=image&page_size=3` |
| Método HTTP | `GET`, porque solo pedimos información |
| Tiempo para conectarse | 5 s (`connectTimeout` del `HttpClient`) |
| Tiempo para toda la solicitud | 8 s (`timeout` de la `HttpRequest`) |
| Código de respuesta | Solo se acepta `200`; cualquier otro lanza `IOException("Galería no disponible")` |

**Consulta real** (2026-11-28 16:57 UTC, 2,6 s): la API reportó `total_hits: 5940` y devolvió 3 elementos en `collection.items`:

| `nasa_id` | `title` | `date_created` |
|---|---|---|
| `APOLLO 50th_FULL COLOR_300DPI` | APOLLO 50th_FULL COLOR_300DPI | 2018-06-18 |
| `PIA24439` | Apollo Footprint | 2021-04-21 |
| `s69-35505` | APOLLO X - CREW | 1969-06-03 |

Cada elemento trae en `links` una vista previa (`rel: "preview"`), por ejemplo `https://images-assets.nasa.gov/image/PIA24439/PIA24439~thumb.jpg`. Son enlaces: la imagen se descarga aparte. Los resultados cambian con el tiempo; esta tabla es lo que vimos ese día.

**¿Qué pasa si la API no responde?** Lo probamos quitándole la red al proceso con `unshare -rn`. `HttpClient` lanza `IOException`, `CentroControl` la captura, imprime `No se pudo consultar la galería NASA.` y termina con código 3. No imprime ningún JSON, así que no hay un falso éxito. Si la API tarda más de 8 s, pasa lo mismo por el `timeout`.

**¿Por qué la prueba usa un servidor local?** `GaleriaNasaTest` levanta un `HttpServer` en `127.0.0.1` con un puerto libre y devuelve un JSON conocido. Así la prueba es repetible y no depende de internet ni de que la NASA esté arriba, que es justo lo que necesita el CI. Lo que comprueba es que *nuestro cliente* maneja bien una respuesta 200; **no demuestra** que la API real esté disponible. Esa es la diferencia entre la evidencia de la consulta real y la de la prueba simulada.

## Observabilidad (extensión)

**Observar** un sistema es poder responder, desde afuera, qué le está pasando. Usamos los cuatro tipos de señal:

| Señal | Pregunta | Cómo la obtenemos |
|---|---|---|
| **Salud** | ¿Está vivo? ¿Puede atender? | `/health`. Lo consultan el `HEALTHCHECK` de Docker (con `SaludCheck`) y las probes de Kubernetes |
| **Métricas** | ¿Cuánto, qué tan rápido, qué tan lleno? | `/metrics` en formato Prometheus: decisiones por resultado, latencia (histograma), ocupación y JVM |
| **Logs** | ¿Qué pasó exactamente con esta misión? | Una línea JSON por decisión, sin datos personales. En Kubernetes los recoge Alloy y los guarda Loki |
| **Trazas** | ¿Por dónde pasó la petición y cuánto tardó? | Agente OpenTelemetry Java hacia Tempo, sin cambiar el código |

### Docker Compose (`observabilidad/`)

Cinco contenedores: el servicio con `HEALTHCHECK`, un generador de tráfico, **Prometheus** (con 5 alertas), **cAdvisor** (CPU, memoria y reinicios por contenedor) y **Grafana**, con el dashboard *Centro de control — salud de la misión* provisionado. `caos.sh` cuelga, pausa, detiene o estrella el servicio para ver cómo reaccionan las alertas. Ver [`observabilidad/README.md`](observabilidad/README.md).

### Kubernetes (`k8s/`)

Cluster **kind** con 1 control-plane y 2 workers. Corre **3 réplicas** del servicio repartidas entre los workers, con probes de startup, readiness y liveness, un `PodDisruptionBudget` (al menos 2 réplicas disponibles) y un `HorizontalPodAutoscaler` (de 3 a 5 réplicas según la CPU). Encima van **kube-prometheus-stack** (Prometheus, Alertmanager, Grafana, kube-state-metrics y node-exporter), **Loki + Alloy** y **Tempo**. Todo se levanta con `k8s/levantar.sh`. Ver [`k8s/README.md`](k8s/README.md).

| Escena de `k8s/caos.sh` | Qué rompe | Qué la arregla |
|---|---|---|
| `matar-pod` | Borra una réplica | El Deployment crea otra y el Service manda el tráfico a las sanas |
| `drenar-nodo` | Saca un worker de servicio | Los pods se mudan al otro worker; el PDB evita bajar de 2 réplicas |
| `enfermar` | `/health` de un pod responde DOWN | La readiness lo saca del Service y la liveness lo reinicia |
| `rafaga` | Una avalancha de misiones | El HPA sube réplicas por CPU y luego vuelve a 3 |

## Estructura del repositorio

```text
.
├── src/main/java/            CentroControl, EvaluadorMision, Mision, GaleriaNasa + servicio observable
├── src/test/java/            pruebas JUnit 5
├── .github/workflows/ci.yml  CI: Java 21, gradle clean test, reporte como artefacto
├── Dockerfile                imagen de 2 etapas para la consola
├── observabilidad/           stack Docker Compose: Prometheus, cAdvisor, Grafana, alertas, caos
└── k8s/                      cluster kind: app, monitoreo (Prometheus, Loki, Tempo), caos
```

## Estado y siguientes pasos

**Funciona y está verificado:** la regla, las 17 pruebas, el CI con su reporte como artefacto, la imagen Docker y su copia por archivo `.tar`, la consulta real a NASA y el caso sin red, el servicio observable, el stack de Docker Compose (con la alerta `ServicioCaido` probada) y el cluster de Kubernetes con métricas, logs, trazas y las escenas `matar-pod`, `drenar-nodo` y `rafaga`.

**Limitaciones conocidas:**
- La escena `enfermar` (la liveness reinicia el pod) está implementada y descrita en `k8s/README.md`, pero no dejamos una evidencia registrada de su ejecución: falta repetirla en el ensayo.
- Todo el stack de Kubernetes usa unos 3 GB de RAM. Con poca memoria disponible conviene usar la versión de Docker Compose.
- Las trazas se guardan con muestreo para que Tempo no se quede sin memoria durante la ráfaga, así que no aparece cada petición.

**Siguientes pasos:** registrar la escena `enfermar` en el ensayo, mandar las alertas de Alertmanager a un canal real (correo o Discord) y publicar la imagen en un registro con la opción B.

---

## Proyecto base
Proyecto base en Java 21 para el challenge de Desarrollo de Software II. Lean [CHALLENGE.md](CHALLENGE.md) antes de comenzar.

El proyecto contiene `Mision`, una consola `CentroControl`, `EvaluadorMision`, un cliente HTTP `GaleriaNasa` y dos pruebas iniciales. La regla de capacidad **está pendiente**: al intentar evaluar una misión, el programa informa que deben implementarla. No hay Dockerfile ni workflow; son parte del reto. Observabilidad es opcional.

## Preparación

Se necesita Java 21 y, para la primera descarga de Gradle y dependencias, acceso a internet. Desde la raíz:

```bash
chmod +x gradlew
./gradlew clean test
./gradlew classes
java -cp build/classes/java/main CentroControl --galeria
java -cp build/classes/java/main CentroControl Aurora 1000 400 600
```

En Windows usen `gradlew.bat` en lugar de `./gradlew` y no necesitan `chmod`. La galería consulta la API pública de imágenes NASA y devuelve JSON; necesita conexión. La ejecución de Aurora inicialmente indica que la regla está pendiente. La galería es informativa y no determina si la misión puede despegar. Las pruebas existentes no prueban todavía la regla de capacidad.

## ¿Qué aporta la API de la NASA y cómo la consultamos?

Una API es una forma de solicitar datos a otro servicio. En este proyecto, `GaleriaNasa` consulta la **NASA Image and Video Library** para obtener información sobre imágenes relacionadas con Apollo. La API no evalúa si la carga cabe en la nave: es una consulta informativa, separada de la regla de negocio.

La dirección utilizada es:

```text
https://images-api.nasa.gov/search?q=apollo&media_type=image&page_size=3
```

- `search` identifica la búsqueda.
- `q=apollo` indica el texto que queremos buscar.
- `media_type=image` solicita resultados de imágenes.
- `page_size=3` pide hasta tres resultados por página.

El método HTTP es **GET** porque estamos solicitando información. La API responde con JSON, un texto que representa los datos con objetos y listas. Su estructura puede contener, por ejemplo:

```json
{
  "collection": {
    "items": [
      {
        "data": [
          {
            "nasa_id": "identificador-del-recurso",
            "title": "Título del recurso",
            "description": "Descripción del recurso"
          }
        ],
        "links": [
          { "href": "https://...", "rel": "preview" }
        ]
      }
    ]
  }
}
```

Este fragmento es **ilustrativo**: los valores reales cambian y no todos los resultados incluyen los mismos campos. `collection.items` agrupa los resultados; `data` puede incluir el identificador, el título y la descripción; `links` puede incluir una dirección de vista previa. Una URL de imagen es un enlace al recurso: el contenido de la imagen se obtiene aparte.

### ¿Qué hace el proyecto con la respuesta?

1. `CentroControl` reconoce el argumento `--galeria` y llama a `GaleriaNasa`.
2. `GaleriaNasa` construye la solicitud GET con `HttpClient` y establece tiempos de espera.
3. Si recibe HTTP **200**, devuelve el cuerpo de la respuesta como un `String`.
4. `CentroControl` muestra ese JSON completo en la consola. **La base todavía no extrae por separado el título, el identificador ni las imágenes.**
5. Si ocurre un problema de conexión o la respuesta HTTP no es 200, el programa informa que no pudo consultar la galería.

Para comprobar la consulta real, desde la raíz y después de compilar:

```bash
./gradlew classes
java -cp build/classes/java/main CentroControl --galeria
```

En Windows reemplacen `./gradlew` por `gradlew.bat`. Comparen la salida con la dirección abierta en el navegador. La respuesta y las imágenes pueden cambiar; no se espera un título fijo. Necesitan internet y que la API esté disponible. Si no responde, registren el error observado y no lo presenten como un resultado exitoso.

### ¿Qué comprueba la prueba automatizada?

`GaleriaNasaTest` inicia un **servidor local simulado** que devuelve un JSON conocido y comprueba que el cliente recibe ese cuerpo. La prueba no necesita consultar la NASA y no demuestra que el servicio real esté disponible. La consulta de consola anterior permite comprobar la integración real por separado.

Documentación: [NASA Image and Video Library API](https://images.nasa.gov/docs/images.nasa.gov_api_docs.pdf) y [Java HttpClient](https://docs.oracle.com/en/java/javase/21/docs/api/java.net.http/java/net/http/HttpClient.html).

## ¿Quieren ejecutar la imagen de un compañero en otro computador?

**Exploración opcional:** una imagen Docker es un paquete construido con la aplicación y lo necesario para ejecutarla; un contenedor es una instancia que se crea y ejecuta a partir de esa imagen. Para este challenge, primero deben implementar la regla, crear el Dockerfile y construir la imagen. Estas instrucciones suponen que ambos computadores tienen Docker instalado y en ejecución, y que la imagen se construyó como `centro-misiones:1.0`. Compartir la imagen no es un requisito obligatorio del reto.

### Opción A: compartir un archivo, sin publicar en un registro

**En el computador de quien construyó la imagen**, desde cualquier carpeta donde quiera guardar el archivo:

```bash
docker image ls
docker save -o centro-misiones.tar centro-misiones:1.0
```

`docker save` guarda la imagen y su etiqueta en el archivo `centro-misiones.tar`. Compartan ese archivo con su compañero usando el medio que acuerden. Puede ser grande: verifiquen su tamaño antes de enviarlo.

**En el computador que recibe el archivo**, ubiquen la terminal en la carpeta donde lo guardaron y ejecuten:

```bash
docker load -i centro-misiones.tar
docker image ls
docker run --rm centro-misiones:1.0 Aurora 1000 400 600
```

`docker load` incorpora la imagen al Docker de ese computador; `docker image ls` permite confirmar el nombre y la etiqueta. `docker run` crea y ejecuta un contenedor a partir de esa imagen. Si implementaron la regla y el `ENTRYPOINT` como se pide, el ejemplo debe mostrar que la misión fue aprobada. `--rm` elimina el contenedor al terminar, pero conserva la imagen.

### Opción B: compartir mediante Docker Hub

Un registro como Docker Hub permite publicar una imagen para que otra persona la descargue. El nombre indica dónde buscarla. En estos ejemplos, **reemplacen `tuusuario` por la cuenta real** y creen o seleccionen un repositorio de imágenes al que puedan publicar. Confirmen que la persona receptora tenga permiso si el repositorio es privado.

**Quien publica**, después de construir `centro-misiones:1.0`:

```bash
docker login
docker tag centro-misiones:1.0 tuusuario/centro-misiones:1.0
docker push tuusuario/centro-misiones:1.0
```

`docker tag` añade un nombre que incluye la cuenta, el repositorio y la etiqueta `1.0`; `docker push` publica esa imagen en el registro. `docker login` solicita autenticación de forma interactiva: no escriban contraseñas ni tokens en el código o en el repositorio. Informen al compañero el **nombre y etiqueta exactos** que publicaron.

**Quien recibe** sustituye el nombre por el que le compartieron y ejecuta:

```bash
docker pull tuusuario/centro-misiones:1.0
docker image ls
docker run --rm tuusuario/centro-misiones:1.0 Aurora 1000 400 600
```

`docker pull` descarga la imagen identificada por ese nombre y etiqueta. Si es privada, el receptor necesitará permisos e iniciar sesión. Como alternativa, pueden compartir el código y el Dockerfile para que su compañero construya su propia imagen con `docker build`; en ese caso comparte el proyecto y la receta de construcción.

La imagen conserva lo que se incluyó al construirla, pero no garantiza por sí sola que todos los servicios externos estén disponibles. Por ejemplo, consultar la galería de NASA seguirá requiriendo conexión y que la API responda. Anoten el comando y los argumentos usados para que otra persona pueda repetir la comprobación.

## CI y Docker del equipo

### Workflow de GitHub Actions

`.github/workflows/ci.yml` se ejecuta en cada `push` y `pull_request`. Instala Java 21, ejecuta `./gradlew clean test` y publica `build/reports/tests/test/` como artefacto `reporte-pruebas`. El paso de publicación usa `if: always()`, por lo que el reporte se sube aunque las pruebas fallen. Con `if-no-files-found: warn`, si el reporte no se generó queda un aviso en la ejecución en lugar de suponer que existe.

### Imagen Docker

El `Dockerfile` tiene dos etapas:

1. `build` (JDK 21): copia el proyecto, ejecuta `./gradlew clean test classes`. Si una prueba falla, la imagen no se construye.
2. Final (JRE 21): copia solo las clases compiladas a `/app`. El `ENTRYPOINT` es `java -cp /app CentroControl`, así que lo que se escribe después del nombre de la imagen llega como argumentos al programa.

```bash
docker build -t centro-misiones:1.0 .
docker run --rm centro-misiones:1.0 Aurora 1000 400 600
docker run --rm centro-misiones:1.0 Aurora 1000 400 601
```

### Imagen y contenedor

- **Imagen**: paquete de solo lectura con el JRE, las clases compiladas y la instrucción de arranque. Se construye una vez y no cambia.
- **Contenedor**: ejecución en curso o terminada de una imagen. De una misma imagen se pueden lanzar muchos contenedores. `--rm` borra el contenedor al terminar, no la imagen.
- **Por qué reconstruir**: la imagen guarda una copia de las clases compiladas en el momento del `docker build`. Si cambia el código, el contenedor sigue ejecutando la copia antigua hasta ejecutar `docker build` otra vez.
