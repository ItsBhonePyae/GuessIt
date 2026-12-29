package MainApp.api;

/**
 * Tiny shared per-provider rate limiter. Calls reserve evenly spaced slots so
 * the whole server process respects one provider budget.
 */
public final class ProviderRateLimiter {

    private final long intervalNanos;
    private long nextSlotNanos;

    public ProviderRateLimiter(long intervalNanos) {
        this.intervalNanos = Math.max(0L, intervalNanos);
    }

    public void acquire() throws ApiException {
        if (intervalNanos <= 0L) {
            return;
        }
        long waitNanos;
        synchronized (this) {
            long now = System.nanoTime();
            long slot = Math.max(now, nextSlotNanos);
            nextSlotNanos = slot + intervalNanos;
            waitNanos = slot - now;
        }
        if (waitNanos > 0L) {
            try {
                long millis = waitNanos / 1_000_000L;
                int nanos = (int) (waitNanos % 1_000_000L);
                Thread.sleep(millis, nanos);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ApiException(0, true, "Rate-limit wait was interrupted.", e);
            }
        }
    }
}
