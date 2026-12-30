package cl.entrenos.account.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "entrenos.access.rate-limit")
public class AuthRateLimitProperties {

    private int maxAttempts = 5;
    private Duration window = Duration.ofMinutes(15);
    private String hashKey = "local-development-key";

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public void setMaxAttempts(int maxAttempts) {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("El límite de intentos debe ser mayor que cero.");
        }
        this.maxAttempts = maxAttempts;
    }

    public Duration getWindow() {
        return window;
    }

    public String getHashKey() {
        return hashKey;
    }

    public void setHashKey(String hashKey) {
        if (hashKey == null || hashKey.isBlank()) {
            this.hashKey = "local-development-key";
            return;
        }
        this.hashKey = hashKey;
    }

    public void setWindow(Duration window) {
        if (window == null || window.isNegative() || window.isZero()) {
            throw new IllegalArgumentException("La ventana de intentos debe ser positiva.");
        }
        this.window = window;
    }
}
