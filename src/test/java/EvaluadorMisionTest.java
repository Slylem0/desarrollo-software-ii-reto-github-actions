import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Pruebas de la regla de capacidad. Cada prueba indica entrada, esperado y riesgo cubierto. */
class EvaluadorMisionTest {
    private final EvaluadorMision evaluador = new EvaluadorMision();

    private boolean evaluar(int capacidad, Integer... pesos) {
        return evaluador.puedeDespegar(new Mision("Prueba", capacidad, List.of(pesos)));
    }

    // Entrada: 1000 kg con 400 + 600. Esperado: aprobada.
    // Riesgo: usar < en lugar de <= y rechazar una carga que cabe justo.
    @Test void apruebaCargaIgualALaCapacidad() {
        assertTrue(evaluar(1000, 400, 600));
    }

    // Entrada: 1000 kg con 400 + 601. Esperado: rechazada.
    // Riesgo: dejar despegar una nave con 1 kg de sobrepeso.
    @Test void rechazaCargaSuperiorAlLimite() {
        assertFalse(evaluar(1000, 400, 601));
    }

    // Entrada: 1000 kg con 400 + 599. Esperado: aprobada.
    // Riesgo: rechazar cargas que quedan holgadamente dentro del límite.
    @Test void apruebaCargaInferiorAlLimite() {
        assertTrue(evaluar(1000, 400, 599));
    }

    // Entrada: 1000 kg con un peso de -1. Esperado: IllegalArgumentException.
    // Riesgo: un peso negativo restaría al total y ocultaría un sobrepeso real.
    @Test void rechazaPesoNegativo() {
        var error = assertThrows(IllegalArgumentException.class, () -> evaluar(1000, -1));
        assertTrue(error.getMessage().contains("negativos"));
    }

    // Entrada: 1000 kg con 1200 y -300 (suma 900). Esperado: IllegalArgumentException.
    // Riesgo: validar solo el total y aceptar una carga que en realidad pesa 1200 kg.
    @Test void pesoNegativoNoCompensaSobrepeso() {
        assertThrows(IllegalArgumentException.class, () -> evaluar(1000, 1200, -300));
    }

    // Entrada: capacidad 0 y capacidad -5. Esperado: IllegalArgumentException en ambos casos.
    // Riesgo: aceptar una nave sin capacidad, o confundir capacidad 0 con "todo vacío está bien".
    @Test void rechazaCapacidadCeroONegativa() {
        var error = assertThrows(IllegalArgumentException.class, () -> evaluar(0));
        assertTrue(error.getMessage().contains("capacidad"));
        assertThrows(IllegalArgumentException.class, () -> evaluar(-5, 10));
    }

    // Entrada: 1000 kg sin cargas. Esperado: aprobada (peso total 0).
    // Riesgo: fallar o rechazar cuando la lista está vacía.
    @Test void apruebaListaVacia() {
        assertTrue(evaluar(1000));
    }

    // Entrada: capacidad Integer.MAX_VALUE con tres pesos de Integer.MAX_VALUE. Esperado: rechazada.
    // Riesgo: con int la suma se desborda a un número pequeño o negativo y la nave "cabe".
    @Test void sumaDePesosGrandesNoSeDesborda() {
        int max = Integer.MAX_VALUE;
        assertFalse(evaluar(max, max, max, max));
        // Y si la suma grande sí cabe exactamente, se acepta.
        assertTrue(evaluar(max, max - 1, 1));
    }

    // Entrada: misión nula. Esperado: IllegalArgumentException.
    // Riesgo: un NullPointerException sin mensaje claro para el operador.
    @Test void rechazaMisionNula() {
        assertThrows(IllegalArgumentException.class, () -> evaluador.puedeDespegar(null));
    }
}
