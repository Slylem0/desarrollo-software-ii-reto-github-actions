// Arrays facilita recorrer los argumentos que recibimos desde la terminal.
import java.util.Arrays;

/** Consola: nombre, capacidad y cero o más pesos en kilogramos. */
public class CentroControl {
    // Java inicia la aplicación aquí; args contiene lo escrito después del nombre de la clase.
    public static void main(String[] args) {
        // Con --galeria consultamos la API y no evaluamos una misión.
        if (args.length == 1 && args[0].equals("--galeria")) {
            // La respuesta se muestra como JSON; el servicio externo no decide si se despega.
            try { System.out.println(new GaleriaNasa(GaleriaNasa.GALERIA).consultar()); }
            // Si falla la conexión o la API responde con error, avisamos al usuario.
            catch (java.io.IOException e) { System.err.println("No se pudo consultar la galería NASA."); System.exit(3); }
            // Si se interrumpe la operación, conservamos la señal de interrupción.
            catch (InterruptedException e) { Thread.currentThread().interrupt(); System.err.println("Consulta interrumpida."); System.exit(3); }
            return;
        }
        // Con --servicio atendemos solicitudes HTTP hasta que se detiene el proceso.
        if (args.length == 1 && args[0].equals("--servicio")) {
            ServicioMisiones.iniciar();
            return;
        }
        // Para una misión se requieren al menos nombre y capacidad; las cargas son opcionales.
        if (args.length < 2) {
            System.err.println("Uso: CentroControl NOMBRE CAPACIDAD_KG [PESO_KG ...] | --galeria | --servicio");
            System.exit(2);
        }
        try {
            // El segundo argumento es la capacidad y debe convertirse de texto a entero.
            int capacidad = Integer.parseInt(args[1]);
            // Saltamos nombre y capacidad; convertimos los argumentos restantes en una lista de pesos.
            var cargas = Arrays.stream(args).skip(2).map(Integer::parseInt).toList();
            // Agrupamos los datos y enviamos la misión al evaluador.
            var mision = new Mision(args[0], capacidad, cargas);
            // El resultado booleano representa si la carga cumple la regla.
            boolean aceptada = new EvaluadorMision().puedeDespegar(mision);
            System.out.println("Misión: " + mision.nombre());
            // El operador ?: elige el mensaje según el resultado del evaluador.
            System.out.println(aceptada ? "APROBADA" : "RECHAZADA: capacidad superada");
        // Capturamos conversiones fallidas y validaciones para mostrar mensajes claros.
        } catch (NumberFormatException e) {
            System.err.println("La capacidad y los pesos deben ser números enteros.");
            System.exit(2);
        } catch (IllegalArgumentException e) {
            System.err.println("Datos inválidos: " + e.getMessage());
            System.exit(2);
        // Al inicio, esta excepción señala la funcionalidad que deben completar.
        } catch (UnsupportedOperationException e) {
            System.err.println(e.getMessage());
            System.exit(2);
        }
    }
}
