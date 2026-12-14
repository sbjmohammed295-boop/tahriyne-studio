package io.github.abdurazaaqmohammed.mcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import io.github.abdurazaaqmohammed.agent.AssistantProject;
import io.github.abdurazaaqmohammed.feature.dex.JadxDecompileHelper;

/**
 * Decompile a dex / apk / zip to readable Java in the home folder and keep it attached as the
 * current project, so the assistant can keep asking about it without the user repeating the path.
 */
public class McpProjectTools {

    private final McpToolContext ctx;

    public McpProjectTools(McpToolContext ctx) {
        this.ctx = ctx;
    }

    /**
     * The light path: decode an APK to an editable project folder with the app's own
     * REAndroid/APKEditor decoder (smali + resources), the same engine the file browser's
     * "decompile" uses. Takes seconds, not minutes, and needs no JADX pass.
     */
    public JsonObject decompileLight(JsonObject args) throws McpJson.McpToolException {
        String path = McpJson.reqStr(args, "path");
        File in = ctx.policy.resolve(path);
        if (!in.isFile()) throw new McpJson.McpToolException("File not found: " + path);
        if (!ctx.policy.canRead(in.getPath())) throw new McpJson.McpToolException("Not allowed to read: " + in.getPath());

        String name = in.getName();
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;

        File outDir;
        String outArg = McpJson.str(args, "output", null);
        if (outArg != null && !outArg.isEmpty()) {
            outDir = ctx.policy.resolve(outArg);
        } else {
            // Same folder as the APK, like the file browser does, so the project shows up next to it.
            File sibling = new File(in.getParentFile(), base);
            outDir = sibling;
        }
        boolean force = McpJson.bool(args, "overwrite", true);
        if (outDir.exists() && !force) {
            throw new McpJson.McpToolException("Output folder already exists: " + outDir.getPath());
        }

        long started = System.currentTimeMillis();
        final StringBuilder errors = new StringBuilder();
        com.reandroid.apk.APKLogger logger = new com.reandroid.apk.APKLogger() {
            @Override
            public void logMessage(String msg) {
            }

            @Override
            public void logError(String msg, Throwable tr) {
                if (msg != null) errors.append(msg).append('\n');
                if (tr != null) errors.append(tr.toString()).append('\n');
            }

            @Override
            public void logVerbose(String msg) {
            }
        };

        try {
            int api = io.github.abdurazaaqmohammed.feature.apk.FrameworkVersions.DEFAULT_FRAMEWORK_API;
            io.github.abdurazaaqmohammed.feature.apk.FrameworkExtractor.ensureFrameworkExtracted(ctx.context, api);
            com.reandroid.apkeditor.decompile.DecompileOptions options =
                    new com.reandroid.apkeditor.decompile.DecompileOptions();
            options.inputFile = in;
            options.outputFile = outDir;
            options.frameworkVersion = api;
            options.type = com.reandroid.apkeditor.decompile.DecompileOptions.TYPE_XML;
            options.dexLib = com.reandroid.apkeditor.decompile.DecompileOptions.DEX_LIB_INTERNAL;
            options.dex = false;              // decode classes.dex to smali, which is the point
            options.noDexDebug = true;
            options.keepResPath = true;
            options.splitJson = true;
            options.validateResDir = true;
            options.force = true;
            options.loadDex = 3;
            com.reandroid.apkeditor.decompile.Decompiler decompiler = options.newCommandExecutor(logger);
            decompiler.setEnableLog(true);
            decompiler.runCommand();
        } catch (Throwable e) {
            throw new McpJson.McpToolException("Light decompile failed: " + e.getMessage()
                    + (errors.length() == 0 ? "" : " (" + errors.toString().trim() + ")"));
        }

        int files = 0;
        int smali = 0;
        int xml = 0;
        if (outDir.isDirectory()) {
            List<File> all = new ArrayList<>();
            collect(outDir, all, 200000);
            files = all.size();
            for (File f : all) {
                String n = f.getName().toLowerCase(Locale.US);
                if (n.endsWith(".smali")) smali++;
                else if (n.endsWith(".xml")) xml++;
            }
        }
        if (files == 0) throw new McpJson.McpToolException("Decode produced no files. Check the APK is not corrupt.");

        AssistantProject.set(ctx.context, outDir, in.getPath(), files);
        AssistantProject.setKind(ctx.context, "smali project");

        JsonObject out = new JsonObject();
        out.addProperty("source", in.getPath());
        out.addProperty("project_dir", outDir.getPath());
        out.addProperty("files", files);
        out.addProperty("smali_files", smali);
        out.addProperty("xml_files", xml);
        out.addProperty("seconds", (System.currentTimeMillis() - started) / 1000.0);
        out.addProperty("mode", "light");
        out.addProperty("note", "Opened as an editable project: smali and resources on disk. Browse it in the project screen, "
                + "read or edit any file with mp_file_read_text / mp_file_write_text, and rebuild with mp_apk_build. "
                + "Full Java decompile is a separate, slower opt-in (mp_dex_decompile).");
        return out;
    }

