package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import org.junit.Test;

/**
 * The request shape the free-AI policy produces, read from the real client without a network:
 * a free provider is never sent tools, a keyed one still is.
 */
public class AgentRequestShapeTest {

    private static JsonArray conversation() {
        JsonArray messages = new JsonArray();
        JsonObject message = new JsonObject();
        message.addProperty("role", "user");
        message.addProperty("content", "hello");
        messages.add(message);
        return messages;
    }

    private static JsonArray tools() {
        JsonArray tools = new JsonArray();
        JsonObject tool = new JsonObject();
        tool.addProperty("type", "function");
        JsonObject function = new JsonObject();
        function.addProperty("name", "list_files");
        tool.add("function", function);
        tools.add(tool);
        return tools;
    }

    @Test
    public void aFreeProviderRequestCarriesNoTools() {
        AgentClient client = new AgentClient("https://text.pollinations.ai/openai", "", "openai-fast");
        boolean free = ProviderRequestPolicy.isFreeProvider(client.getBaseUrl());
        assertTrue("Pollinations is a free provider", free);
        JsonObject body = client.buildBody(conversation(),
                ProviderRequestPolicy.sendsTools(free) ? tools() : null);
        assertFalse("no tools", body.has("tools"));
        assertFalse("no tool_choice", body.has("tool_choice"));
        assertEquals("the conversation is still sent", 1, body.getAsJsonArray("messages").size());
    }

    @Test
    public void aKeyedProviderRequestStillCarriesTools() {
        AgentClient client = new AgentClient("https://api.openai.com/v1", "key", "gpt-4o-mini");
        boolean free = ProviderRequestPolicy.isFreeProvider(client.getBaseUrl());
        assertFalse("OpenAI is not a free provider", free);
        JsonObject body = client.buildBody(conversation(),
                ProviderRequestPolicy.sendsTools(free) ? tools() : null);
        assertTrue("tools kept", body.has("tools"));
        assertEquals("auto", body.get("tool_choice").getAsString());
    }
}
