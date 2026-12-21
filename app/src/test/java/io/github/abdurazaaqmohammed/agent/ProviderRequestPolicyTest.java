package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The free-AI policy, tested without a phone or a network. The numbers come from the provider's
 * own answers on 2026-12-19: one reply every 45 seconds per network, and a JSON body that says
 * "Retry after 42s".
 */
public class ProviderRequestPolicyTest {

    @Test
    public void freeProvidersAreTheKeylessOnes() {
        assertTrue(ProviderRequestPolicy.isFreeProvider("https://text.pollinations.ai/openai"));
        assertTrue(ProviderRequestPolicy.isFreeProvider("https://flm.stonech.at/v1"));
        assertTrue(ProviderRequestPolicy.isFreeProvider("https://blockrun.ai/api/v1"));
        assertFalse(ProviderRequestPolicy.isFreeProvider("https://api.openai.com/v1"));
        assertFalse(ProviderRequestPolicy.isFreeProvider("https://generativelanguage.googleapis.com/v1beta/openai"));
        assertFalse(ProviderRequestPolicy.isFreeProvider(null));
    }

    @Test
    public void freeProvidersAreSentNoTools() {
        assertFalse(ProviderRequestPolicy.sendsTools(true));
        assertTrue(ProviderRequestPolicy.sendsTools(false));
    }

    @Test
    public void theNextFreeRequestWaitsOutTheWindow() {
        long last = 1_000_000L;
        assertEquals(0L, ProviderRequestPolicy.waitBeforeMs(true, last, 0)); // no previous request
        assertEquals(44_000L, ProviderRequestPolicy.waitBeforeMs(true, last + 1_000L, last));
        assertEquals(20_000L, ProviderRequestPolicy.waitBeforeMs(true, last + 25_000L, last));
        assertEquals(0L, ProviderRequestPolicy.waitBeforeMs(true, last + 45_000L, last));
        assertEquals(0L, ProviderRequestPolicy.waitBeforeMs(false, last + 1_000L, last));
    }

    @Test
    public void aRateLimitAsksForItsOwnWait() {
        assertEquals(42_000L, ProviderRequestPolicy.retryDelayMs(402, null,
                "{\"status\":402,\"success\":false,\"error\":{\"code\":\"FREE_LIMIT\","
                        + "\"message\":\"Free limit reached: 1 reply every 45 seconds per network. "
                        + "Retry after 42s, or get unlimited replies\"}}"));
        assertEquals(30_000L, ProviderRequestPolicy.retryDelayMs(429, "30", null));
        assertEquals(ProviderRequestPolicy.DEFAULT_RETRY_MS,
                ProviderRequestPolicy.retryDelayMs(402, null, "no hint here"));
        assertEquals(-1L, ProviderRequestPolicy.retryDelayMs(400, "5", "invalid model"));
        assertEquals(-1L, ProviderRequestPolicy.retryDelayMs(500, null, null));
    }

    @Test
    public void aHugeHeaderIsCappedAndANonNumberFallsBack() {
        assertEquals(ProviderRequestPolicy.MAX_WAIT_MS, ProviderRequestPolicy.retryDelayMs(429, "600", null));
        assertEquals(ProviderRequestPolicy.DEFAULT_RETRY_MS, ProviderRequestPolicy.retryDelayMs(429, "later", null));
    }

    @Test
    public void oneRetryOnly() {
        assertTrue(ProviderRequestPolicy.retriesOnce(0));
        assertFalse(ProviderRequestPolicy.retriesOnce(1));
        assertFalse(ProviderRequestPolicy.retriesOnce(2));
    }
}
