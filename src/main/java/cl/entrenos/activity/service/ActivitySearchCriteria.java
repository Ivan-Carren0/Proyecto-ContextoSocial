package cl.entrenos.activity.service;

import java.math.BigDecimal;

public record ActivitySearchCriteria(String q, String category, String date, String commune, BigDecimal nearKm) {
}
