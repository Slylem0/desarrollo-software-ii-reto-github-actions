import static org.junit.jupiter.api.Assertions.*;

import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class MetricasTest {
    @Test
    void publicaLosTresResultadosDesdeCero() {
        String salida = new Metricas().exposicion();
        for (String resultado : new String[]{"aprobada", "rechazada", "invalida"}) {
            existe(salida, "misiones_evaluadas_total{resultado=\"" + resultado + "\"} 0");
        }
        existe(salida, "servicio_info{version=\"1.0\"} 1");
    }

    @Test
    void acumulaObservacionesConcurrentesEnLosIntervalosInclusivos() {
        var metricas = new Metricas();
        IntStream.range(0, 200).parallel().forEach(i -> {
            metricas.evaluacion(Metricas.Resultado.APROBADA, 100_000, 5, 10);
            metricas.solicitud("/evaluar", 200);
        });
        metricas.evaluacion(Metricas.Resultado.INVALIDA, 500_001, 0, 0);
        metricas.evaluacion(Metricas.Resultado.INVALIDA, 100_000_001, 0, 0);

        String salida = metricas.exposicion();
        existe(salida, "# TYPE mision_evaluacion_segundos histogram");
        for (String limite : new String[]{"0.0001", "0.0005"}) {
            existe(salida, "mision_evaluacion_segundos_bucket{le=\"" + limite + "\"} 200");
        }
        for (String limite : new String[]{"0.001", "0.005", "0.01", "0.05", "0.1"}) {
            existe(salida, "mision_evaluacion_segundos_bucket{le=\"" + limite + "\"} 201");
        }
        existe(salida, "mision_evaluacion_segundos_bucket{le=\"+Inf\"} 202");
        existe(salida, "mision_evaluacion_segundos_count 202");
        existe(salida, "mision_evaluacion_segundos_sum 0.120500002");
        existe(salida, "mision_carga_total_kg_ultima 5");
        existe(salida, "mision_ocupacion_ratio_ultima 0.5");
        existe(salida, "http_solicitudes_total{ruta=\"/evaluar\",codigo=\"200\"} 200");
    }

    private static void existe(String salida, String linea) {
        assertTrue(salida.lines().anyMatch(linea::equals), linea);
    }
}
