# Challenge: Centro de control de misiones

> **Entrega del equipo** — rama `equipo/mision`. El contenido original del reto sigue más abajo, a partir de [Proyecto base](#proyecto-base).

## Equipo y reparto

| Integrante | Parte | Archivos |
|---|---|---|
| **Devia-07** | Regla de capacidad y pruebas (secciones 2 y 3) | `EvaluadorMision.java`, `EvaluadorMisionTest.java` |
| **Kesrigo01** | GitHub Actions y Dockerfile (secciones 4 y 5) | `.github/workflows/ci.yml`, `Dockerfile` |
| **Slylem0** | API NASA (sección 6), observabilidad (extensión) y este README | `ServicioMisiones.java`, `Metricas.java`, `RegistroJson.java`, `SaludCheck.java`, `observabilidad/`, `k8s/` |

## Cómo ejecutarlo

Requisitos: Java 21 (o superior), Git, Docker e internet para la primera descarga de Gradle y para la consulta real a NASA.

```bash
chmod +x gradlew
./gradlew clean test                     # pruebas; reporte en build/reports/tests/test/index.html
./gradlew classes
java -cp build/classes/java/main CentroControl Aurora 1000 400 600   # APROBADA
java -cp build/classes/java/main CentroControl Aurora 1000 400 601   # RECHAZADA
java -cp build/classes/java/main CentroControl Aurora 1000 -1        # Datos inválidos
java -cp build/classes/java/main CentroControl --galeria             # consulta real a NASA
java -cp build/classes/java/main CentroControl --servicio            # servicio HTTP observable en :8080
```

En Windows usen `gradlew.bat` en lugar de `./gradlew`.

## Ficha de evidencias

| Caso | Entrada | Esperado | Observado | Evidencia |
|---|---|---|---|---|
| Carga exacta | `Aurora 1000 400 600` | `APROBADA` | `APROBADA` | Consola, 2026-11-28 |
| Sobrepeso de 1 kg | `Aurora 1000 400 601` | `RECHAZADA` | `RECHAZADA: capacidad superada` | Consola, 2026-11-28 |
| Peso negativo | `Aurora 1000 -1` | Mensaje de datos inválidos | `Datos inválidos: Los pesos de la carga no pueden ser negativos (recibido: -1 kg).` (código de salida 2) | Consola, 2026-11-28 |
| Pruebas automatizadas | `./gradlew clean test` | Todo en verde | 16 pruebas, 0 fallos | `build/reports/tests/test/index.html` |
| GitHub Actions | `push` a `equipo/mision` | Workflow verde y reporte como artefacto | Run `46167819474` sobre el commit `c5d7400`: todos los pasos en `success` (42 s); artefacto `reporte-pruebas` (15,5 KB) | Pestaña Actions del repositorio |
| Docker | `docker run --rm centro-misiones:1.0 Aurora 1000 400 600` y `… 400 601` | `APROBADA` / `RECHAZADA` | `APROBADA` / `RECHAZADA: capacidad superada` (la imagen corre las pruebas al construirse) | Consola, 2026-11-28 |
| API NASA real | `CentroControl --galeria` | JSON con resultados | JSON con 3 elementos de 5940 coincidencias, en 2,6 s | Ver [API NASA](#api-nasa-lo-que-observamos) |
| API NASA sin red | `unshare -rn java … --galeria` | Mensaje de error, sin falso éxito | `No se pudo consultar la galería NASA.` (código de salida 3) | Consola, 2026-11-28 |
| Galería simulada | `GaleriaNasaTest` | El cliente devuelve el cuerpo del servidor local | Prueba en verde | Reporte de pruebas |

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

`CentroControl --servicio` expone:

- `/health`: estado del servicio y tiempo encendido. Lo usan el `HEALTHCHECK` de Docker (`SaludCheck`) y las probes de Kubernetes.
- `/evaluar?nombre=Aurora&capacidad=1000&cargas=400,600`: la misma regla, por HTTP.
- `/metrics`: métricas en formato Prometheus (decisiones por resultado, latencia, ocupación, JVM).
- Logs JSON por cada decisión, sin datos personales.

Hay dos formas de levantar el stack completo con Prometheus, Grafana, alertas y demo de caos:

- **Docker Compose**: `observabilidad/`. Ver `observabilidad/README.md`.
- **Kubernetes (kind)**: `k8s/`, con 3 réplicas, Loki, Tempo y escenas de caos. Ver `k8s/README.md`.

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
