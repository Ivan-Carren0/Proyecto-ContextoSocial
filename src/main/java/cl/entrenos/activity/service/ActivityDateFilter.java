package cl.entrenos.activity.service;

import java.util.Locale;

public enum ActivityDateFilter {
    ALL("all", "Todas"),
    TODAY("today", "Hoy"),
    WEEK("week", "Esta semana");

    private final String parameterValue;
    private final String label;

    ActivityDateFilter(String parameterValue, String label) {
        this.parameterValue = parameterValue;
        this.label = label;
    }

    public String getParameterValue() {
        return parameterValue;
    }

    public String getLabel() {
        return label;
    }

    public static ActivityDateFilter fromParameter(String value) {
        if (value == null || value.isBlank()) {
            return ALL;
        }
        String normalized = value.strip().toLowerCase(Locale.ROOT);
        for (ActivityDateFilter filter : values()) {
            if (filter.parameterValue.equals(normalized)) {
                return filter;
            }
        }
        throw new InvalidActivitySearchException("date", "Selecciona Todas, Hoy o Esta semana.");
    }
}
