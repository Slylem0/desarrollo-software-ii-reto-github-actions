import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ServicioMisionesTest {
    @Test
    void exponeSaludEvaluacionesYMetricas() throws Exception {
        try (var servicio = new ServicioMisiones(0); var cliente = HttpClient.newHttpClient()) {
            var salud = get(cliente, servicio, "/health");
            assertEquals(200, salud.statusCode());
            assertEquals("application/json", salud.headers().firstValue("Content-Type").orElseThrow());
            assertTrue(salud.body().matches("\\{\"estado\":\"UP\",\"uptimeSegundos\":[0-9]+,\"misionesEvaluadas\":0}"));

            var aprobada = get(cliente, servicio, "/evaluar?nombre=Aurora&capacidad=1000&cargas=400,600");
            assertEquals(200, aprobada.statusCode());
            assertEquals("{\"mision\":\"Aurora\",\"capacidadKg\":1000,\"totalKg\":1000,\"resultado\":\"APROBADA\"}",
                aprobada.body());

            var rechazada = get(cliente, servicio, "/evaluar?nombre=Aurora&capacidad=1000&cargas=401,600");
            assertEquals(200, rechazada.statusCode());
            assertTrue(rechazada.body().contains("\"resultado\":\"RECHAZADA\""));

            for (String datos : new String[]{"capacidad=x", "capacidad=0", "capacidad=1000&cargas=-1",
                    "capacidad=1000&cargas=4,"}) {
                var invalida = get(cliente, servicio, "/evaluar?nombre=Aurora&" + datos);
                assertEquals(400, invalida.statusCode());
                assertTrue(invalida.body().startsWith("{\"resultado\":\"INVALIDA\",\"error\":\""));
            }

            var otra = get(cliente, servicio, "/health/otra");
            assertEquals(404, otra.statusCode());
            assertEquals("application/json", otra.headers().firstValue("Content-Type").orElseThrow());
            assertTrue(get(cliente, servicio, "/health").body().contains("\"misionesEvaluadas\":6"));

            var metricas = get(cliente, servicio, "/metrics");
            assertEquals(200, metricas.statusCode());
            assertEquals("text/plain; version=0.0.4", metricas.headers().firstValue("Content-Type").orElseThrow());
            for (String linea : new String[]{
                    "# TYPE misiones_evaluadas_total counter",
                    "misiones_evaluadas_total{resultado=\"aprobada\"} 1",
                    "misiones_evaluadas_total{resultado=\"rechazada\"} 1",
                    "misiones_evaluadas_total{resultado=\"invalida\"} 4",
                    "mision_evaluacion_segundos_bucket{le=\"+Inf\"} 6",
                    "mision_carga_total_kg_ultima 1001",
                    "mision_ocupacion_ratio_ultima 1.001",
                    "http_solicitudes_total{ruta=\"/evaluar\",codigo=\"400\"} 4",
                    "http_solicitudes_total{ruta=\"/health\",codigo=\"200\"} 2",
                    "http_solicitudes_total{ruta=\"/metrics\",codigo=\"200\"} 1",
                    "http_solicitudes_total{ruta=\"otra\",codigo=\"404\"} 1"}) {
                assertTrue(metricas.body().lines().anyMatch(linea::equals), linea);
            }
            assertTrue(metricas.body().contains("# HELP mision_evaluacion_segundos "));
        }
    }

    @Test
    void aceptaCargasOpcionalesYEscapaElNombre() throws Exception {
        try (var servicio = new ServicioMisiones(0); var cliente = HttpClient.newHttpClient()) {
            for (String cargas : new String[]{"", "&cargas="}) {
                var respuesta = get(cliente, servicio,
                    "/evaluar?nombre=A%22%5C%0A%26%3D%2F&capacidad=1" + cargas);
                assertEquals(200, respuesta.statusCode());
                assertEquals("{\"mision\":\"A\\\"\\\\\\u000a&=/\",\"capacidadKg\":1,\"totalKg\":0,\"resultado\":\"APROBADA\"}",
                    respuesta.body());
            }
        }
    }

    @Test
    void saludDevuelveDownMientrasExisteElArchivoEnfermo(@TempDir Path carpeta) throws Exception {
        // El archivo bandera simula un pod "enfermo" para la demo de caos en Kubernetes:
        // mientras exista, /health responde 503 y la liveness probe termina reiniciando el pod.
        Path bandera = carpeta.resolve("enfermo");
        try (var servicio = new ServicioMisiones(0, bandera); var cliente = HttpClient.newHttpClient()) {
            assertEquals(200, get(cliente, servicio, "/health").statusCode());

            Files.createFile(bandera);
            var enfermo = get(cliente, servicio, "/health");
            assertEquals(503, enfermo.statusCode());
            assertEquals("application/json", enfermo.headers().firstValue("Content-Type").orElseThrow());
            assertTrue(enfermo.body().startsWith("{\"estado\":\"DOWN\","), enfermo.body());

            // Al borrar la bandera el servicio se "cura" sin reiniciarse.
            Files.delete(bandera);
            var sano = get(cliente, servicio, "/health");
            assertEquals(200, sano.statusCode());
            assertTrue(sano.body().startsWith("{\"estado\":\"UP\","));

            var metricas = get(cliente, servicio, "/metrics").body();
            assertTrue(metricas.lines().anyMatch("http_solicitudes_total{ruta=\"/health\",codigo=\"503\"} 1"::equals));
        }
    }

    private static HttpResponse<String> get(HttpClient cliente, ServicioMisiones servicio, String ruta)
            throws Exception {
        var solicitud = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + servicio.puerto() + ruta))
            .timeout(Duration.ofSeconds(5)).GET().build();
        return cliente.send(solicitud, HttpResponse.BodyHandlers.ofString());
    }
}
