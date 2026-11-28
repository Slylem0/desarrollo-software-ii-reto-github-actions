import java.lang.management.ManagementFactory;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/** Acumula las métricas y las presenta en el formato de Prometheus. */
final class Metricas {
    enum Resultado { APROBADA, RECHAZADA, INVALIDA }

    private static final String[] LIMITES = {"0.0001", "0.0005", "0.001", "0.005", "0.01", "0.05", "0.1"};
    private static final long[] LIMITES_NS = {100_000, 500_000, 1_000_000, 5_000_000, 10_000_000, 50_000_000, 100_000_000};
    private final long inicio = System.nanoTime();
    private final LongAdder aprobadas = new LongAdder();
    private final LongAdder rechazadas = new LongAdder();
    private final LongAdder invalidas = new LongAdder();
    private final LongAdder[] intervalos = new LongAdder[LIMITES.length];
    private final LongAdder duracionTotalNs = new LongAdder();
    private final Map<Solicitud, LongAdder> solicitudes = new ConcurrentHashMap<>();
    private long ultimaCarga;
    private double ultimaOcupacion;

    private record Solicitud(String ruta, int codigo) {}

    Metricas() {
        for (int i = 0; i < intervalos.length; i++) intervalos[i] = new LongAdder();
    }

    long uptimeSegundos() {
        return (System.nanoTime() - inicio) / 1_000_000_000;
    }

    synchronized long misionesEvaluadas() {
        return aprobadas.sum() + rechazadas.sum() + invalidas.sum();
    }

    // Actualizamos juntos el resultado, la duración y los datos de la última misión válida.
    synchronized void evaluacion(Resultado resultado, long duracionNs, long totalKg, int capacidadKg) {
        switch (resultado) {
            case APROBADA -> aprobadas.increment();
            case RECHAZADA -> rechazadas.increment();
            case INVALIDA -> invalidas.increment();
        }
        if (resultado != Resultado.INVALIDA) {
            ultimaCarga = totalKg;
            ultimaOcupacion = (double) totalKg / capacidadKg;
        }
        duracionTotalNs.add(duracionNs);
        for (int i = 0; i < intervalos.length; i++) {
            if (duracionNs <= LIMITES_NS[i]) intervalos[i].increment();
        }
    }

    void solicitud(String ruta, int codigo) {
        solicitudes.computeIfAbsent(new Solicitud(ruta, codigo), clave -> new LongAdder()).increment();
    }

    synchronized String exposicion() {
        var salida = new StringBuilder();
        cabecera(salida, "misiones_evaluadas_total", "counter", "Evaluaciones por resultado.");
        muestra(salida, "misiones_evaluadas_total{resultado=\"aprobada\"}", aprobadas.sum());
        muestra(salida, "misiones_evaluadas_total{resultado=\"rechazada\"}", rechazadas.sum());
        muestra(salida, "misiones_evaluadas_total{resultado=\"invalida\"}", invalidas.sum());

        String histograma = "mision_evaluacion_segundos";
        cabecera(salida, histograma, "histogram", "Duración de las evaluaciones en segundos.");
        for (int i = 0; i < intervalos.length; i++) {
            muestra(salida, histograma + "_bucket{le=\"" + LIMITES[i] + "\"}", intervalos[i].sum());
        }
        long cantidad = misionesEvaluadas();
        muestra(salida, histograma + "_bucket{le=\"+Inf\"}", cantidad);
        muestra(salida, histograma + "_sum", duracionTotalNs.sum() / 1_000_000_000.0);
        muestra(salida, histograma + "_count", cantidad);

        gauge(salida, "mision_carga_total_kg_ultima", "Carga de la última evaluación válida en kg.", ultimaCarga);
        gauge(salida, "mision_ocupacion_ratio_ultima", "Fracción de capacidad de la última evaluación válida.", ultimaOcupacion);
        gauge(salida, "servicio_uptime_segundos", "Segundos desde el inicio del servicio.", uptimeSegundos());
        cabecera(salida, "servicio_info", "gauge", "Versión del servicio.");
        muestra(salida, "servicio_info{version=\"1.0\"}", 1);

        var heap = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
        gauge(salida, "jvm_memoria_heap_usada_bytes", "Memoria heap utilizada en bytes.", heap.getUsed());
        gauge(salida, "jvm_memoria_heap_max_bytes", "Memoria heap máxima en bytes.", heap.getMax());
        gauge(salida, "jvm_hilos_activos", "Hilos de plataforma activos en la JVM.",
            ManagementFactory.getThreadMXBean().getThreadCount());

        cabecera(salida, "http_solicitudes_total", "counter", "Solicitudes HTTP por ruta y código.");
        solicitudes.forEach((solicitud, contador) -> muestra(salida,
            "http_solicitudes_total{ruta=\"" + solicitud.ruta() + "\",codigo=\"" + solicitud.codigo() + "\"}",
            contador.sum()));
        return salida.toString();
    }

    private static void gauge(StringBuilder salida, String nombre, String ayuda, Number valor) {
        cabecera(salida, nombre, "gauge", ayuda);
        muestra(salida, nombre, valor);
    }

    private static void cabecera(StringBuilder salida, String nombre, String tipo, String ayuda) {
        salida.append("# HELP ").append(nombre).append(' ').append(ayuda).append('\n');
        salida.append("# TYPE ").append(nombre).append(' ').append(tipo).append('\n');
    }

    private static void muestra(StringBuilder salida, String serie, Number valor) {
        salida.append(serie).append(' ').append(valor).append('\n');
    }
}
