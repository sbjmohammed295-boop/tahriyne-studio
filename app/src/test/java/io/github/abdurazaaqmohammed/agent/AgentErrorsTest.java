package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * A rejected key used to be shown as "this model refused the tool list", because every
 * failure went through the tools fallback. Each failure has to say the true thing now.
 */
public class AgentErrorsTest {

    private static AgentClient.HttpError http(String endpoint, int status, String body,
                                             String retryAfter, String limit,
                                             String remaining, String reset) {
        return new AgentClient.HttpError(endpoint, status, body, retryAfter, limit, remaining, reset);
    }

    @Test
    public void aRejectedKeyIsAnAuthFailureAndNeverMentionsTools() {
        String endpoint = "https://opencode.ai/zen/v1";
        AgentErrors.Detail detail = AgentErrors.read(endpoint, http(endpoint, 401,
                "{\"type\":\"authentication_error\",\"message\":\"Invalid credential\"}",
                null, null, null, null));
        assertEquals(AgentErrors.Kind.AUTH, detail.kind());
        assertEquals("OpenCode Zen", detail.provider());
        assertEquals("Invalid credential", detail.providerMessage());
        assertFalse("a 401 is not a tools complaint", AgentErrors.looksLikeToolsComplaint(detail.full()));
        assertEquals("opencode.ai", AgentErrors.keyPlace(endpoint));
    }

    @Test
    public void aForbiddenKeyIsAlsoAuth() {
        String endpoint = "https://api.openai.com/v1";
        assertEquals(AgentErrors.Kind.AUTH,
                AgentErrors.read(endpoint, http(endpoint, 403, "{\"error\":{\"message\":\"forbidden\"}}",
                        null, null, null, null)).kind());
        assertEquals("OpenAI", AgentErrors.providerName(endpoint));
    }

    @Test
    public void aSpentFreeTierCarriesTheLimitTheCountAndTheReset() {
        String endpoint = "https://openrouter.ai/api/v1";
        String body = "{\"error\":{\"message\":\"Rate limit exceeded: free-models-per-day\","
                + "\"code\":429,\"metadata\":{\"provider_name\":\"Nvidia\",\"headers\":{"
                + "\"X-RateLimit-Limit\":\"50\",\"X-RateLimit-Remaining\":\"0\","
                + "\"X-RateLimit-Reset\":\"1765800000000\"}}}}";
        AgentErrors.Detail detail = AgentErrors.read(endpoint, http(endpoint, 429, body, null, null, null, null));
        assertEquals(AgentErrors.Kind.RATE_LIMIT, detail.kind());
        assertEquals("OpenRouter", detail.provider());
        assertEquals("50", detail.limit());
        assertEquals("0", detail.remaining());
        assertTrue("the body names the limit", detail.providerMessage().contains("free-models-per-day"));
        assertNotNull("the reset time is shown", AgentErrors.resetText(detail.reset()));
        assertTrue(AgentErrors.resetText(detail.reset()).matches("\\d{2}:\\d{2}"));
    }

    @Test
    public void rateLimitHeadersAreUsedWhenTheProviderSendsThem() {
        String endpoint = "https://openrouter.ai/api/v1";
        AgentErrors.Detail detail = AgentErrors.read(endpoint,
                http(endpoint, 429, "{\"error\":{\"message\":\"slow down\"}}", "30", "1000", "0", "1765800000"));
        assertEquals("1765800000", detail.reset());
        assertTrue(AgentErrors.resetText(detail.reset()).matches("\\d{2}:\\d{2}"));
        assertEquals("1000", detail.limit());
        // With only a Retry-After, that is what the user is told to wait.
        AgentErrors.Detail retry = AgentErrors.read(endpoint,
                http(endpoint, 429, "{\"error\":{\"message\":\"slow down\"}}", "30", null, null, null));
        assertEquals("30s", AgentErrors.resetText(retry.reset()));
    }

