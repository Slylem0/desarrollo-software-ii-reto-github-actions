/** Evalúa las reglas de carga de una misión. */
public class EvaluadorMision {
    // Devuelve true si la carga cabe en la nave y false si supera la capacidad.
    // Los datos inválidos generan IllegalArgumentException con un mensaje claro.
    public boolean puedeDespegar(Mision mision) {
        // Sin misión no hay nada que evaluar: lo tratamos como dato inválido.
        if (mision == null) throw new IllegalArgumentException("la misión no puede ser nula");
        // Una nave sin capacidad positiva no puede llevar nada, ni siquiera una carga vacía.
        if (mision.capacidadKg() <= 0)
            throw new IllegalArgumentException("la capacidad debe ser mayor que cero (recibido: "
                + mision.capacidadKg() + " kg)");
        // Usamos long: la suma de varios int grandes desbordaría un int y daría un total falso.
        long totalKg = 0;
        for (int pesoKg : mision.cargasKg()) {
            // Un peso negativo no tiene sentido físico y podría "compensar" otras cargas.
            if (pesoKg < 0)
                throw new IllegalArgumentException("los pesos no pueden ser negativos (recibido: "
                    + pesoKg + " kg)");
            totalKg += pesoKg;
        }
        // Se acepta si la carga total es menor o igual a la capacidad (el límite exacto cabe).
        return totalKg <= mision.capacidadKg();
    }
}
