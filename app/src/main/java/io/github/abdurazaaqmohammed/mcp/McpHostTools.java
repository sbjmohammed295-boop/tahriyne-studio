package io.github.abdurazaaqmohammed.mcp;

import android.content.Context;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;

/**
 * The host's build tools, over the pipeline the app already ships.
 *
 * <p>These are thin: they copy the project into the app's cache, call the same
 * {@code ProjectRebuild.build} the decompile screen calls, and read the result back from the file
 * (sha256, and the signer certificate from the APK Signing Block). There is one pipeline, not two,
 * so a bug fixed in the app is fixed here as well.</p>
 *
 * <p>Nothing touches the original project folder: the copy is made first and the build runs on the
 * copy. A build that fails returns the engine's own words, not a generic failure.</p>
 */
public class McpHostTools {

    private final McpToolContext ctx;

    public McpHostTools(McpToolContext ctx) {
        this.ctx = ctx;
    }

    /** Copies a project folder into cacheDir under a fresh name, and returns the copy. */
    static File copyToCache(Context context, File source) throws Exception {
        File root = new File(context.getCacheDir(), "host-build-" + System.currentTimeMillis());
        if (!root.mkdirs()) throw new java.io.IOException("cannot create " + root);
        File target = new File(root, source.getName());
        copyTree(source, target);
        return target;
    }

    private static void copyTree(File from, File to) throws Exception {
        HostCancel.check();
        if (from.isDirectory()) {
            if (!to.exists() && !to.mkdirs()) throw new java.io.IOException("cannot create " + to);
            File[] children = from.listFiles();
            if (children == null) return;
            for (File child : children) copyTree(child, new File(to, child.getName()));
            return;
        }
        try (InputStream in = new FileInputStream(from); OutputStream out = new FileOutputStream(to)) {
            byte[] buffer = new byte[16384];
            int read;
            while ((read = in.read(buffer)) != -1) {
                HostCancel.check();
                out.write(buffer, 0, read);
            }
        }
    }

    static String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[65536];
            int read;
            while ((read = in.read(buffer)) != -1) digest.update(buffer, 0, read);
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : digest.digest()) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    /** Rebuilds a project on a cache copy and reports the artifact by what the file says. */
    public JsonObject rebuild(JsonObject args) throws McpJson.McpToolException {
        String projectPath = McpJson.reqStr(args, "project");
        File project = new File(projectPath);
        if (!project.isDirectory()) {
            throw new McpJson.McpToolException("No project folder at " + projectPath);
        }
        HostProgress.report("copy", "copying the project into the app cache", 10);
        File copy;
        try {
            copy = copyToCache(ctx.context, project);
        } catch (Exception error) {
            throw new McpJson.McpToolException("Could not copy the project into the cache: " + error.getMessage());
        }
        File out = new File(copy.getParentFile(), copy.getName() + "-rebuilt.apk");
        JsonObject result = new JsonObject();
        try {
            HostProgress.report("build", "building and signing on the copy", 40);
            File built = io.github.abdurazaaqmohammed.agent.ProjectRebuild.build(ctx.context, copy, out);
            HostProgress.report("hash", "reading the artifact back", 85);
            result.addProperty("apk", built.getAbsolutePath());
            result.addProperty("bytes", built.length());
            result.addProperty("sha256", sha256(built));
            java.util.List<String> certs = io.github.abdurazaaqmohammed.agent.ApkScan.v2Fingerprints(built);
            JsonArray certificates = new JsonArray();
            for (String cert : certs) certificates.add(cert);
            result.add("certificates", certificates);
            result.addProperty("built_from", copy.getAbsolutePath());
            result.addProperty("note", "built on a copy in the app cache; the original folder was not touched");
            HostProgress.report("done", "finished", 100);
            return result;
        } catch (Throwable error) {
            String message = error.getMessage() == null ? error.toString() : error.getMessage();
            throw new McpJson.McpToolException("Rebuild failed: " + message);
        }
    }

    /** Java source for one class, through the jadx helper the app already uses. */
    public JsonObject decompileClass(JsonObject args) throws McpJson.McpToolException {
        String projectPath = McpJson.reqStr(args, "project");
        String className = McpJson.str(args, "class", "");
        File project = new File(projectPath);
        if (!project.isDirectory()) {
            throw new McpJson.McpToolException("No project folder at " + projectPath);
        }
        java.util.List<File> dexFiles = new java.util.ArrayList<>();
        collectDex(project, dexFiles);
        if (dexFiles.isEmpty()) {
            throw new McpJson.McpToolException("No .dex files under " + projectPath
                    + ". Decompile the APK first, then ask for a class.");
        }
        HostProgress.report("open", "opening the dex files with jadx", 15);
        try (jadx.api.JadxDecompiler decompiler =
                     io.github.abdurazaaqmohammed.feature.dex.JadxDecompileHelper.openDecompiler(dexFiles)) {
            StringBuilder found = new StringBuilder();
            int matched = 0;
            for (jadx.api.JavaClass clazz : decompiler.getClasses()) {
                HostCancel.check();
                String name = clazz.getFullName();
                HostProgress.report("class", name, 50);
                if (className.isEmpty() || name.equals(className) || name.endsWith("." + className)) {
                    found.append("// ").append(name).append('\n').append(clazz.getCode()).append("\n\n");
                    matched++;
                    if (!className.isEmpty()) break;
                    if (matched >= 5) break;
                }
            }
            if (matched == 0) {
                throw new McpJson.McpToolException("No class matching \"" + className + "\" in this project");
            }
            JsonObject result = new JsonObject();
            result.addProperty("classes", matched);
            result.addProperty("java", found.toString());
            return result;
        } catch (McpJson.McpToolException rethrow) {
            throw rethrow;
        } catch (Throwable error) {
            throw new McpJson.McpToolException("Decompile failed: "
                    + (error.getMessage() == null ? error.toString() : error.getMessage()));
        }
    }

    private static void collectDex(File dir, java.util.List<File> out) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (child.isDirectory()) {
                collectDex(child, out);
            } else if (child.getName().endsWith(".dex")) {
                out.add(child);
            }
        }
    }
}
