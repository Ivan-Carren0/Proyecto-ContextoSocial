package cl.entrenos.activity.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

public record ActivityCoordinates(BigDecimal latitude, BigDecimal longitude) {

    private static final BigDecimal MIN_LATITUDE = new BigDecimal("-90");
    private static final BigDecimal MAX_LATITUDE = new BigDecimal("90");
    private static final BigDecimal MIN_LONGITUDE = new BigDecimal("-180");
    private static final BigDecimal MAX_LONGITUDE = new BigDecimal("180");

    public ActivityCoordinates {
        Objects.requireNonNull(latitude, "La latitud es obligatoria cuando se indican coordenadas.");
        Objects.requireNonNull(longitude, "La longitud es obligatoria cuando se indican coordenadas.");
        if (latitude.compareTo(MIN_LATITUDE) < 0 || latitude.compareTo(MAX_LATITUDE) > 0
                || longitude.compareTo(MIN_LONGITUDE) < 0 || longitude.compareTo(MAX_LONGITUDE) > 0) {
            throw new IllegalArgumentException("Las coordenadas de la actividad están fuera de rango.");
        }
        latitude = latitude.setScale(4, RoundingMode.HALF_UP);
        longitude = longitude.setScale(4, RoundingMode.HALF_UP);
    }

    @Override
    public String toString() {
        return "ActivityCoordinates[redacted]";
    }
}
