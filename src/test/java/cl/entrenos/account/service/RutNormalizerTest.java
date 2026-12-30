package cl.entrenos.account.service;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RutNormalizerTest {

    @ParameterizedTest
    @CsvSource({
            "12.345.678-5, 12345678-5",
            "12345678-5, 12345678-5",
            "123456785, 12345678-5",
            "6.000.000-k, 6000000-K",
            "6000000-K, 6000000-K",
            "00000001-9, 1-9",
            "14-0, 14-0"
    })
    void shouldNormalizeValidRut(String input, String expected) {

        assertEquals(expected, RutNormalizer.normalize(input));
        assertTrue(RutNormalizer.isValid(input));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "12.345.678-6",
            "12345678-A",
            "ABC",
            "123456789-0",
            "12.34.567-5",
            "00000000-0"
    })
    void shouldRejectInvalidRut(String input) {

        assertFalse(RutNormalizer.isValid(input));

        assertThrows(
                IllegalArgumentException.class,
                () -> RutNormalizer.normalize(input)
        );
    }
}