package cl.entrenos.activity.service;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

public final class OrganizationPostContentPolicy {

    private static final Pattern PROHIBITED_CONTENT = Pattern.compile(
                    "\\b(?:creditos?|prestamos?|adelantos?|anticipos?)\\b"
    );

    private OrganizationPostContentPolicy() { }

    public static void validate(String field, String content) {

        if (content == null) { return; }

        String normalized = Normalizer.normalize(content, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT);

        if (PROHIBITED_CONTENT.matcher(normalized).find()) {

            throw new InvalidOrganizationPostException(
                    field,
                    "No se permiten publicaciones relacionadas con "
                            + "créditos, préstamos, adelantos o anticipos de dinero."
            );
        }
    }
}