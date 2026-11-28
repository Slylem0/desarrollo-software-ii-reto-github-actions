import java.time.Instant;
import java.util.StringJoiner;

/** Comparte el formato JSON entre las respuestas HTTP y el registro. */
final class RegistroJson {
    private RegistroJson() {}

    static String objeto(Object... campos) {
        var json = new StringJoiner(",", "{", "}");
        for (int i = 0; i < campos.length; i += 2) {
            Object valor = campos[i + 1];
            json.add(cadena((String) campos[i]) + ":" +
                (valor instanceof String texto ? cadena(texto) : valor));
        }
        return json.toString();
    }

    // Escapamos las comillas, las barras inversas y los caracteres de control de JSON.
    static String cadena(String texto) {
        var salida = new StringBuilder("\"");
        for (int i = 0; i < texto.length(); i++) {
            char caracter = texto.charAt(i);
            switch (caracter) {
                case '"' -> salida.append("\\\"");
                case '\\' -> salida.append("\\\\");
                default -> {
                    if (caracter < 32) salida.append(String.format("\\u%04x", (int) caracter));
                    else salida.append(caracter);
                }
            }
        }
        return salida.append('"').toString();
    }

    static void evento(String nivel, String evento, Object... campos) {
        Object[] datos = new Object[6 + campos.length];
        datos[0] = "ts";
        datos[1] = Instant.now().toString();
        datos[2] = "nivel";
        datos[3] = nivel;
        datos[4] = "evento";
        datos[5] = evento;
        System.arraycopy(campos, 0, datos, 6, campos.length);
        System.out.println(objeto(datos));
    }
}
