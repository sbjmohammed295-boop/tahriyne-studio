package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.Test;

/**
 * The allowance line, checked against the exact reply FLM sent on 2026-12-18.
 */
public class AllowanceTest {

    private static final String FLM = "{\"object\":\"chat.completion\",\"created\":1797555381,"
            + "\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\",\"content\":\"OK\"}}],"
            + "\"usage\":{\"prompt_tokens\":115,\"completion_tokens\":2,\"total_tokens\":117},"
            + "\"rate_limit\":{\"scope\":\"ip\","
            + "\"requests\":{\"minute\":{\"limit\":60,\"remaining\":59,\"reset_seconds\":98},"
            + "\"day\":{\"limit\":20000,\"remaining\":19999,\"reset_seconds\":83018}},"
            + "\"tokens\":{\"day\":{\"limit\":10000000,\"remaining\":9999883,\"reset_seconds\":83018}},"
            + "\"max_input_tokens\":65536,\"max_output_tokens\":8192}}";

    @Test
    public void readsTheThreeWindowsFlmSends() {
        JsonObject root = JsonParser.parseString(FLM).getAsJsonObject();
        String line = Allowance.line(root);
        assertTrue(line, line.contains("59/60"));
        assertTrue(line, line.contains("19999/20000"));
        assertTrue(line, line.contains("9999883/10000000"));
        assertEquals(8192L, Allowance.maxOutputTokens(root));
    }

    @Test
    public void saysNothingWhenTheReplyCarriesNoAllowance() {
        JsonObject root = JsonParser.parseString("{\"choices\":[]}").getAsJsonObject();
        assertEquals("", Allowance.line(root));
        assertEquals("", Allowance.line(null));
        assertEquals(0L, Allowance.maxOutputTokens(root));
    }

    @Test
    public void toleratesAPartialAllowance() {
        JsonObject root = JsonParser.parseString(
                "{\"rate_limit\":{\"requests\":{\"day\":{\"remaining\":7}}}}").getAsJsonObject();
        String line = Allowance.line(root);
        assertTrue(line, line.contains("7"));
        assertTrue(line, !line.contains("/"));
    }
}
