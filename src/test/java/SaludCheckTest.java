import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class SaludCheckTest {
    @Test
    void saleConCeroParaElServicioSaludable() throws Exception {
        try (var servicio = new ServicioMisiones(0)) {
            assertEquals(0, ejecutar(servicio.puerto()));
        }
    }

    @Test
    void saleConUnoSiElEstadoOElCodigoHttpNoIndicanSalud() throws Exception {
        var servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0, "/health", intercambio -> {
            try (intercambio) {
                byte[] cuerpo = "{\"estado\":\"DOWN\"}".getBytes(StandardCharsets.UTF_8);
                intercambio.sendResponseHeaders(200, cuerpo.length);
                intercambio.getResponseBody().write(cuerpo);
            }
        });
        servidor.start();
        try {
            assertEquals(1, ejecutar(servidor.getAddress().getPort()));
            servidor.removeContext("/health");
            assertEquals(1, ejecutar(servidor.getAddress().getPort()));
        } finally {
            servidor.stop(0);
        }
    }

    private static int ejecutar(int puerto) throws Exception {
        var comando = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
            "-cp", Path.of(SaludCheck.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString(),
            "SaludCheck");
        comando.environment().put("PUERTO", Integer.toString(puerto));
        var proceso = comando.inheritIO().start();
        try {
            assertTrue(proceso.waitFor(10, TimeUnit.SECONDS));
            return proceso.exitValue();
        } finally {
            if (proceso.isAlive()) proceso.destroyForcibly();
        }
    }
}