    /** Decompiles a dex/apk/zip to a Java folder and registers it as the current project. */
    public JsonObject decompile(JsonObject args) throws McpJson.McpToolException {
        String path = McpJson.reqStr(args, "path");
        File in = ctx.policy.resolve(path);
        if (!in.isFile()) throw new McpJson.McpToolException("File not found: " + path);
        if (!ctx.policy.canRead(in.getPath())) throw new McpJson.McpToolException("Not allowed to read: " + in.getPath());

        String base = in.getName();
        int dot = base.lastIndexOf('.');
        if (dot > 0) base = base.substring(0, dot);

        List<File> dexFiles = new ArrayList<>();
        File tempDir = null;
        try {
            String lower = in.getName().toLowerCase(Locale.US);
            if (lower.endsWith(".apk") || lower.endsWith(".zip") || lower.endsWith(".xapk")) {
                tempDir = new File(ctx.home(), ".tmp_dex_" + System.currentTimeMillis());
                if (!tempDir.mkdirs()) throw new McpJson.McpToolException("Cannot create a temp folder in the home directory");
                dexFiles.addAll(extractDex(in, tempDir));
                if (dexFiles.isEmpty()) throw new McpJson.McpToolException("No classes*.dex found inside " + in.getName());
            } else if (lower.endsWith(".dex")) {
                dexFiles.add(in);
            } else {
                throw new McpJson.McpToolException("Give a .dex, .apk or .zip file");
            }

            File outDir;
            String outArg = McpJson.str(args, "output", null);
            if (outArg != null && !outArg.isEmpty()) {
                outDir = ctx.policy.resolve(outArg);
            } else {
                outDir = new File(ctx.home(), "projects/" + base + "_java");
            }
            if (!outDir.exists() && !outDir.mkdirs()) {
                throw new McpJson.McpToolException("Cannot create the output folder: " + outDir.getPath());
            }

            final File target = outDir;
            final Set<String> written = new HashSet<>();
            JadxDecompileHelper.BatchResult result;
            try {
                result = JadxDecompileHelper.decompileAllTo(dexFiles, (entryName, javaSource, completed, total) -> {
                    File javaFile = safeChild(target, entryName);
                    if (javaFile == null) return;
                    File parent = javaFile.getParentFile();
                    if (parent != null && !parent.exists()) parent.mkdirs();
                    try (FileOutputStream fos = new FileOutputStream(javaFile)) {
                        fos.write(javaSource.getBytes(StandardCharsets.UTF_8));
                    }
                    written.add(entryName);
                }, io.github.abdurazaaqmohammed.agent.DecompileJob::isCancelled);
            } catch (IOException | LinkageError e) {
                throw new McpJson.McpToolException("Decompile failed: " + e.getMessage());
            }

            if (result.cancelled) {
                JsonObject cancelled = new JsonObject();
                cancelled.addProperty("cancelled", true);
                cancelled.addProperty("project_dir", target.getPath());
                cancelled.addProperty("classes", result.exportedCount);
                cancelled.addProperty("note", "Stopped by the user. What was already written is kept.");
                return cancelled;
            }
            if (result.exportedCount == 0) {
                throw new McpJson.McpToolException("Nothing decompiled (classes: " + result.totalClasses
                        + ", failed: " + result.failedCount + "). The dex may be packed or corrupt.");
            }

            AssistantProject.set(ctx.context, target, in.getPath(), result.exportedCount);

            JsonObject out = new JsonObject();
            out.addProperty("source", in.getPath());
            out.addProperty("project_dir", target.getPath());
            out.addProperty("classes", result.exportedCount);
            out.addProperty("failed", result.failedCount);
            out.add("packages", topPackages(written, 20));
            out.add("sample_classes", sampleClasses(written, 40));
            out.addProperty("note", "This project is now the current one. Read any class with mp_file_read_text using "
                    + "project_dir plus the class path, or list them with mp_project_info.");
            return out;
        } finally {
            if (tempDir != null) deleteTree(tempDir);
        }
    }

