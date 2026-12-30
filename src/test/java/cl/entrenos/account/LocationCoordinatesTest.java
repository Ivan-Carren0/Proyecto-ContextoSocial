package cl.entrenos.account;

import cl.entrenos.account.domain.LocationCoordinates;
import cl.entrenos.account.domain.PersonProfile;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class LocationCoordinatesTest {

    @Test
    void approximateCoordinatesRoundToFourDecimalPlaces() {
        LocationCoordinates coordinates = new LocationCoordinates(
                new BigDecimal("-38.73504"), new BigDecimal("-72.58606"));

        assertThat(coordinates.latitude()).isEqualByComparingTo("-38.7350");
        assertThat(coordinates.longitude()).isEqualByComparingTo("-72.5861");
        assertThat(coordinates.latitude().scale()).isEqualTo(4);
        assertThat(coordinates.longitude().scale()).isEqualTo(4);
        assertThat(coordinates.toString()).isEqualTo("LocationCoordinates[redacted]");
    }

    @Test
    void acceptsGeographicBoundariesAtFourDecimalPlaces() {
        LocationCoordinates northEast = new LocationCoordinates(
                new BigDecimal("90"), new BigDecimal("180"));

        assertThat(northEast.latitude()).isEqualByComparingTo("90.0000");
        assertThat(northEast.longitude()).isEqualByComparingTo("180.0000");
    }

    @Test
    void rejectsMissingCoordinatePairAndOutOfRangeValues() {
        assertThatIllegalArgumentException().isThrownBy(() ->
                new LocationCoordinates(new BigDecimal("-38.7"), null));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new LocationCoordinates(new BigDecimal("90.01"), new BigDecimal("-72.5")));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new LocationCoordinates(new BigDecimal("-38.7"), new BigDecimal("180.01")));
    }

    @Test
    void disablingLocationClearsCoordinatesAndKeepsManualCommune() {
        PersonProfile profile = new PersonProfile("Persona", 1958, null, "Temuco", Set.of());
        profile.updateLocationPreference(true,
                new LocationCoordinates(new BigDecimal("-38.73"), new BigDecimal("-72.59")));

        profile.updateLocationPreference(false, null);

        assertThat(profile.isLocationEnabled()).isFalse();
        assertThat(profile.getApproximateLatitude()).isNull();
        assertThat(profile.getApproximateLongitude()).isNull();
        assertThat(profile.getCommune()).isEqualTo("Temuco");
    }

    @Test
    void publicProfileProjectionDoesNotExposeLocationCoordinates() {
        assertThat(cl.entrenos.account.service.PublicPersonProfileView.class.getRecordComponents())
                .extracting(component -> component.getName())
                .doesNotContain("locationEnabled", "approximateLatitude", "approximateLongitude");
    }
}
