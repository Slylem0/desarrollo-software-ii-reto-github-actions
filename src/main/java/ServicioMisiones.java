import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Expone la evaluación de misiones y el estado del servicio por HTTP. */
final class ServicioMisiones implements AutoCloseable {
    private static final String JSON = "application/json";
    private final HttpServer servidor;
    private final ExecutorService executor;
    private final Metricas metricas = new Metricas();
    private final EvaluadorMision evaluador = new EvaluadorMision();
    // Archivo "bandera" para la demo de caos en Kubernetes: si existe, el servicio se declara enfermo.
    private final Path archivoEnfermo;

    ServicioMisiones(int puerto) throws IOException {
        this(puerto, archivoEnfermoConfigurado());
    }

    ServicioMisiones(int puerto, Path archivoEnfermo) throws IOException {
        this.archivoEnfermo = archivoEnfermo;
        servidor = HttpServer.create(new InetSocketAddress("0.0.0.0", puerto), 0);
        // Cada solicitud se atiende en su propio hilo virtual.
        executor = Executors.newVirtualThreadPerTaskExecutor();
        servidor.setExecutor(executor);
        servidor.createContext("/", this::atender);
        servidor.start();
        RegistroJson.evento("INFO", "servicio_iniciado", "puerto", puerto());
    }

