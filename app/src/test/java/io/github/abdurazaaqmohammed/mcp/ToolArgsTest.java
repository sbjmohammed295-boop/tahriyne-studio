package io.github.abdurazaaqmohammed.mcp;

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

import java.util.ArrayList;
import java.util.List;

/**
 * Every tool, called with bad arguments: none of them may throw.
 *
 * <p>Three shapes of bad input for each tool in the registry: nothing at all, every declared
 * argument filled with the wrong type, and every path-shaped argument pointed at something that
 * does not exist. What must come back is a tool error the model can read, not an exception and not
 * a half-written file. The paths used are outside every allowed root on purpose, so a tool that
 * ignores its policy still cannot touch anything.</p>
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class ToolArgsTest {

    private static final String MISSING = "/definitely-not-here-3f9a/missing";

    private McpToolRegistry registry() {
        Context context = ApplicationProvider.getApplicationContext();
        return new McpToolRegistry(new McpToolContext(context,
                new McpPathPolicy(McpPrefs.getHome(context), McpPrefs.getRulesJson(context))));
    }

    private static List<String> names(McpToolRegistry registry) {
        List<String> out = new ArrayList<>();
        for (JsonElement element : registry.listTools()) {
            out.add(element.getAsJsonObject().get("name").getAsString());
        }
        return out;
    }

    private static JsonObject schema(McpToolRegistry registry, String name) {
        for (JsonElement element : registry.listTools()) {
            JsonObject tool = element.getAsJsonObject();
            if (name.equals(tool.get("name").getAsString())) {
                JsonElement schema = tool.get("inputSchema");
                return schema != null && schema.isJsonObject() ? schema.getAsJsonObject() : new JsonObject();
            }
        }
        return new JsonObject();
    }

    /** Every declared property, given a value of the wrong type. */
    private static JsonObject wrongTypes(JsonObject schema) {
        JsonObject args = new JsonObject();
        JsonElement properties = schema.get("properties");
        if (properties == null || !properties.isJsonObject()) return args;
        for (String key : properties.getAsJsonObject().keySet()) {
            JsonElement definition = properties.getAsJsonObject().get(key);
            String type = definition.isJsonObject() && definition.getAsJsonObject().has("type")
                    ? definition.getAsJsonObject().get("type").getAsString() : "string";
            switch (type) {
                case "string" -> args.addProperty(key, 12345);
                case "integer", "number" -> args.addProperty(key, "not a number");
                case "boolean" -> args.addProperty(key, "yes please");
                case "array" -> args.addProperty(key, "not an array");
                case "object" -> args.addProperty(key, "not an object");
                default -> args.add(key, new JsonObject());
            }
        }
        return args;
    }

    /** Every path-shaped property, pointed at something that is not there. */
    private static JsonObject missingPaths(JsonObject schema) {
        JsonObject args = new JsonObject();
        JsonElement properties = schema.get("properties");
        if (properties == null || !properties.isJsonObject()) return args;
        for (String key : properties.getAsJsonObject().keySet()) {
            String lower = key.toLowerCase(java.util.Locale.ROOT);
            if (lower.contains("path") || lower.contains("file") || lower.contains("dir")
                    || lower.contains("apk") || lower.contains("zip") || lower.contains("source")) {
                args.addProperty(key, MISSING);
            }
        }
        return args;
    }

    @Test
    public void noToolThrowsOnNoArguments() {
        McpToolRegistry registry = registry();
        List<String> broke = new ArrayList<>();
        for (String name : names(registry)) {
            try {
                JsonObject result = registry.call(name, new JsonObject());
                if (result == null) broke.add(name + ": returned null");
            } catch (Throwable error) {
                broke.add(name + ": " + error.getClass().getSimpleName() + " " + error.getMessage());
            }
        }
        assertTrue("these tools threw or returned nothing: " + broke, broke.isEmpty());
    }

    @Test
    public void noToolThrowsOnWrongTypes() {
        McpToolRegistry registry = registry();
        List<String> broke = new ArrayList<>();
        for (String name : names(registry)) {
            JsonObject args = wrongTypes(schema(registry, name));
            try {
                JsonObject result = registry.call(name, args);
                if (result == null) broke.add(name + ": returned null");
            } catch (Throwable error) {
                broke.add(name + ": " + error.getClass().getSimpleName() + " " + error.getMessage());
            }
        }
        assertTrue("these tools threw on wrong types: " + broke, broke.isEmpty());
    }

    @Test
    public void noToolThrowsOnAMissingPath() {
        McpToolRegistry registry = registry();
        List<String> broke = new ArrayList<>();
        for (String name : names(registry)) {
            JsonObject args = missingPaths(schema(registry, name));
            if (args.size() == 0) continue;
            try {
                JsonObject result = registry.call(name, args);
                if (result == null) broke.add(name + ": returned null");
            } catch (Throwable error) {
                broke.add(name + ": " + error.getClass().getSimpleName() + " " + error.getMessage());
            }
        }
        assertTrue("these tools threw on a missing path: " + broke, broke.isEmpty());
    }

    @Test
    public void aBadCallComesBackAsAReadableErrorNotEmptySuccess() {
        McpToolRegistry registry = registry();
        JsonObject result = registry.call("mp_file_read_text", new JsonObject());
        assertNotNull(result);
        String text = result.toString();
        assertTrue("the error says what was wrong: " + text,
                text.contains("path") || text.contains("missing") || text.contains("required")
                        || text.contains("argument") || text.contains("Argument"));
    }

    /**
     * A misspelled tool name must not come back as "ok": that tells the model a call succeeded when
     * nothing ran. It used to fall through to the empty-result path.
     */
    @Test
    public void anUnknownToolSaysSoInsteadOfReturningOk() {
        JsonObject result = registry().call("mp_tool_that_does_not_exist", new JsonObject());
        assertNotNull(result);
        String text = result.toString();
        assertTrue("the answer names the tool it did not find: " + text,
                text.contains("mp_tool_that_does_not_exist"));
        assertTrue("it is an error, not a success: " + text,
                result.has("isError") && result.get("isError").getAsBoolean());
    }

    @Test
    public void everyToolInTheRegistryIsReachable() {
        McpToolRegistry registry = registry();
        assertTrue("the registry still declares its tools", names(registry).size() > 50);
        for (String name : names(registry)) {
            assertTrue(name, name.startsWith("mp_"));
        }
    }
}
