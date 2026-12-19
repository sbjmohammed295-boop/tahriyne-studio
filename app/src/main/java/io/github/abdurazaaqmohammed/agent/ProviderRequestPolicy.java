package io.github.abdurazaaqmohammed.agent;

/**
 * How a chat request is shaped and paced for the provider behind a base URL.
 *
 * <p>The free providers Studio ships with are shared, rate limited endpoints. Measured on
 * 2026-12-19, the one 2.8 defaults to (Pollinations) answers a plain request in under a second,
 * refuses a request that carries tools with a model-alias error, and answers a third request
 * inside 45 seconds with 402 "one reply every 45 seconds per network". The paid routes do not
 * behave that way. So the request shape, the pacing and the retry live here, as plain logic that
 * can be tested without a phone or a network.
 */
public final class ProviderRequestPolicy {

    /** The free tier's own limit: one reply every 45 seconds per network. */
    public static final long FREE_MIN_GAP_MS = 45_000L;

    /** How long to wait when the provider names no wait of its own. */
    public static final long DEFAULT_RETRY_MS = 45_000L;

    /** Never sleep longer than this inside a turn, even if a header asks for more. */
    public static final long MAX_WAIT_MS = 90_000L;

    private ProviderRequestPolicy() {
    }

    /** Set by a test that has to stand a local server in for a free provider. Never set in the app. */
    static Boolean freeOverrideForTest;

    /** True when the base URL belongs to a provider that needs no key and is shared. */
    public static boolean isFreeProvider(String baseUrl) {
        if (freeOverrideForTest != null) return freeOverrideForTest;
        ProviderCatalog.Provider provider = ProviderCatalog.byUrl(baseUrl);
        return provider != null && provider.free;
    }

    /**
     * A free provider gets no tools: the endpoint either rejects the request outright or answers
     * the tool call with another request inside the window, which the limit then refuses.
     */
    public static boolean sendsTools(boolean freeProvider) {
        return !freeProvider;
    }

    /** How long to wait before this request so the free tier's per-network limit is respected. */
    public static long waitBeforeMs(boolean freeProvider, long nowMs, long lastRequestMs) {
        if (!freeProvider || lastRequestMs <= 0) return 0;
        long since = nowMs - lastRequestMs;
        if (since < 0) return FREE_MIN_GAP_MS;
        return since >= FREE_MIN_GAP_MS ? 0 : FREE_MIN_GAP_MS - since;
    }

    /**
     * The wait a rate-limit answer asks for, in milliseconds, or -1 when this is not a rate limit
     * and the turn should fail as it does today.
     */
    public static long retryDelayMs(int status, String retryAfterHeader, String body) {
        if (status != 402 && status != 429) return -1;
        Long header = seconds(retryAfterHeader);
        if (header != null) return clamp(header * 1000L);
        Long inBody = retrySecondsInBody(body);
        if (inBody != null) return clamp(inBody * 1000L);
        return DEFAULT_RETRY_MS;
    }

    /** One retry, then the turn fails with the provider's own message. */
    public static boolean retriesOnce(int attemptsSoFar) {
        return attemptsSoFar == 0;
    }

    /** Reads "42" or "42.5" from a Retry-After header, or null when it is not a number. */
    static Long seconds(String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return null;
        try {
            return (long) Math.ceil(Double.parseDouble(trimmed));
        } catch (NumberFormatException notANumber) {
            return null;
        }
    }

    /** Reads "Retry after 42s" out of a provider's JSON error message, or null. */
    static Long retrySecondsInBody(String body) {
        if (body == null) return null;
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("retry\\s+after\\s+(\\d+)\\s*s?", java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(body);
        if (!matcher.find()) return null;
        try {
            return Long.parseLong(matcher.group(1));
        } catch (NumberFormatException notANumber) {
            return null;
        }
    }

    private static long clamp(long ms) {
        return Math.max(1000L, Math.min(MAX_WAIT_MS, ms));
    }
}
