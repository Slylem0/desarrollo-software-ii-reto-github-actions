import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Permite que Docker compruebe la salud del servicio con el JDK. */
public class SaludCheck {
    private static final Duration LIMITE = Duration.ofSeconds(2);

    public static void main(String[] args) {
        int codigo;
        try {
            codigo = comprobar(ServicioMisiones.puertoConfigurado());
        } catch (IllegalArgumentException e) {
            codigo = 1;
        }
        System.exit(codigo);
    }

    static int comprobar(int puerto) {
        var cliente = HttpClient.newBuilder().connectTimeout(LIMITE).build();
        var solicitud = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + puerto + "/health"))
            .timeout(LIMITE).GET().build();
        var pendiente = cliente.sendAsync(solicitud, HttpResponse.BodyHandlers.ofString());
        try {
            // El límite también cubre la espera por el cuerpo completo.
            var respuesta = pendiente.get(LIMITE.toMillis(), TimeUnit.MILLISECONDS);
            return respuesta.statusCode() == 200 && estaArriba(respuesta.body()) ? 0 : 1;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return 1;
        } catch (ExecutionException | TimeoutException e) {
            return 1;
        } finally {
            pendiente.cancel(true);
        }
    }

    // /health responde un JSON pequeño y generado por nosotros: basta con buscar el campo exacto.
    private static boolean estaArriba(String cuerpo) {
        return cuerpo.replace(" ", "").contains("\"estado\":\"UP\"");
    }
}
