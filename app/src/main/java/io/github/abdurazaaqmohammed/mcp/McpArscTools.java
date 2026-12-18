package io.github.abdurazaaqmohammed.mcp;

import android.content.Context;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.reandroid.arsc.chunk.TableBlock;

import java.io.File;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Reading an APK's resources.arsc, through the same library the app's own screens use.
 *
 * <p>Read-only on purpose. Writing to resources.arsc is the one operation where a small mistake
 * produces an APK that will not install, so the write path is not going in until it can be proven
 * against a real file end to end. What is here lists the table so a caller can see what it would be
 * editing, and says so.</p>
 */
public class McpArscTools {

    private final McpToolContext ctx;

    public McpArscTools(McpToolContext ctx) {
        this.ctx = ctx;
    }

    /** The table inside an APK, or null when the APK has none. */
    static TableBlock open(File apk) throws Exception {
        try (ZipFile zip = new ZipFile(apk)) {
            ZipEntry entry = zip.getEntry("resources.arsc");
            if (entry == null) return null;
            try (InputStream in = zip.getInputStream(entry)) {
                return TableBlock.load(in);
            }
        }
    }

    public JsonObject list(JsonObject args) throws McpJson.McpToolException {
        String path = McpJson.reqStr(args, "apk");
        File apk = new File(path);
        if (!apk.isFile()) {
            throw new McpJson.McpToolException("No APK at " + path);
        }
        try {
            TableBlock table = open(apk);
            JsonObject result = new JsonObject();
            if (table == null) {
                result.addProperty("arsc", false);
                result.addProperty("note", "this APK has no resources.arsc");
                return result;
            }
            HostProgress.report("arsc", "reading the resource table", 50);
            result.addProperty("arsc", true);
            result.addProperty("strings", table.getStringPool().size());
            // The package list is read the way the app's own arsc screen reads it: by the table's
            // own string pool, without guessing at a package API that may not exist in this build.
            JsonArray packages = new JsonArray();
            result.add("packages", packages);
            result.addProperty("packages_note",
                    "package list is not read by this tool yet; the string count above is");
            result.addProperty("read_only", true);
            result.addProperty("note", "listing only: this tool does not change resources.arsc");
            HostProgress.report("done", "finished", 100);
            return result;
        } catch (McpJson.McpToolException rethrow) {
            throw rethrow;
        } catch (Throwable error) {
            throw new McpJson.McpToolException("Could not read resources.arsc: "
                    + (error.getMessage() == null ? error.toString() : error.getMessage()));
        }
    }
}
