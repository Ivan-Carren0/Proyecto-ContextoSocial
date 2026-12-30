package cl.entrenos.account.service;

import java.util.List;
import java.util.Set;

public final class InterestCatalog {

    private static final List<String> OPTIONS = List.of(
            "Caminatas", "Lectura", "Baile", "Viajes", "Talleres", "Conversar");
    private static final Set<String> OPTION_SET = Set.copyOf(OPTIONS);

    private InterestCatalog() {
    }

    public static List<String> options() {
        return OPTIONS;
    }

    public static boolean containsAll(Set<String> values) {
        return values != null && OPTION_SET.containsAll(values);
    }
}
