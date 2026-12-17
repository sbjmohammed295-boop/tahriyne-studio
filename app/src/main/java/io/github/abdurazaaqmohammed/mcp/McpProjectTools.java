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
    /**
     * Ranked search over the attached project and the file the user has open.
     *
     * <p>Same engine as the project browser's search box, so the assistant and the user find the
     * same things in the same order: file names, class and method declarations (Java, Kotlin,
     * Smali), then plain text, each with the line to look at.
     */
    /**
     * Writes a text file inside the attached project, keeping the original and returning the diff.
     *
     * <p>Three rules, all of them the user's: the target has to be inside the project he attached,
     * a compiled artifact (.apk, .dex, .jar, .aar, .so, .zip) is never edited in place, and the
     * previous version is copied to .studio-backups/<stamp>/ before a byte is overwritten. The
     * returned diff is what the chat shows, so the change is reviewed, not just applied.
     */
    public JsonObject writeProjectText(JsonObject args) throws McpJson.McpToolException {
        String requested = McpJson.reqStr(args, "path");
        String content = McpJson.reqStr(args, "content");
        String dir = AssistantProject.dir(ctx.context);
        if (dir == null || dir.isEmpty()) {
            throw new McpJson.McpToolException("No project is attached. Decompile or pick a project first;"
                    + " this tool only writes inside the attached project.");
        }
        File root;
        File target;
        try {
            root = new File(dir).getCanonicalFile();
            File raw = new File(requested);
            target = (raw.isAbsolute() ? raw : new File(root, requested)).getCanonicalFile();
        } catch (IOException e) {
            throw new McpJson.McpToolException("Cannot resolve that path: " + e.getMessage());
        }
        if (!target.getPath().equals(root.getPath())
                && !target.getPath().startsWith(root.getPath() + File.separator)) {
            throw new McpJson.McpToolException("Outside the project. Writes are limited to "
                    + root.getPath() + ", and that path is not inside it.");
        }
        String name = target.getName().toLowerCase(Locale.US);
        for (String blocked : new String[]{".apk", ".apks", ".dex", ".jar", ".aar", ".so", ".zip", ".arsc"}) {
            if (name.endsWith(blocked)) {
                throw new McpJson.McpToolException("Refusing to write " + target.getName()
                        + ": a compiled artifact is never edited in place. Edit its source instead.");
            }
        }
        String before = "";
        boolean existed = target.isFile();
        if (existed) {
            try {
                before = new String(Files.readAllBytes(target.toPath()), StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new McpJson.McpToolException("Cannot read the current file: " + e.getMessage());
            }
        }
        String backup = "";
        if (existed) {
            String stamp = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new java.util.Date());
            String rel = root.toPath().relativize(target.toPath()).toString();
            File copy = new File(root, ".studio-backups/" + stamp + "/" + rel);
            try {
                File parent = copy.getParentFile();
                if (parent != null && !parent.isDirectory()) parent.mkdirs();
                Files.copy(target.toPath(), copy.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                backup = copy.getPath();
            } catch (IOException e) {
                throw new McpJson.McpToolException("Could not keep a copy of the original, so nothing was written: "
                        + e.getMessage());
            }
        }
        if (before.equals(content)) {
            JsonObject same = new JsonObject();
            same.addProperty("changed", false);
            same.addProperty("path", target.getPath());
            same.addProperty("note", "The file already has exactly that text. Nothing was written.");
            return same;
        }
        try {
            File parent = target.getParentFile();
            if (parent != null && !parent.isDirectory()) parent.mkdirs();
            try (FileOutputStream out = new FileOutputStream(target)) {
                out.write(content.getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            throw new McpJson.McpToolException("The write failed: " + e.getMessage()
                    + (backup.isEmpty() ? "" : ". The original is at " + backup));
        }
        int[] counts = new int[2];
        String diff = unifiedDiff(before, content, counts);
        io.github.abdurazaaqmohammed.agent.AgentActivityLog.add(
                io.github.abdurazaaqmohammed.agent.AgentActivityLog.Kind.WRITE,
                root.toPath().relativize(target.toPath()) + "  +" + counts[0] + " -" + counts[1]);
        JsonObject out = new JsonObject();
        out.addProperty("changed", true);
        out.addProperty("path", target.getPath());
        out.addProperty("backup", backup);
        out.addProperty("added_lines", counts[0]);
        out.addProperty("removed_lines", counts[1]);
        out.add("diff", new com.google.gson.JsonPrimitive(diff));
        out.addProperty("note", backup.isEmpty()
                ? "New file written. There was no earlier version to keep."
                : "The earlier version is kept at " + backup);
        return out;
    }

    /**
     * A readable before/after diff: shared head and tail are trimmed, the changed middle is shown
     * as -old and +new with three lines of context either side, capped so a huge rewrite cannot
     * flood the chat.
     */
    private static String unifiedDiff(String before, String after, int[] counts) {
        String[] oldLines = before.isEmpty() ? new String[0] : before.split("\n", -1);
        String[] newLines = after.isEmpty() ? new String[0] : after.split("\n", -1);
        int head = 0;
        while (head < oldLines.length && head < newLines.length && oldLines[head].equals(newLines[head])) head++;
        int tail = 0;
        while (tail < oldLines.length - head && tail < newLines.length - head
                && oldLines[oldLines.length - 1 - tail].equals(newLines[newLines.length - 1 - tail])) tail++;
        int removed = oldLines.length - head - tail;
        int added = newLines.length - head - tail;
        counts[0] = Math.max(0, added);
        counts[1] = Math.max(0, removed);
        StringBuilder sb = new StringBuilder();
        sb.append("@@ -").append(head + 1).append(',').append(removed)
                .append(" +").append(head + 1).append(',').append(added).append(" @@\n");
        int contextStart = Math.max(0, head - 3);
        for (int i = contextStart; i < head; i++) sb.append(' ').append(oldLines[i]).append('\n');
        int shown = 0;
        for (int i = head; i < head + removed; i++) {
            if (shown++ >= 120) { sb.append("-… (").append(removed - 120).append(" more removed lines)\n"); break; }
            sb.append('-').append(oldLines[i]).append('\n');
        }
        shown = 0;
        for (int i = head; i < head + added; i++) {
            if (shown++ >= 120) { sb.append("+… (").append(added - 120).append(" more added lines)\n"); break; }
            sb.append('+').append(newLines[i]).append('\n');
        }
        int contextEnd = Math.min(oldLines.length, oldLines.length - tail + 3);
        for (int i = oldLines.length - tail; i < contextEnd; i++) sb.append(' ').append(oldLines[i]).append('\n');
        return sb.toString();
    }

    /**
     * Writes a small, real Android project: manifest, Gradle files, one activity, its strings.
     *
     * <p>"Build me an app" is a real request, and the honest first step is real files the user can
     * open and edit. The files are ordinary Gradle files; whether the build runs on the phone depends
     * on a Gradle toolchain being present, and the answer says so instead of pretending.</p>
     */
    public JsonObject scaffold(JsonObject args) throws McpJson.McpToolException {
        String path = McpJson.reqStr(args, "path");
        String pkg = McpJson.str(args, "package", "com.example.myapp");
        String label = McpJson.str(args, "label", "My App");
        String activity = McpJson.str(args, "activity", "MainActivity");
        if (!pkg.matches("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")) {
            throw new McpJson.McpToolException("The package must look like com.example.app, not " + pkg);
        }
        if (!activity.matches("[A-Z][A-Za-z0-9_]*")) {
            throw new McpJson.McpToolException("The activity name must be a Java class name, not " + activity);
        }
        File root = ctx.policy.resolve(path);
        if (!root.exists() && !root.mkdirs()) {
            throw new McpJson.McpToolException("Cannot create the folder: " + root.getPath());
        }
        if (!ctx.policy.canWrite(root.getPath())) {
            throw new McpJson.McpToolException("No write access to " + root.getPath());
        }
        String pkgPath = pkg.replace('.', '/');
        List<String> written = new ArrayList<>();
        write(new File(root, "settings.gradle"), "pluginManagement {\n    repositories { google(); mavenCentral(); gradlePluginPortal() }\n}\n"
                + "dependencyResolutionManagement {\n    repositories { google(); mavenCentral() }\n}\n"
                + "rootProject.name = \"" + label + "\"\ninclude ':app'\n", written);
        write(new File(root, "build.gradle"), "plugins {\n    id 'com.android.application' version '8.5.2' apply false\n}\n", written);
        write(new File(root, "gradle.properties"), "org.gradle.jvmargs=-Xmx1536m\nandroid.useAndroidX=true\n", written);
        write(new File(root, "app/build.gradle"), "plugins { id 'com.android.application' }\n\n"
                + "android {\n    namespace '" + pkg + "'\n    compileSdk 34\n\n    defaultConfig {\n"
                + "        applicationId '" + pkg + "'\n        minSdk 23\n        targetSdk 34\n"
                + "        versionCode 1\n        versionName '1.0'\n    }\n\n"
                + "    buildTypes {\n        release { minifyEnabled false }\n    }\n"
                + "    compileOptions {\n        sourceCompatibility JavaVersion.VERSION_17\n"
                + "        targetCompatibility JavaVersion.VERSION_17\n    }\n}\n", written);
        write(new File(root, "app/src/main/AndroidManifest.xml"), "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\">\n\n"
                + "    <application\n        android:allowBackup=\"false\"\n"
                + "        android:label=\"@string/app_name\"\n        android:supportsRtl=\"true\"\n"
                + "        android:theme=\"@android:style/Theme.Material.Light.NoActionBar\">\n"
                + "        <activity android:name=\".@ACTIVITY@\" android:exported=\"true\">\n"
                + "            <intent-filter>\n"
                + "                <action android:name=\"android.intent.action.MAIN\" />\n"
                + "                <category android:name=\"android.intent.category.LAUNCHER\" />\n"
                + "            </intent-filter>\n        </activity>\n    </application>\n\n</manifest>\n"
                        .replace("@ACTIVITY@", activity), written);
        write(new File(root, "app/src/main/res/values/strings.xml"), "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<resources>\n    <string name=\"app_name\">" + label.replace("&", "&amp;").replace("<", "&lt;") + "</string>\n"
                + "    <string name=\"hello\">Hello from " + label.replace("&", "&amp;").replace("<", "&lt;") + "</string>\n</resources>\n", written);
        write(new File(root, "app/src/main/java/" + pkgPath + "/" + activity + ".java"),
                "package " + pkg + ";\n\nimport android.app.Activity;\nimport android.os.Bundle;\n"
                        + "import android.widget.TextView;\n\n"
                        + "/** The one screen: a title and a line of text. Edit it, then build. */\n"
                        + "public class " + activity + " extends Activity {\n\n    @Override\n"
                        + "    protected void onCreate(Bundle savedInstanceState) {\n        super.onCreate(savedInstanceState);\n"
                        + "        TextView view = new TextView(this);\n"
                        + "        view.setText(R.string.hello);\n"
                        + "        view.setTextSize(20f);\n"
                        + "        view.setPadding(48, 96, 48, 48);\n"
                        + "        setContentView(view);\n    }\n}\n", written);
        write(new File(root, "README.md"), "# " + label + "\n\n"
                + "A small Android project written by Tahriyne Studio.\n\n"
                + "Build it where a Gradle toolchain exists:\n\n"
                + "    ./gradlew :app:assembleDebug\n\n"
                + "or, with Gradle installed and no wrapper:\n\n"
                + "    gradle :app:assembleDebug\n\n"
                + "The APK lands in app/build/outputs/apk/debug/app-debug.apk.\n", written);

        io.github.abdurazaaqmohammed.agent.AssistantProject.set(ctx.context, root, root.getPath(), written.size());
        io.github.abdurazaaqmohammed.agent.AssistantProject.setKind(ctx.context, "gradle project");

        JsonObject out = new JsonObject();
        out.addProperty("project_dir", root.getPath());
        out.addProperty("package", pkg);
        out.addProperty("activity", activity);
        out.add("files", new com.google.gson.JsonArray());
        for (String name : written) out.getAsJsonArray("files").add(name);
        out.addProperty("note", "Real files, attached as the current project. Edit them with mp_project_write_text. "
                + "Building a Gradle project on the phone needs a Gradle toolchain: mp_project_build runs it through "
                + "Termux when Termux is installed, and says so when it is not. Never claim a build ran when it did not.");
        return out;
    }

    private static void write(File file, String content, List<String> written) throws McpJson.McpToolException {
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new McpJson.McpToolException("Cannot create " + parent.getPath());
        }
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new McpJson.McpToolException("Cannot write " + file.getPath() + ": " + e.getMessage());
        }
        written.add(file.getPath());
    }

    /**
     * Rebuild the attached project into a signed, installable APK, without asking the user to open a
     * screen or press a button. This is the second step of the one-tap flow: decode, edit, rebuild.
     */
    public JsonObject rebuild(JsonObject args) throws McpJson.McpToolException {
        String dir = AssistantProject.dir(ctx.context);
        if (dir == null || dir.isEmpty()) {
            throw new McpJson.McpToolException("No project is attached, so there is nothing to rebuild. "
                    + "Decode the APK first with mp_dex_decompile.");
        }
        File project = new File(dir);
        if (!project.isDirectory()) {
            throw new McpJson.McpToolException("The attached project folder is gone: " + dir);
        }
        String outArg = McpJson.str(args, "output", null);
        File out = outArg != null && !outArg.isEmpty()
                ? ctx.policy.resolve(outArg)
                : io.github.abdurazaaqmohammed.agent.ProjectRebuild.outputFor(project);
        long started = System.currentTimeMillis();
        try {
            File signed = io.github.abdurazaaqmohammed.agent.ProjectRebuild.build(ctx.context, project, out);
            JsonObject result = new JsonObject();
            result.addProperty("project_dir", project.getPath());
            result.addProperty("apk", signed.getPath());
            result.addProperty("bytes", signed.length());
            result.addProperty("signed", true);
            result.addProperty("seconds", (System.currentTimeMillis() - started) / 1000.0);
            result.addProperty("note", "Signed and ready to install. The source APK was never modified. "
                    + "Tell the user the path and the size, and that installing it needs the signature to "
                    + "match the installed app or it has to be uninstalled first.");
            return result;
        } catch (Throwable e) {
            String message = e.getMessage() == null ? e.toString() : e.getMessage();
            throw new McpJson.McpToolException("Rebuild failed: " + message);
        }
    }

    /** Runs the attached project's own Gradle build through Termux and streams it to the panel. */
    public JsonObject build(JsonObject args) throws McpJson.McpToolException {
        String dir = AssistantProject.dir(ctx.context);
        if (dir == null || dir.isEmpty()) {
            throw new McpJson.McpToolException("No project is attached. Attach or decompile a project first.");
        }
        String task = McpJson.str(args, "task", "assembleDebug");
        JsonObject out = io.github.abdurazaaqmohammed.agent.ProjectBuild.start(ctx.context, new File(dir), task);
        if (out.has("error")) throw new McpJson.McpToolException(out.get("error").getAsString());
        return out;
    }

    /** Stops the running build. */
    public JsonObject stopBuild(JsonObject args) throws McpJson.McpToolException {
        return io.github.abdurazaaqmohammed.agent.ProjectBuild.stop(ctx.context);
    }

    public JsonObject search(JsonObject args) throws McpJson.McpToolException {
        String query = McpJson.reqStr(args, "query");
        String scope = McpJson.str(args, "scope", "auto");
        if (scope == null || scope.isEmpty()) scope = "auto";
        int limit = McpJson.intVal(args, "limit", 40);
        if (limit <= 0) limit = 40;
        if (limit > 200) limit = 200;
        long started = android.os.SystemClock.elapsedRealtime();

        String dir = AssistantProject.dir(ctx.context);
        File root = dir == null || dir.isEmpty() ? null : new File(dir);
        boolean wantProject = root != null && root.isDirectory()
                && (scope.equals("auto") || scope.equals("both") || scope.equals("project"));
        String openName = io.github.abdurazaaqmohammed.agent.OpenFileBridge.name();
        String openText = io.github.abdurazaaqmohammed.agent.OpenFileBridge.text();
        boolean wantOpen = !openText.isEmpty()
                && (scope.equals("auto") || scope.equals("both") || scope.equals("open_file"));

        JsonArray hits = new JsonArray();
        int total = 0;
        if (wantOpen) {
            java.util.List<io.github.abdurazaaqmohammed.feature.search.DeepSearch.Hit> bufferHits =
                    io.github.abdurazaaqmohammed.feature.search.DeepSearch.searchBuffer(openName, openText, query, limit);
            for (io.github.abdurazaaqmohammed.feature.search.DeepSearch.Hit hit : bufferHits) {
                total++;
                if (hits.size() >= limit) continue;
                JsonObject row = new JsonObject();
                row.addProperty("where", "open file: " + openName);
                row.addProperty("line", hit.line);
                row.addProperty("kind", io.github.abdurazaaqmohammed.feature.search.DeepSearch.label(hit.kind));
                row.addProperty("text", hit.context);
                hits.add(row);
            }
        }
        if (wantProject) {
            java.util.List<io.github.abdurazaaqmohammed.feature.search.DeepSearch.Hit> projectHits =
                    io.github.abdurazaaqmohammed.feature.search.DeepSearch.searchProject(root, query, limit, null);
            for (io.github.abdurazaaqmohammed.feature.search.DeepSearch.Hit hit : projectHits) {
                total++;
                if (hits.size() >= limit) continue;
                JsonObject row = new JsonObject();
                row.addProperty("where", root.getPath() + "/" + hit.display);
                row.addProperty("line", hit.line);
                row.addProperty("kind", io.github.abdurazaaqmohammed.feature.search.DeepSearch.label(hit.kind));
                row.addProperty("text", hit.context);
                hits.add(row);
            }
        }

        JsonObject out = new JsonObject();
        out.addProperty("query", query);
        out.addProperty("searched_project", wantProject ? root.getPath() : "");
        out.addProperty("searched_open_file", wantOpen ? openName : "");
        out.addProperty("count", total);
        out.addProperty("returned", hits.size());
        out.addProperty("elapsed_ms", android.os.SystemClock.elapsedRealtime() - started);
        out.add("hits", hits);
        if (total == 0) {
            out.addProperty("note", wantProject || wantOpen
                    ? "No match. Try a shorter word, or the exact name of the class or method."
                    : "Nothing to search: no project is attached and no file is open. Decompile a project or open a file first.");
        }
        return out;
    }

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
