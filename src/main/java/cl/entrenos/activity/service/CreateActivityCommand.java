package cl.entrenos.activity.service;

import java.time.LocalDate;
import java.time.LocalTime;

public record CreateActivityCommand(String title, String category, LocalDate date, LocalTime time,
                                    String location, Integer durationMinutes, Integer capacity,
                                    String description, String accessibilityOptions) {
}
