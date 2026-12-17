package io.github.abdurazaaqmohammed.mcp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * Every tool Studio offers must serialize to the strict shape a provider like Nvidia
 * behind OpenRouter demands, or the whole request is rejected with HTTP 400 and the
 * user loses his message. This walks all of them, including the nested properties.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class McpToolSchemaTest {

    private McpToolRegistry registry() {
        Context context = ApplicationProvider.getApplicationContext();
        return new McpToolRegistry(new McpToolContext(context,
                new McpPathPolicy(McpPrefs.getHome(context), McpPrefs.getRulesJson(context))));
    }

    /**
     * The decode tool used to be scoped to the assistant and project screens, so on any other
     * screen the model answered that no decompiler exists. Every context carries it now, and so
     * does the rebuild that follows it.
     */
    @Test
    public void everyContextCarriesTheDecodeTool() {
        JsonArray tools = registry().openAiTools(java.util.List.of(McpToolRegistry.GROUP_FILE));
        java.util.Set<String> names = new java.util.HashSet<>();
        for (JsonElement element : tools) {
            names.add(element.getAsJsonObject().getAsJsonObject("function").get("name").getAsString());
        }
        assertTrue("mp_dex_decompile in a plain file context", names.contains("mp_dex_decompile"));
        assertTrue("mp_apk_decompile_project in a plain file context", names.contains("mp_apk_decompile_project"));
        assertTrue("mp_project_rebuild in a plain file context", names.contains("mp_project_rebuild"));
    }

    @Test
    public void everyToolSerializesToTheStrictShape() {
        JsonArray tools = registry().openAiTools();
        assertTrue("the registry still has tools", tools.size() > 50);

        for (JsonElement element : tools) {
            JsonObject tool = element.getAsJsonObject();
            assertEquals("every entry declares type=function",
                    "function", tool.get("type").getAsString());

            JsonObject function = tool.getAsJsonObject("function");
            assertNotNull("every entry has a function object", function);
            assertTrue("name is not empty", function.get("name").getAsString().length() > 0);
            assertTrue("description is not empty", function.get("description").getAsString().length() > 0);

            JsonObject parameters = function.getAsJsonObject("parameters");
            assertNotNull(function.get("name").getAsString() + " has parameters", parameters);
            assertEquals(function.get("name").getAsString() + " parameters are an object",
                    "object", parameters.get("type").getAsString());
            assertTrue(parameters.has("properties"));
            assertTrue(parameters.get("properties").isJsonObject());

            JsonObject properties = parameters.getAsJsonObject("properties");
            if (parameters.has("required")) {
                for (JsonElement required : parameters.getAsJsonArray("required")) {
                    assertTrue(function.get("name").getAsString()
                                    + " requires a property that exists: " + required,
                            properties.has(required.getAsString()));
                }
            }
            for (String key : properties.keySet()) {
                assertTyped(function.get("name").getAsString() + "." + key,
                        properties.get(key).getAsJsonObject());
            }
        }
    }

    private void assertTyped(String where, JsonObject property) {
        assertTrue(where + " declares a type",
                property.has("type") && !property.get("type").isJsonNull()
                        && property.get("type").getAsString().length() > 0);
        String type = property.get("type").getAsString();
        if ("object".equals(type) && property.has("properties")) {
            JsonObject nested = property.getAsJsonObject("properties");
            for (String key : nested.keySet()) {
                assertTyped(where + "." + key, nested.get(key).getAsJsonObject());
            }
        }
        if ("array".equals(type) && property.has("items") && property.get("items").isJsonObject()) {
            JsonObject items = property.getAsJsonObject("items");
            assertTrue(where + "[] declares a type", items.has("type"));
        }
    }

    @Test
    public void theRawMcpShapeIsConvertedRatherThanPassedThrough() {
        McpToolRegistry registry = registry();
        JsonArray raw = registry.listTools();
        assertTrue("raw MCP shape has no type wrapper",
                !raw.get(0).getAsJsonObject().has("type"));
        JsonArray converted = McpToolSchema.toOpenAi(raw);
        assertEquals(raw.size(), converted.size());
        assertEquals("function", converted.get(0).getAsJsonObject().get("type").getAsString());
    }
}
