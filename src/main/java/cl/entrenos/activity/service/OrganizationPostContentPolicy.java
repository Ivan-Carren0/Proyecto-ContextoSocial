package cl.entrenos.activity.service;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

public final class OrganizationPostContentPolicy {

    private static final String PRODUCT =
            "(?:microcreditos?|creditos?|microprestamos?|prestamos?|"
                    + "financiamiento\\s+(?:rapido|inmediato|facil|personal)|"
                    + "(?:adelantos?|anticipos?)\\s+(?:(?:de|en)\\s+)?"
                    + "(?:dinero|efectivo|sueldo|salario|salarial|salariales|nomina|pension)|"
                    + "(?:dinero|efectivo)\\s+(?:rapido|inmediato|facil|al instante))";

    private static final Pattern FINANCIAL_CONTENT =
            Pattern.compile("\\b" + PRODUCT + "\\b");

    private static final Pattern NON_FINANCIAL_CONTENT = Pattern.compile(
            "\\b(?:creditos?\\s+(?:academicos?|universitarios?|curriculares?)|"
                    + "prestamos?\\s+de\\s+(?:libros?|bicicletas?|materiales?|equipos?|herramientas?)|"
                    + "prestar\\s+(?:libros?|bicicletas?|materiales?|equipos?|herramientas?)|"
                    + "prest(?:o|as|a|amos|an|e|en|aba|aban|are|ara|aran|aria|arias|"
                    + "ariamos|arian)\\s+(?:libros?|bicicletas?|materiales?|equipos?|herramientas?)|"
                    + "prestamos\\s+servicios)\\b"
    );

    private static final Pattern EDUCATIONAL_CONTENT = Pattern.compile(
            "\\b(?:taller(?:es)?\\s+(?:educativos?|educativas?)|educacion financiera|"
                    + "prevencion de (?:estafas|fraudes)|"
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

    private static final String FINANCIAL_OFFER_VERB =
            "(?:prestar|presto|prestas|presta|prestamos|prestan|preste|presten|"
                    + "prestaba|prestaban|prestare|prestaras|prestara|prestaran|"
                    + "prestaria|prestarias|prestariamos|prestarian|"
                    + "financiar|financio|financias|financia|financiamos|financian|"
                    + "financie|financien|financiaba|financiaban|financiare|"
                    + "financiara|financiaran|financiaria|financiarian|"
                    + "acreditar|acredito|acreditas|acredita|acreditamos|acreditan|"
                    + "conceder|concedo|concedes|concede|concedemos|conceden|"
                    + "otorgar|otorgo|otorgas|otorga|otorgamos|otorgan|"
                    + "aprobar|apruebo|apruebas|aprueba|aprobamos|aprueban|"
                    + "adelantar|adelanto|adelantas|adelanta|adelantamos|adelantan|"
                    + "anticipar|anticipo|anticipas|anticipa|anticipamos|anticipan|"
                    + "ofrecer|ofrezco|ofreces|ofrece|ofrecemos|ofrecen|ofrezca|ofrezcan|"
                    + "ofrecia|ofrecian|ofrecere|ofrecera|ofreceran|ofreceria|ofrecerian|"
                    + "entregar|entrego|entregas|entrega|entregamos|entregan|entregue|entreguen|"
                    + "entregaba|entregaban|entregare|entregara|entregaran|entregaria|entregarian|"
                    + "facilitar|facilito|facilitas|facilita|facilitamos|facilitan|"
                    + "hago|haces|hace|hacemos|hacen|hare|hara|haran|haria|harian|"
                    + "doy|das|da|damos|dan|di|dio|dieron|dare|dara|daran|daria|darian)";

    private static final String FINANCIAL_OFFER_TARGET =
            "(?:" + PRODUCT + "|dinero|efectivo|plata|lucas|sueldo|salario|nomina)";

    private static final Pattern FINANCIAL_VERBAL_OFFER = Pattern.compile(
            "\\b(?:(?:te|le|les)\\s+)?" + FINANCIAL_OFFER_VERB + "\\s+"
                    + "(?:(?:tu|tus|un|una|el|la|los|las|ahora|hoy)\\s+){0,3}"
                    + FINANCIAL_OFFER_TARGET + "\\b"
    );

    private static final Pattern CASH_CONTACT = Pattern.compile(
            "\\b(?:solicita(?:r)?|pide|obten|consigue|recibe|te damos|ofrecemos|entregamos)\\s+"
                    + "(?:(?:tu|tus|un|una|el|la|ahora|hoy)\\s+){0,3}"
                    + "(?:dinero|efectivo|plata|lucas)\\b.{0,60}\\b"
                    + "(?:(?:por chat|por whatsapp|por telegram|por mensaje privado|"
                    + "enlace de solicitud|link de solicitud)\\b|https?://|www\\.|wa\\.me/|t\\.me/)"
    );

    private static final Pattern COMMUNITY_AID_SUPPORT = Pattern.compile(
            "\\b(?:dinero|plata|recursos?)\\s+para\\s+"
                    + "(?:(?:un|una|el|la)\\s+)?"
                    + "(?:apoyo|ayuda|proyecto|programa|iniciativa|actividad|beneficio)\\s+"
                    + "(?:comunitario|comunitaria|social|vecinal|educativo|educativa|cultural)\\b"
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

        boolean verbalOffer =
                FINANCIAL_VERBAL_OFFER.matcher(normalized).find();

        boolean cashContact =
                CASH_CONTACT.matcher(normalized).find();

        boolean communityAidSupport =
                COMMUNITY_AID_SUPPORT.matcher(normalized).find();

        if (offer || (verbalOffer && !communityAidSupport) || cashContact || (financial && !educational)) {

            throw new InvalidOrganizationPostException(
                    field,
                    "No se permiten ofertas de créditos, préstamos, "
                            + "adelantos o anticipos de dinero."
            );
        }
    }
}
