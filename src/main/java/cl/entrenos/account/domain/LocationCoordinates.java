package cl.entrenos.account.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Approximate coordinates rounded to two decimals, pending product confirmation before integration. */
public record LocationCoordinates(BigDecimal latitude, BigDecimal longitude) {

    private static final BigDecimal MIN_LATITUDE = new BigDecimal("-90");
    private static final BigDecimal MAX_LATITUDE = new BigDecimal("90");
    private static final BigDecimal MIN_LONGITUDE = new BigDecimal("-180");
    private static final BigDecimal MAX_LONGITUDE = new BigDecimal("180");

    public LocationCoordinates {
        if (latitude == null || longitude == null) {
            throw new IllegalArgumentException("Completa ambas coordenadas de ubicación.");
        }
        if (latitude.compareTo(MIN_LATITUDE) < 0 || latitude.compareTo(MAX_LATITUDE) > 0
                || longitude.compareTo(MIN_LONGITUDE) < 0 || longitude.compareTo(MAX_LONGITUDE) > 0) {
            throw new IllegalArgumentException("La ubicación indicada no es válida.");
        }
        latitude = latitude.setScale(2, RoundingMode.HALF_UP);
        longitude = longitude.setScale(2, RoundingMode.HALF_UP);
    }

    @Override
    public String toString() {
        return "LocationCoordinates[redacted]";
    }
}
