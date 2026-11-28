/** Evalúa las reglas de carga de una misión. */
public class EvaluadorMision {


    // Recibe una misión y deberá devolver true si cabe o false si supera la capacidad.
    // Los datos inválidos deberán generar IllegalArgumentException: revisen el enunciado.

    public boolean puedeDespegar(Mision mision) {
        if (mision == null) {
            throw new IllegalArgumentException("La misión no puede ser nula.");
        }
        int capacidadKg = mision.capacidadKg();
        if (capacidadKg <= 0) {
            throw new IllegalArgumentException(
                "La capacidad de la nave debe ser mayor que cero (recibido: " + capacidadKg + " kg).");
        }

       
        long pesoTotalKg = 0L;
        for (int pesoKg : mision.cargasKg()) {
            if (pesoKg < 0) {
                throw new IllegalArgumentException(
                    "Los pesos de la carga no pueden ser negativos (recibido: " + pesoKg + " kg).");
            }
            pesoTotalKg += pesoKg;
        }

        // Una lista vacía suma 0 kg, por lo que 0 <= capacidadKg resulta true si la capacidad es positiva.
        return pesoTotalKg <= capacidadKg;
    }
}
