# Imagen del Centro de misiones para Kubernetes.
# Se construye desde la RAÍZ del repo:
#   docker build -f k8s/imagen/Dockerfile -t centro-misiones:k8s .
#
# Etapa 1 (build): JDK completo. Compila, corre TODAS las pruebas y descarga
# el agente de OpenTelemetry. Si una prueba falla, la imagen no se construye.
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src

# Primero solo el wrapper de Gradle: así Docker cachea la descarga de Gradle
# y no la repite cada vez que cambiamos el código.
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
RUN ./gradlew --no-daemon -q help

COPY src src
RUN ./gradlew --no-daemon clean test

# Agente Java de OpenTelemetry (versión fija + checksum para que la build sea
# reproducible). Se "engancha" a la JVM con -javaagent y crea trazas de cada
# petición HTTP sin tocar una línea de nuestro código.
ARG OTEL_VERSION=2.34.0
ADD --checksum=sha256:da44154cea128257779c8a782b9651fd7c0c6aa177cd3810f9a867ac8509555d \
    https://github.com/open-telemetry/opentelemetry-java-instrumentation/releases/download/v${OTEL_VERSION}/opentelemetry-javaagent.jar \
    /otel/opentelemetry-javaagent.jar

# Etapa 2 (runtime): solo el JRE, más liviano y con menos superficie de ataque.
FROM eclipse-temurin:21-jre
# Usuario sin privilegios: si alguien compromete el proceso, no es root.
RUN groupadd --system --gid 10001 mision \
 && useradd --system --uid 10001 --gid mision --no-create-home --shell /usr/sbin/nologin mision
WORKDIR /app
COPY --from=build /src/build/classes/java/main /app/classes
# ADD desde una URL deja el archivo con permisos 0600 (solo root): lo hacemos legible
# (0755 y no 0444: el --chmod también se aplica a la carpeta /app/otel que crea).
COPY --from=build --chmod=0755 /otel/opentelemetry-javaagent.jar /app/otel/opentelemetry-javaagent.jar
USER 10001:10001
ENV PUERTO=8080
EXPOSE 8080
# El agente NO se activa aquí: lo activa el Deployment con JAVA_TOOL_OPTIONS.
# Así la misma imagen sirve con o sin trazas.
ENTRYPOINT ["java", "-cp", "/app/classes", "CentroControl"]
CMD ["--servicio"]
