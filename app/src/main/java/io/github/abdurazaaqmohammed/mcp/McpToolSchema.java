package io.github.abdurazaaqmohammed.mcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Turns the registry's own tool descriptions into the exact shape a strict
 * chat-completions provider accepts.
 *
 * <p>{@link McpToolRegistry#listTools()} returns the MCP shape, {@code {name,
 * description, inputSchema}}. OpenAI tolerates that, but strict providers behind
 * OpenRouter do not: Nvidia answered HTTP 400 "missing field type" because every
 * entry has to be {@code {"type":"function","function":{name,description,parameters}}}
 * and every property inside parameters has to declare a type.</p>
 *
 * <p>This is a sanitiser over the whole list, so a single badly written tool cannot
 * regress the request, and a test asserts the strict shape for every tool.</p>
 */
public final class McpToolSchema {

    private McpToolSchema() {
    }

    /** MCP tool list in, OpenAI tools array out. Never null, never empty entries. */
    public static JsonArray toOpenAi(JsonArray mcpTools) {
        JsonArray out = new JsonArray();
        if (mcpTools == null) return out;
        for (JsonElement element : mcpTools) {
            if (element == null || !element.isJsonObject()) continue;
            JsonObject tool = element.getAsJsonObject();
            JsonObject function = new JsonObject();
            String name = string(tool, "name");
            if (name.isEmpty()) continue;
            function.addProperty("name", name);
            String description = string(tool, "description");
            if (description.isEmpty()) description = name;
            function.addProperty("description", description);

            JsonElement parameters = tool.has("parameters") ? tool.get("parameters")
                    : tool.get("inputSchema");
            function.add("parameters", normalizeParameters(parameters));

            JsonObject entry = new JsonObject();
            entry.addProperty("type", "function");
            entry.add("function", function);
            out.add(entry);
        }
        return out;
    }

    /**
     * One line is all a model needs to choose a tool, and every byte of the tools array is
     * paid for on every request from a phone. The registry keeps the full text; only the
     * copy that goes over the wire is cut, at the first sentence when that is short enough.
     */
    public static String brief(String description) {
        if (description == null) return "";
        String text = description.trim().replaceAll("\\s+", " ");
        if (text.isEmpty()) return text;
        int cut = -1;
        int period = text.indexOf(". ");
        if (period >= 12 && period <= 110) {
            cut = period;
        } else if (text.length() > 96) {
            int space = text.lastIndexOf(' ', 96);
            cut = space > 40 ? space : 96;
        }
        if (cut < 0 || cut + 2 >= text.length()) {
            return text.endsWith(".") ? text.substring(0, text.length() - 1) : text;
        }
        String out = text.substring(0, cut).trim();
        if (out.endsWith(".")) out = out.substring(0, out.length() - 1);
        return out + "\u2026";
    }

    /** Guarantees an object schema with typed properties, and drops anything empty. */
    public static JsonObject normalizeParameters(JsonElement raw) {
        JsonObject schema = raw != null && raw.isJsonObject() ? raw.getAsJsonObject().deepCopy() : new JsonObject();
        schema.addProperty("type", "object");

        JsonObject properties = new JsonObject();
        if (schema.has("properties") && schema.get("properties").isJsonObject()) {
            for (String key : schema.getAsJsonObject("properties").keySet()) {
                JsonElement value = schema.getAsJsonObject("properties").get(key);
                if (value == null || !value.isJsonObject()) {
                    properties.add(key, typed(null));
                    continue;
                }
                JsonObject property = value.getAsJsonObject().deepCopy();
                if (!property.has("type") || property.get("type").isJsonNull()) {
                    property.addProperty("type", inferType(property));
                }
                if ("object".equals(property.get("type").getAsString()) && property.has("properties")) {
                    property.add("properties", normalizeProperties(property.getAsJsonObject("properties")));
                }
                if ("array".equals(property.get("type").getAsString()) && property.has("items")
                        && property.get("items").isJsonObject()) {
                    JsonObject items = property.getAsJsonObject("items");
                    if (!items.has("type")) items.addProperty("type", inferType(items));
                }
                properties.add(key, property);
            }
        }
        schema.add("properties", properties);

        // A required entry that names no property is itself a reason for a strict
        // provider to reject the whole request, so keep only names that exist.
        if (schema.has("required") && schema.get("required").isJsonArray()) {
            JsonArray required = new JsonArray();
            for (JsonElement element : schema.getAsJsonArray("required")) {
                if (element == null || !element.isJsonPrimitive()) continue;
                String name = element.getAsString();
                if (properties.has(name)) required.add(name);
            }
            schema.remove("required");
            if (required.size() > 0) schema.add("required", required);
        }
        return schema;
    }

    private static JsonObject normalizeProperties(JsonElement raw) {
        JsonObject out = new JsonObject();
        if (raw == null || !raw.isJsonObject()) return out;
        for (String key : raw.getAsJsonObject().keySet()) {
            JsonElement value = raw.getAsJsonObject().get(key);
            JsonObject property = value != null && value.isJsonObject()
                    ? value.getAsJsonObject().deepCopy() : typed(null);
            if (!property.has("type") || property.get("type").isJsonNull()) {
                property.addProperty("type", inferType(property));
            }
            out.add(key, property);
        }
        return out;
    }

    /** Best guess from the keywords the property already carries; string otherwise. */
    private static String inferType(JsonObject property) {
        if (property.has("properties")) return "object";
        if (property.has("items")) return "array";
        if (property.has("enum")) {
            JsonElement values = property.get("enum");
            if (values.isJsonArray() && values.getAsJsonArray().size() > 0) {
                JsonElement first = values.getAsJsonArray().get(0);
                if (first.isJsonPrimitive()) {
                    if (first.getAsJsonPrimitive().isBoolean()) return "boolean";
                    if (first.getAsJsonPrimitive().isNumber()) return "number";
                }
            }
            return "string";
        }
        if (property.has("minimum") || property.has("maximum")) return "number";
        return "string";
    }

    private static JsonObject typed(String type) {
        JsonObject property = new JsonObject();
        property.addProperty("type", type == null ? "string" : type);
        return property;
    }

    private static String string(JsonObject object, String key) {
        try {
            JsonElement value = object.get(key);
            return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
        } catch (Throwable ignored) {
            return "";
        }
    }
}
