package cl.entrenos.account.service;

import java.util.Locale;

public final class RutNormalizer {

    private RutNormalizer() { }

    public static String normalize(String rut) {

        if (rut == null || rut.isBlank()) {
            throw new IllegalArgumentException("El RUT es obligatorio.");
        }

        String input = rut.strip().toUpperCase(Locale.ROOT);

        if (!input.matches("(?:[0-9]{1,8}|[0-9]{1,3}(?:\\.[0-9]{3}){1,2})-?[0-9K]")) {
            throw new IllegalArgumentException("El formato del RUT es inválido.");
        }

        String cleaned = input.replace(".", "").replace("-", "");

        String body = cleaned.substring(0, cleaned.length() - 1);
        char verifier = cleaned.charAt(cleaned.length() - 1);

        if (body.length() > 8 || Integer.parseInt(body) == 0) {
            throw new IllegalArgumentException("El RUT es inválido.");
        }
        body = String.valueOf(Integer.parseInt(body));

        if (calculateVerifier(body) != verifier) {
            throw new IllegalArgumentException("El dígito verificador del RUT es inválido.");
        }
        return body + "-" + verifier;
    }

    public static boolean isValid(String rut) {
        try {
            normalize(rut);
            return true;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private static char calculateVerifier(String body) {

        int sum = 0;
        int multiplier = 2;

        for (int i = body.length() - 1; i >= 0; i--) {
            sum += Character.getNumericValue(body.charAt(i)) * multiplier;
            multiplier++;

            if (multiplier > 7) {
                multiplier = 2;
            }
        }
        int result = 11 - (sum % 11);

        if (result == 11) { return '0'; }
        if (result == 10) { return 'K'; }
        return Character.forDigit(result, 10);
    }
}