    static void iniciar() {
        try {
            var servicio = new ServicioMisiones(puertoConfigurado());
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                servicio.close();
                RegistroJson.evento("INFO", "servicio_detenido");
            }));
        } catch (IOException | IllegalArgumentException e) {
            System.err.println("No se pudo iniciar el servicio: " + e.getMessage());
            System.exit(1);
        }
    }

    static int puertoConfigurado() {
        String puerto = System.getenv("PUERTO");
        return puerto == null || puerto.isEmpty() ? 8080 : Integer.parseInt(puerto);
    }

    /** Ruta de la bandera de enfermedad: variable ARCHIVO_ENFERMO o, si no está, /tmp/enfermo. */
    static Path archivoEnfermoConfigurado() {
        String ruta = System.getenv("ARCHIVO_ENFERMO");
        return Path.of(ruta == null || ruta.isEmpty() ? "/tmp/enfermo" : ruta);
    }

    int puerto() {
        return servidor.getAddress().getPort();
    }

    @Override
    public void close() {
        servidor.stop(0);
        executor.shutdown();
    }

    private void atender(HttpExchange intercambio) throws IOException {
        try (intercambio) {
            String ruta = switch (intercambio.getRequestURI().getPath()) {
                case "/health" -> "/health";
                case "/evaluar" -> "/evaluar";
                case "/metrics" -> "/metrics";
                default -> "otra";
            };
            if (ruta.equals("otra")) {
                responder(intercambio, ruta, 404, JSON, RegistroJson.objeto("error", "Ruta no encontrada."));
                return;
            }
            if (!intercambio.getRequestMethod().equals("GET")) {
                intercambio.getResponseHeaders().set("Allow", "GET");
                responder(intercambio, ruta, 405, JSON, RegistroJson.objeto("error", "Método no permitido."));
                return;
            }
            switch (ruta) {
                case "/health" -> {
                    // Si alguien creó el archivo bandera (por ejemplo, con `kubectl exec ... touch`),
                    // respondemos 503 con estado DOWN. La liveness probe de Kubernetes lo nota,
                    // y tras varios fallos seguidos reinicia el contenedor: así se "cura" solo.
                    boolean enfermo = Files.exists(archivoEnfermo);
                    responder(intercambio, ruta, enfermo ? 503 : 200, JSON, RegistroJson.objeto(
                        "estado", enfermo ? "DOWN" : "UP", "uptimeSegundos", metricas.uptimeSegundos(),
                        "misionesEvaluadas", metricas.misionesEvaluadas()));
                }
                case "/evaluar" -> evaluar(intercambio);
                case "/metrics" -> {
                    // Contamos esta consulta antes de generar la respuesta para incluirla en la lectura.
                    metricas.solicitud(ruta, 200);
                    enviar(intercambio, 200, "text/plain; version=0.0.4", metricas.exposicion());
                }
            }
        }
    }

    private void evaluar(HttpExchange intercambio) throws IOException {
        long inicio = System.nanoTime();
        Mision mision;
        Metricas.Resultado resultado;
        try {
            var datos = parametros(intercambio.getRequestURI().getRawQuery());
            String nombre = datos.get("nombre");
            if (nombre == null) throw new IllegalArgumentException("Falta el parámetro nombre.");
            int capacidad = Integer.parseInt(datos.get("capacidad"));
            String cargas = datos.getOrDefault("cargas", "");
            List<Integer> pesos = cargas.isEmpty() ? List.of() :
                Arrays.stream(cargas.split(",", -1)).map(Integer::parseInt).toList();
            mision = new Mision(nombre, capacidad, pesos);
            resultado = evaluador.puedeDespegar(mision) ? Metricas.Resultado.APROBADA : Metricas.Resultado.RECHAZADA;
        } catch (NumberFormatException e) {
            invalida(intercambio, inicio, "La capacidad y los pesos deben ser números enteros.");
            return;
        } catch (IllegalArgumentException e) {
            invalida(intercambio, inicio, e.getMessage());
            return;
        }

        // El evaluador decide el resultado. Sumamos con long para informar el peso completo.
        long total = mision.cargasKg().stream().mapToLong(Integer::longValue).sum();
        long duracionNs = System.nanoTime() - inicio;
        metricas.evaluacion(resultado, duracionNs, total, mision.capacidadKg());
        RegistroJson.evento("INFO", "mision_evaluada", "mision", mision.nombre(),
            "capacidadKg", mision.capacidadKg(), "totalKg", total, "resultado", resultado.name(),
            "duracionMs", duracionNs / 1_000_000.0);
        responder(intercambio, "/evaluar", 200, JSON, RegistroJson.objeto("mision", mision.nombre(),
            "capacidadKg", mision.capacidadKg(), "totalKg", total, "resultado", resultado.name()));
    }

    private void invalida(HttpExchange intercambio, long inicio, String error) throws IOException {
        metricas.evaluacion(Metricas.Resultado.INVALIDA, System.nanoTime() - inicio, 0, 0);
        RegistroJson.evento("WARN", "mision_invalida", "error", error);
        responder(intercambio, "/evaluar", 400, JSON, RegistroJson.objeto("resultado", "INVALIDA", "error", error));
    }

    private static Map<String, String> parametros(String consulta) {
        Map<String, String> datos = new HashMap<>();
        if (consulta == null) return datos;
        // Separamos los parámetros antes de decodificar para conservar los separadores escapados.
        for (String par : consulta.split("&")) {
            String[] partes = par.split("=", 2);
            String clave = URLDecoder.decode(partes[0], StandardCharsets.UTF_8);
            String valor = partes.length == 2 ? URLDecoder.decode(partes[1], StandardCharsets.UTF_8) : "";
            datos.put(clave, valor);
        }
        return datos;
    }

    private void responder(HttpExchange intercambio, String ruta, int codigo, String tipo, String cuerpo)
            throws IOException {
        metricas.solicitud(ruta, codigo);
        enviar(intercambio, codigo, tipo, cuerpo);
    }

    private static void enviar(HttpExchange intercambio, int codigo, String tipo, String cuerpo) throws IOException {
        byte[] bytes = cuerpo.getBytes(StandardCharsets.UTF_8);
        intercambio.getResponseHeaders().set("Content-Type", tipo);
        // HEAD devuelve solo los encabezados, incluso si la solicitud falla.
        if (intercambio.getRequestMethod().equals("HEAD")) {
            intercambio.sendResponseHeaders(codigo, -1);
            return;
        }
        intercambio.sendResponseHeaders(codigo, bytes.length);
        intercambio.getResponseBody().write(bytes);
    }
}
