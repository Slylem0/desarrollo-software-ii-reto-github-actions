# Etapa 1: compilar y probar con JDK 21.
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
COPY src src
# Si una prueba falla, el build de la imagen se detiene.
RUN chmod +x gradlew && ./gradlew clean test classes --no-daemon

# Etapa 2: imagen final solo con JRE 21 y las clases compiladas.
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /src/build/classes/java/main /app
# Los argumentos de "docker run IMAGEN ..." se agregan después de CentroControl.
ENTRYPOINT ["java", "-cp", "/app", "CentroControl"]
