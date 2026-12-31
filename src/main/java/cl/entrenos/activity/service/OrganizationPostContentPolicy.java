package cl.entrenos.activity.service;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

public final class OrganizationPostContentPolicy {

    private static final String PRODUCT =
            "(?:microcreditos?|creditos?|microprestamos?|prestamos?|"
                    + "financiamiento\\s+(?:rapido|inmediato|facil|personal)|"
                    + "(?:adelantos?|anticipos?)\\s+(?:(?:de|en)\\s+)?"
                    + "(?:dinero|efectivo|sueldo|salario|nomina|pension)|"
                    + "(?:dinero|efectivo)\\s+(?:rapido|inmediato|facil|al instante))";

    private static final Pattern FINANCIAL_CONTENT =
            Pattern.compile("\\b" + PRODUCT + "\\b");

    private static final Pattern NON_FINANCIAL_CONTENT = Pattern.compile(
            "\\b(?:creditos?\\s+(?:academicos?|universitarios?|curriculares?)|"
                    + "prestamos?\\s+de\\s+(?:libros?|bicicletas?|materiales?|equipos?|herramientas?)|"
                    + "prestamos\\s+servicios)\\b"
    );

    private static final Pattern EDUCATIONAL_CONTENT = Pattern.compile(
            "\\b(?:educacion financiera|prevencion de (?:estafas|fraudes)|"
                    + "alerta (?:de|sobre) (?:estafas|fraudes)|"
                    + "riesgos? (?:de|del) (?:los |las )?(?:creditos?|prestamos?)|"
                    + "como evitar (?:estafas|fraudes))\\b"
    );

    private static final Pattern DIRECT_OFFER = Pattern.compile(
            "\\b(?:solicita(?:r)?|pide|obten|consigue|contrata|tramita|"
                    + "ofrecemos|otorgamos|aprobamos|te prestamos)\\s+"
                    + "(?:(?:tu|tus|un|una|el|la|los|las|nuevos?|ahora|hoy)\\s+){0,3}"
                    + PRODUCT + "\\b"
    );

    private static final Pattern CASH_CONTACT = Pattern.compile(
            "\\b(?:solicita(?:r)?|pide|obten|consigue|recibe|te damos|ofrecemos|entregamos)\\s+"
                    + "(?:(?:tu|tus|un|una|el|la|ahora|hoy)\\s+){0,3}"
                    + "(?:dinero|efectivo)\\b.{0,60}\\b"
                    + "(?:(?:por chat|por whatsapp|por telegram|por mensaje privado|"
                    + "enlace de solicitud|link de solicitud)\\b|https?://|www\\.|wa\\.me/|t\\.me/)"
    );

    private OrganizationPostContentPolicy() {
    }

    public static void validate(String field, String content) {

        if (content == null || content.isBlank()) {
            return;
        }

        String normalized = Normalizer.normalize(
                        content,
                        Normalizer.Form.NFKD
                )
                .replaceAll("\\p{M}", "")
                .replaceAll("\\p{Cf}", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", " ");

        normalized = NON_FINANCIAL_CONTENT
                .matcher(normalized)
                .replaceAll(" ");

        boolean financial =
                FINANCIAL_CONTENT.matcher(normalized).find();

        boolean educational =
                EDUCATIONAL_CONTENT.matcher(normalized).find();

        boolean offer =
                DIRECT_OFFER.matcher(normalized).find();

        boolean cashContact =
                CASH_CONTACT.matcher(normalized).find();

        if (offer || cashContact || (financial && !educational)) {

            throw new InvalidOrganizationPostException(
                    field,
                    "No se permiten ofertas de créditos, préstamos, "
                            + "adelantos o anticipos de dinero."
            );
        }
    }
}