package cl.entrenos.activity.service;

import java.time.LocalDate;
import java.time.LocalTime;
import java.math.BigDecimal;

public record CreateActivityCommand(String title, String category, LocalDate date, LocalTime time,
                                    String location, Integer durationMinutes, Integer capacity,
                                    String description, String accessibilityOptions, String commune,
                                    BigDecimal locationLatitude, BigDecimal locationLongitude) {

    public CreateActivityCommand(String title, String category, LocalDate date, LocalTime time,
                                 String location, Integer durationMinutes, Integer capacity,
                                 String description, String accessibilityOptions) {
        this(title, category, date, time, location, durationMinutes, capacity, description,
                accessibilityOptions, null, null, null);
    }
}
