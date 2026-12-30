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
    void approximateCoordinatesRoundToTwoDecimalPlaces() {
        LocationCoordinates coordinates = new LocationCoordinates(
                new BigDecimal("-38.735"), new BigDecimal("-72.586"));

        assertThat(coordinates.latitude()).isEqualByComparingTo("-38.74");
        assertThat(coordinates.longitude()).isEqualByComparingTo("-72.59");
        assertThat(coordinates.latitude().scale()).isEqualTo(2);
        assertThat(coordinates.longitude().scale()).isEqualTo(2);
        assertThat(coordinates.toString()).isEqualTo("LocationCoordinates[redacted]");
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
