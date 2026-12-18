package io.github.abdurazaaqmohammed.mcp;

import android.content.Context;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.reandroid.arsc.chunk.TableBlock;
import com.reandroid.arsc.model.ResourceEntry;
import com.reandroid.arsc.value.Entry;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Patching one string resource, on a copy, with the change read back from the file afterwards.
 *
 * <p>Three rules, because this is the one operation that can produce an APK that will not install.
 * It works on a copy in the app cache and never on the file it was given. It re-reads the patched
 * table and the rewritten zip before it reports anything, and it lists exactly which entries changed
 * and proves every other entry kept its CRC. And when the result could not be signed by the app's
 * existing path, it refuses instead of writing a file that looks fine and is not.</p>
 */
public class McpArscTools {

    private final McpToolContext ctx;

    public McpArscTools(McpToolContext ctx) {
        this.ctx = ctx;
    }

    /**
     * One resource by type and name, whatever its package is called.
     *
     * <p>Looking it up by package name needs the name up front, and the table does not always
     * answer a lookup for an empty one. Walking the table's own entries is slower and cannot be
     * wrong about which package holds the resource.</p>
     */
    static ResourceEntry find(TableBlock table, String type, String name) {
        if (table == null || type == null || name == null) return null;
        for (java.util.Iterator<ResourceEntry> it = table.getResources(); it.hasNext(); ) {
            ResourceEntry entry = it.next();
            if (type.equals(entry.getType()) && name.equals(entry.getName())) return entry;
        }
        return null;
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
            JsonArray names = new JsonArray();
            int count = 0;
            for (java.util.Iterator<ResourceEntry> it = table.getResources(); it.hasNext() && count < 200; count++) {
                ResourceEntry entry = it.next();
                JsonObject row = new JsonObject();
                row.addProperty("id", entry.getResourceId());
                row.addProperty("type", entry.getType());
                row.addProperty("name", entry.getName());
                Entry value = entry.get();
                if (value != null && value.getValueAsString() != null) {
                    row.addProperty("value", value.getValueAsString());
                }
                names.add(row);
            }
            result.add("resources", names);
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

    /**
     * Sets one string resource on a copy, then proves what it did: the new value read back from the
     * rewritten APK, the list of entries that changed, and the CRC of every other entry compared to
     * the original.
     */
    public JsonObject setString(JsonObject args) throws McpJson.McpToolException {
        String path = McpJson.reqStr(args, "apk");
        String name = McpJson.reqStr(args, "name");
        String value = McpJson.reqStr(args, "value");
        String type = McpJson.str(args, "type", "string");
        File apk = new File(path);
        if (!apk.isFile()) {
            throw new McpJson.McpToolException("No APK at " + path);
        }
        // Refuse before doing any work when the result could not be signed by the app's own path:
        // a patched APK that cannot be signed is a file that looks finished and will not install.
        File keystore;
        try {
            keystore = io.github.abdurazaaqmohammed.util.io.FileUtils.getDebugKeystore(ctx.context);
        } catch (Throwable error) {
            keystore = null;
        }
        if (keystore == null || !keystore.isFile()) {
            throw new McpJson.McpToolException("Refused: the app's signing keystore is not available, so a"
                    + " patched APK could not be signed here. Nothing was written.");
        }
        File copy;
        try {
            copy = McpHostTools.copyToCache(ctx.context, apk);
        } catch (Throwable error) {
            throw new McpJson.McpToolException("Could not copy the APK into the cache: " + error.getMessage());
        }
        HostProgress.report("patch", "patching " + type + "/" + name, 25);
        File patched = new File(copy.getParentFile(), copy.getName().replace(".apk", "-patched.apk"));
        try {
            byte[] newTable = patchTable(copy, type, name, value);
            Map<String, Long> before = crcs(apk);
            rewriteZip(copy, patched, newTable);
            Map<String, Long> after = crcs(patched);
            List<String> changed = new ArrayList<>();
            List<String> kept = new ArrayList<>();
            for (Map.Entry<String, Long> entry : after.entrySet()) {
                Long old = before.get(entry.getKey());
                if (old == null) {
                    changed.add(entry.getKey() + " (added)");
                } else if (!old.equals(entry.getValue())) {
                    changed.add(entry.getKey());
                } else {
                    kept.add(entry.getKey());
                }
            }
            for (String entry : before.keySet()) {
                if (!after.containsKey(entry)) changed.add(entry + " (removed)");
            }
            HostProgress.report("verify", "reading the patched value back", 80);

            String readBack = readValue(patched, type, name);
            if (!value.equals(readBack)) {
                throw new McpJson.McpToolException("The patch did not read back as written: expected \""
                        + value + "\", found \"" + readBack + "\". No file was reported.");
            }
            JsonObject result = new JsonObject();
            result.addProperty("patched_apk", patched.getAbsolutePath());
            result.addProperty("bytes", patched.length());
            result.addProperty("sha256", McpHostTools.sha256(patched));
            result.addProperty("resource", type + "/" + name);
            result.addProperty("value_read_back", readBack);
            JsonArray changedArray = new JsonArray();
            for (String entry : changed) changedArray.add(entry);
            result.add("changed_entries", changedArray);
            result.addProperty("unchanged_entries", kept.size());
            result.addProperty("unsigned", true);
            result.addProperty("signing_keystore", keystore.getAbsolutePath());
            result.addProperty("note", "the copy is unsigned now: patching a zip entry invalidates the"
                    + " signature. Signing it with the app's path uses the debug key, so the signer will"
                    + " differ from the original APK's. The original APK was not touched.");
            HostProgress.report("done", "finished", 100);
            return result;
        } catch (McpJson.McpToolException rethrow) {
            throw rethrow;
        } catch (Throwable error) {
            throw new McpJson.McpToolException("Could not patch resources.arsc: "
                    + (error.getMessage() == null ? error.toString() : error.getMessage()));
        }
    }

    /** The patched resources.arsc bytes, from a table loaded from the copy. */
    private byte[] patchTable(File apk, String type, String name, String value) throws Exception {
        TableBlock table;
        try (ZipFile zip = new ZipFile(apk)) {
            ZipEntry entry = zip.getEntry("resources.arsc");
            if (entry == null) {
                throw new McpJson.McpToolException("This APK has no resources.arsc, so there is no"
                        + " resource table to patch.");
            }
            try (InputStream in = zip.getInputStream(entry)) {
                table = TableBlock.load(in);
            }
        }
        ResourceEntry resource = find(table, type, name);
        if (resource == null) {
            throw new McpJson.McpToolException("No resource called " + type + "/" + name + " in this APK");
        }
        Entry target = resource.get();
        if (target == null) {
            throw new McpJson.McpToolException("Resource " + type + "/" + name + " has no default value to replace");
        }
        target.setValueAsString(value);
        table.refresh();
        File out = new File(apk.getParentFile(), "resources.arsc.patched");
        table.writeBytes(out);
        try (InputStream in = new FileInputStream(out)) {
            java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
            byte[] chunk = new byte[16384];
            int read;
            while ((read = in.read(chunk)) != -1) {
                HostCancel.check();
                buffer.write(chunk, 0, read);
            }
            return buffer.toByteArray();
        }
    }

    /** Copies the zip, replacing resources.arsc with the patched bytes and keeping every other entry. */
    private static void rewriteZip(File source, File target, byte[] newTable) throws Exception {
        try (ZipFile zip = new ZipFile(source);
             ZipOutputStream out = new ZipOutputStream(new FileOutputStream(target))) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                HostCancel.check();
                ZipEntry entry = entries.nextElement();
                if ("resources.arsc".equals(entry.getName())) {
                    out.putNextEntry(new ZipEntry("resources.arsc"));
                    out.write(newTable);
                    out.closeEntry();
                    continue;
                }
                if (entry.getName().startsWith("META-INF/")
                        && (entry.getName().endsWith(".SF") || entry.getName().endsWith(".RSA")
                        || entry.getName().endsWith(".DSA") || entry.getName().endsWith(".EC")
                        || entry.getName().equals("META-INF/MANIFEST.MF"))) {
                    // The old signature cannot cover the new table; keeping it would be a lie.
                    continue;
                }
                out.putNextEntry(new ZipEntry(entry.getName()));
                try (InputStream in = zip.getInputStream(entry)) {
                    byte[] buffer = new byte[16384];
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        out.write(buffer, 0, read);
                    }
                }
                out.closeEntry();
            }
        }
    }

    /** CRC of every entry, for the before-and-after comparison. */
    private static Map<String, Long> crcs(File apk) throws Exception {
        Map<String, Long> out = new LinkedHashMap<>();
        try (ZipFile zip = new ZipFile(apk)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                out.put(entry.getName(), entry.getCrc());
            }
        }
        return out;
    }

    /** Reads one resource's value back out of a finished APK. */
    private static String readValue(File apk, String type, String name) throws Exception {
        TableBlock table = open(apk);
        if (table == null) return "";
        ResourceEntry resource = find(table, type, name);
        if (resource == null) return "";
        Entry entry = resource.get();
        if (entry == null) return "";
        String value = entry.getValueAsString();
        return value == null ? "" : value;
    }
}