    /** What the assistant is currently pointed at, plus a filtered file list. */
    public JsonObject projectInfo(JsonObject args) throws McpJson.McpToolException {
        String dir = AssistantProject.dir(ctx.context);
        JsonObject out = new JsonObject();
        if (dir == null || dir.isEmpty()) {
            out.addProperty("attached", false);
            out.addProperty("note", "No decompiled project yet. Run mp_dex_decompile first.");
            return out;
        }
        File root = new File(dir);
        String filter = McpJson.str(args, "filter", null);
        int limit = McpJson.intVal(args, "limit", 150);
        JsonArray files = new JsonArray();
        int total = 0;
        if (root.isDirectory()) {
            List<File> all = new ArrayList<>();
            collect(root, all, 20000);
            all.sort(Comparator.comparing(File::getPath));
            for (File f : all) {
                String rel = root.toPath().relativize(f.toPath()).toString().replace(File.separatorChar, '/');
                if (filter != null && !filter.isEmpty() && !rel.toLowerCase(Locale.US).contains(filter.toLowerCase(Locale.US))) {
                    continue;
                }
                total++;
                if (files.size() < limit) files.add(rel);
            }
        }
        out.addProperty("attached", true);
        out.addProperty("project_dir", dir);
        out.addProperty("summary", AssistantProject.describe(ctx.context));
        out.addProperty("matches", total);
        out.add("files", files);
        if (total > files.size()) out.addProperty("truncated", true);
        return out;
    }

    // ------------------------------------------------------------------

    private static List<File> extractDex(File archive, File targetDir) throws McpJson.McpToolException {
        List<File> out = new ArrayList<>();
        try (ZipFile zf = new ZipFile(archive)) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry entry = en.nextElement();
                String name = entry.getName();
                if (entry.isDirectory()) continue;
                if (!name.toLowerCase(Locale.US).endsWith(".dex")) continue;
                if (name.contains("/")) continue;
                File dest = new File(targetDir, name);
                try (java.io.InputStream in = zf.getInputStream(entry);
                     FileOutputStream os = new FileOutputStream(dest)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                }
                out.add(dest);
            }
        } catch (Exception e) {
            throw new McpJson.McpToolException("Cannot read " + archive.getName() + ": " + e.getMessage());
        }
        return out;
    }

    private static JsonArray topPackages(Set<String> entries, int limit) {
        java.util.Map<String, Integer> counts = new java.util.HashMap<>();
        for (String e : entries) {
            String pkg = e;
            int slash = e.lastIndexOf('/');
            if (slash > 0) pkg = e.substring(0, slash).replace('/', '.');
            int dot = pkg.lastIndexOf('.');
            String top = dot > 0 ? pkg.substring(0, dot) : pkg;
            counts.merge(top, 1, Integer::sum);
        }
        List<java.util.Map.Entry<String, Integer>> sorted = new ArrayList<>(counts.entrySet());
        sorted.sort((a, b) -> b.getValue() - a.getValue());
        JsonArray out = new JsonArray();
        for (int i = 0; i < sorted.size() && i < limit; i++) {
            JsonObject o = new JsonObject();
            o.addProperty("package", sorted.get(i).getKey());
            o.addProperty("classes", sorted.get(i).getValue());
            out.add(o);
        }
        return out;
    }

    private static JsonArray sampleClasses(Set<String> entries, int limit) {
        List<String> list = new ArrayList<>(entries);
        list.sort(String::compareTo);
        JsonArray out = new JsonArray();
        for (int i = 0; i < list.size() && i < limit; i++) out.add(list.get(i));
        return out;
    }

    private static File safeChild(File root, String rel) {
        if (rel == null || rel.isEmpty()) return null;
        String clean = rel.replace('\\', '/');
        while (clean.startsWith("/")) clean = clean.substring(1);
        if (clean.contains("..")) return null;
        return new File(root, clean);
    }

    private static void collect(File dir, List<File> out, int cap) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (out.size() >= cap) return;
            if (f.isDirectory()) collect(f, out, cap);
            else out.add(f);
        }
    }

    private static void deleteTree(File f) {
        try {
            if (f == null) return;
            File[] files = f.listFiles();
            if (files != null) for (File c : files) deleteTree(c);
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        } catch (Exception ignored) {
        }
    }
}
