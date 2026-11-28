import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EvaluadorMisionTest {
    private final EvaluadorMision evaluador = new EvaluadorMision();

    @Test
    void aceptaCargaExactamenteIgualALaCapacidad() {
        // Entrada: capacidad 1000 kg, cargas [400, 600]. Esperado: true. Riesgo: error off-by-one (< en lugar de <=).
        var mision = new Mision("Aurora", 1000, List.of(400, 600));
        assertTrue(evaluador.puedeDespegar(mision));
    }

    @Test
    void aceptaCargaInferiorALaCapacidad() {
        // Entrada: capacidad 1000 kg, cargas [400, 500]. Esperado: true. Riesgo: cálculo incorrecto de suma.
        var mision = new Mision("Aurora", 1000, List.of(400, 500));
        assertTrue(evaluador.puedeDespegar(mision));
    }

    @Test
    void rechazaCargaSuperiorALaCapacidad() {
        // Entrada: capacidad 1000 kg, cargas [400, 601]. Esperado: false. Riesgo: no rechazar excesos por 1 kg.
        var mision = new Mision("Aurora", 1000, List.of(400, 601));
        assertFalse(evaluador.puedeDespegar(mision));
    }

    @Test
    void aceptaListaVaciaConPesoTotalCeroSiCapacidadEsPositiva() {
        // Entrada: capacidad 1000 kg, cargas []. Esperado: true (peso total 0 kg).
        // Riesgo: rechazar erróneamente misiones sin carga o fallar en bucle vacío.
        var mision = new Mision("Vacia", 1000, List.of());
        assertTrue(evaluador.puedeDespegar(mision));
    }

    @Test
    void rechazaCapacidadCeroONegativaConMensajeClaro() {
        // Entrada: capacidad 0 y -100. Esperado: IllegalArgumentException. Riesgo: aceptar capacidades inválidas.
        var errorCero = assertThrows(
            IllegalArgumentException.class,
            () -> evaluador.puedeDespegar(new Mision("Cero", 0, List.of(100))));
        assertTrue(errorCero.getMessage().contains("capacidad"));

        var errorNegativa = assertThrows(
            IllegalArgumentException.class,
            () -> evaluador.puedeDespegar(new Mision("Negativa", -100, List.of(100))));
        assertTrue(errorNegativa.getMessage().contains("capacidad"));
    }

    @Test
    void rechazaPesosNegativosConMensajeClaro() {
        // Entrada: cargas [400, -1] y [1500, -1] con capacidad 1000. Esperado: IllegalArgumentException.
        // Riesgo: restar peso del total o cortar antes de validar toda la lista.
        var errorSimple = assertThrows(
            IllegalArgumentException.class,
            () -> evaluador.puedeDespegar(new Mision("Negativo", 1000, List.of(400, -1))));
        assertTrue(errorSimple.getMessage().contains("negativos"));

        var errorTrasExceso = assertThrows(
            IllegalArgumentException.class,
            () -> evaluador.puedeDespegar(new Mision("ExcesoYNegativo", 1000, List.of(1500, -1))));
        assertTrue(errorTrasExceso.getMessage().contains("negativos"));
    }

    @Test
    void rechazaMisionNula() {
        assertThrows(IllegalArgumentException.class, () -> evaluador.puedeDespegar(null));
    }

    @Test
    void noSeDesbordaAlSumarPesosEnterosGrandes() {
        // Entrada: capacidad 1000 kg, cargas [Integer.MAX_VALUE, Integer.MAX_VALUE].
        // Esperado: false. Riesgo: desbordamiento de int a número negativo que pasaría la comparación <= capacidad.
        var mision = new Mision("PesosGrandes", 1000, List.of(Integer.MAX_VALUE, Integer.MAX_VALUE));
        assertFalse(evaluador.puedeDespegar(mision));
    }
}