    @Test
    public void onlyAToolsSchemaComplaintAsksForTheToolsFallback() {
        String endpoint = "https://openrouter.ai/api/v1";
        assertEquals(AgentErrors.Kind.TOOLS, AgentErrors.read(endpoint, http(endpoint, 400,
                "{\"error\":{\"message\":\"Failed to deserialize the JSON body into the target type: "
                        + "missing field type at line 1 column 43335\",\"type\":\"invalid_request_error\"}}",
                null, null, null, null)).kind());
        // A plain bad request is not about tools, even though the word appears nowhere.
        assertEquals(AgentErrors.Kind.OTHER, AgentErrors.read(endpoint, http(endpoint, 400,
                "{\"error\":{\"message\":\"model not found\"}}", null, null, null, null)).kind());
        // A 401 that happens to mention a tool must still be an auth failure.
        assertEquals(AgentErrors.Kind.AUTH, AgentErrors.read(endpoint, http(endpoint, 401,
                "{\"error\":{\"message\":\"invalid api key for tool calls\"}}", null, null, null, null)).kind());
    }

    @Test
    public void anythingElseKeepsTheProvidersOwnWords() {
        String endpoint = "https://api.deepseek.com/v1";
        AgentErrors.Detail detail = AgentErrors.read(endpoint, http(endpoint, 503,
                "{\"error\":{\"message\":\"Service temporarily unavailable\"}}", null, null, null, null));
        assertEquals(AgentErrors.Kind.OTHER, detail.kind());
        assertEquals("DeepSeek", detail.provider());
        assertEquals("Service temporarily unavailable", detail.providerMessage());
        assertEquals(503, detail.status());
    }

    @Test
    public void aFailureWithoutAStatusIsStillReadable() {
        AgentErrors.Detail detail = AgentErrors.read("https://example.invalid/v1",
                new java.net.UnknownHostException("example.invalid"));
        // A host that cannot be reached is a connection problem, not an unknown provider failure:
        // the user has to see "check the network", not a generic message.
        assertEquals(AgentErrors.Kind.NETWORK, detail.kind());
        assertEquals(0, detail.status());
        assertNotNull(detail.providerMessage());
    }

    @Test
    public void theProviderNameComesFromTheEndpointTheUserConfigured() {
        assertEquals("OpenRouter", AgentErrors.providerName("https://openrouter.ai/api/v1"));
        assertEquals("Google Gemini", AgentErrors.providerName("https://generativelanguage.googleapis.com/v1beta/openai"));
        assertEquals("NVIDIA", AgentErrors.providerName("https://integrate.api.nvidia.com/v1"));
        assertEquals("Groq", AgentErrors.providerName("https://api.groq.com/openai/v1"));
        assertEquals("some-host.example", AgentErrors.providerName("https://some-host.example/v1"));
        assertEquals("openrouter.ai/keys", AgentErrors.keyPlace("https://openrouter.ai/api/v1"));
        assertNull(AgentErrors.resetText(null));
    }

    /**
     * The failure that made every model look broken on his phone: the platform could not build a TLS
     * context at all. It must read as a connection problem, carry the exception class, and be
     * recognisable as TLS so the screen can say it is neither the provider nor the key.
     */
    @Test
    public void aTlsContextThatNeverBuiltIsAConnectionProblemWithItsOwnClass() {
        Throwable tls = new java.security.NoSuchAlgorithmException(
                "Error constructing implementation (algorithm: Default, provider: AndroidOpenSSL, "
                        + "class: com.android.org.conscrypt.DefaultSSLContextImpl$TLSv13)");
        AgentErrors.Detail detail = AgentErrors.read("https://opencode.ai/zen/v1", tls);
        assertEquals(AgentErrors.Kind.NETWORK, detail.kind());
        assertTrue(AgentErrors.isTlsProblem(tls));
        assertTrue(AgentErrors.describe(tls).contains("java.security.NoSuchAlgorithmException"));
        assertTrue(AgentErrors.describe(tls).contains("DefaultSSLContextImpl"));
        assertFalse("a plain rate limit is not a TLS problem",
                AgentErrors.isTlsProblem(new RuntimeException("HTTP 429 too many requests")));
    }

    /** A retry-after of an hour reads as 60 minutes, which is what the screen tells him to wait. */
    @Test
    public void anHourOfRetryAfterIsSixtyMinutes() {
        assertEquals(60, AgentErrors.resetMinutes("3600"));
        assertEquals(0, AgentErrors.resetMinutes(null));
        assertEquals(0, AgentErrors.resetMinutes("0"));
    }
}
