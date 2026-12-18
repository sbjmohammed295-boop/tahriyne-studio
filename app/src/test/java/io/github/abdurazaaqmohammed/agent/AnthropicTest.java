package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.Test;

/**
 * The Anthropic translation, checked on both directions with the shapes Anthropic documents.
 */
public class AnthropicTest {

    private static JsonArray messages() {
        return JsonParser.parseString("["
                + "{\"role\":\"system\",\"content\":\"you are the studio assistant\"},"
                + "{\"role\":\"user\",\"content\":\"read the manifest\"},"
                + "{\"role\":\"assistant\",\"content\":\"\",\"tool_calls\":[{\"id\":\"toolu_1\",\"type\":\"function\","
                + "\"function\":{\"name\":\"mp_project_read\",\"arguments\":\"{\\\"path\\\":\\\"AndroidManifest.xml\\\"}\"}}]},"
                + "{\"role\":\"tool\",\"tool_call_id\":\"toolu_1\",\"content\":\"<manifest/>\"}"
                + "]").getAsJsonArray();
    }

    private static JsonArray tools() {
        return JsonParser.parseString("[{\"type\":\"function\",\"function\":{\"name\":\"mp_project_read\","
                + "\"description\":\"read a file\",\"parameters\":{\"type\":\"object\","
                + "\"properties\":{\"path\":{\"type\":\"string\"}},\"required\":[\"path\"]}}}]").getAsJsonArray();
    }

    @Test
    public void baseUrlIsRecognisedAndTheEndpointIsMessages() {
        assertTrue(AnthropicAdapter.isAnthropic("https://api.anthropic.com"));
        assertTrue(AnthropicAdapter.isAnthropic("https://api.anthropic.com/v1"));
        assertFalse(AnthropicAdapter.isAnthropic("https://api.openai.com/v1"));
        assertEquals("https://api.anthropic.com/v1/messages", AnthropicAdapter.endpoint("https://api.anthropic.com"));
        assertEquals("https://api.anthropic.com/v1/messages", AnthropicAdapter.endpoint("https://api.anthropic.com/v1/"));
        assertEquals("https://api.anthropic.com/v1/messages", AnthropicAdapter.endpoint("https://api.anthropic.com/v1/messages"));
    }

    @Test
    public void theSystemPromptIsItsOwnFieldAndNeverAMessage() {
        JsonObject body = AnthropicAdapter.body(messages(), tools(), "claude-sonnet-4-5", 0);
        assertEquals("you are the studio assistant", body.get("system").getAsString());
        assertEquals(8192, body.get("max_tokens").getAsInt());
        JsonArray sent = body.getAsJsonArray("messages");
        assertEquals(3, sent.size());
        for (int i = 0; i < sent.size(); i++) {
            assertFalse("system", "system".equals(sent.get(i).getAsJsonObject().get("role").getAsString()));
        }
    }

    @Test
    public void toolCallsBecomeToolUseBlocksAndResultsBecomeToolResultBlocks() {
        JsonObject body = AnthropicAdapter.body(messages(), tools(), "claude-sonnet-4-5", 4096);
        JsonArray sent = body.getAsJsonArray("messages");
        JsonObject assistant = sent.get(1).getAsJsonObject();
        assertEquals("assistant", assistant.get("role").getAsString());
        JsonObject use = assistant.getAsJsonArray("content").get(0).getAsJsonObject();
        assertEquals("tool_use", use.get("type").getAsString());
        assertEquals("mp_project_read", use.get("name").getAsString());
        assertEquals("AndroidManifest.xml", use.getAsJsonObject("input").get("path").getAsString());

        JsonObject result = sent.get(2).getAsJsonObject();
        assertEquals("user", result.get("role").getAsString());
        JsonObject block = result.getAsJsonArray("content").get(0).getAsJsonObject();
        assertEquals("tool_result", block.get("type").getAsString());
        assertEquals("toolu_1", block.get("tool_use_id").getAsString());
        assertEquals("<manifest/>", block.get("content").getAsString());
    }

    @Test
    public void toolDefinitionsCarryAnInputSchema() {
        JsonArray defs = AnthropicAdapter.toolDefinitions(tools());
        assertEquals(1, defs.size());
        JsonObject tool = defs.get(0).getAsJsonObject();
        assertEquals("mp_project_read", tool.get("name").getAsString());
        assertEquals("read a file", tool.get("description").getAsString());
        assertTrue(tool.has("input_schema"));
        assertFalse(tool.has("parameters"));
        assertEquals("object", tool.getAsJsonObject("input_schema").get("type").getAsString());
    }

    @Test
    public void aReplyBecomesTextPlusToolCalls() {
        JsonObject reply = JsonParser.parseString("{\"id\":\"msg_1\",\"type\":\"message\","
                + "\"content\":[{\"type\":\"text\",\"text\":\"checking\"},"
                + "{\"type\":\"tool_use\",\"id\":\"toolu_9\",\"name\":\"mp_project_read\","
                + "\"input\":{\"path\":\"a.xml\"}}],\"stop_reason\":\"tool_use\"}").getAsJsonObject();
        JsonObject message = AnthropicAdapter.message(reply);
        assertEquals("assistant", message.get("role").getAsString());
        assertEquals("checking", message.get("content").getAsString());
        JsonObject call = message.getAsJsonArray("tool_calls").get(0).getAsJsonObject();
        assertEquals("toolu_9", call.get("id").getAsString());
        assertEquals("mp_project_read", call.getAsJsonObject("function").get("name").getAsString());
        JsonObject args = JsonParser.parseString(call.getAsJsonObject("function").get("arguments").getAsString())
                .getAsJsonObject();
        assertEquals("a.xml", args.get("path").getAsString());
        assertEquals("tool_use", AnthropicAdapter.stopReason(reply));
    }

    @Test
    public void aTextOnlyReplyHasNoToolCalls() {
        JsonObject reply = JsonParser.parseString("{\"content\":[{\"type\":\"text\",\"text\":\"done\"}],"
                + "\"stop_reason\":\"end_turn\"}").getAsJsonObject();
        JsonObject message = AnthropicAdapter.message(reply);
        assertEquals("done", message.get("content").getAsString());
        assertFalse(message.has("tool_calls"));
    }
}
