package cl.entrenos.jobs;

import java.time.Duration;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Bounds the time a scheduled dispatcher may spend starting email attempts.
 *
 * The 30-second start margin covers the configured SMTP connect/read/write
 * timeouts (25 seconds total) and a small allowance to persist the result.
 */
public final class DispatchBudget {
    private static final Duration MINIMUM_REMAINING_FOR_EMAIL = Duration.ofSeconds(30);
    private static final DispatchBudget UNBOUNDED = new DispatchBudget(null, null, true);

    private final long startedAtNanos;
    private final long budgetNanos;
    private final LongSupplier nanoTime;
    private final boolean unbounded;

    private DispatchBudget(Duration duration, LongSupplier nanoTime, boolean unbounded) {
        this.unbounded = unbounded;
        this.nanoTime = nanoTime;
        this.startedAtNanos = unbounded ? 0 : nanoTime.getAsLong();
        this.budgetNanos = unbounded ? Long.MAX_VALUE : duration.toNanos();
    }

    public static DispatchBudget forDuration(Duration duration) {
        return forDuration(duration, System::nanoTime);
    }

    public static DispatchBudget forDuration(Duration duration, LongSupplier nanoTime) {
        Objects.requireNonNull(duration, "duration");
        Objects.requireNonNull(nanoTime, "nanoTime");
        if (duration.isNegative() || duration.isZero()) {
            throw new IllegalArgumentException("El presupuesto del despacho debe ser positivo.");
        }
        return new DispatchBudget(duration, nanoTime, false);
    }

    public static DispatchBudget unbounded() {
        return UNBOUNDED;
    }

    /** Returns false early enough to avoid beginning a send near the job limit. */
    public boolean canStartEmailAttempt() {
        if (unbounded) {
            return true;
        }
        long elapsed = nanoTime.getAsLong() - startedAtNanos;
        return elapsed < budgetNanos
                && budgetNanos - elapsed >= MINIMUM_REMAINING_FOR_EMAIL.toNanos();
    }
}
