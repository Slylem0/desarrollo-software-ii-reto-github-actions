# syntax=docker/dockerfile:1
# -----------------------------------------------------------------------------
# Imagen del servicio "Centro de control de misiones" en modo HTTP (--servicio).
# El contexto de build es la RAÍZ del repositorio:
#   docker build -f observabilidad/Dockerfile .
# (docker compose ya lo hace así: context: .., dockerfile: observabilidad/Dockerfile)
# -----------------------------------------------------------------------------

# ---- Etapa 1: compilar y probar con el JDK completo ----------------------------
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src

# Primero solo el wrapper y los scripts de Gradle: así Docker cachea la descarga
# de Gradle y no la repite cada vez que cambia una línea de código.
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle ./gradle
RUN chmod +x gradlew && ./gradlew --version --no-daemon

# Ahora el código. Si una prueba falla, el build falla: nunca se publica
# una imagen con la regla de negocio rota.
COPY src ./src
RUN ./gradlew clean test classes --no-daemon

# ---- Etapa 2: solo lo necesario para ejecutar (JRE, sin compilador ni Gradle) --
FROM eclipse-temurin:21-jre
LABEL org.opencontainers.image.title="centro-misiones" \
      org.opencontainers.image.description="Centro de control de misiones en modo servicio HTTP"

# Usuario sin privilegios: si alguien explota el servicio, no es root del contenedor.
RUN groupadd --system app && useradd --system --gid app --no-create-home app
WORKDIR /app
COPY --from=build --chown=app:app /src/build/classes/java/main /app/classes
USER app

ENV PUERTO=8080
EXPOSE 8080

# Docker ejecuta esto periódicamente. SaludCheck pide /health y sale con 0 (sano)
# o 1 (enfermo). Tras 3 fallos seguidos, `docker ps` muestra "unhealthy".
# Usamos Java porque la imagen JRE no trae curl ni wget.
HEALTHCHECK --interval=5s --timeout=3s --start-period=10s --retries=3 \
  CMD ["java", "-cp", "/app/classes", "SaludCheck"]

ENTRYPOINT ["java", "-cp", "/app/classes", "CentroControl"]
CMD ["--servicio"]
