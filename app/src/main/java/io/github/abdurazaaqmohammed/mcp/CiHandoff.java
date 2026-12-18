package io.github.abdurazaaqmohammed.mcp;

import android.content.Context;

import com.google.gson.JsonObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Handing a build to CI, without pretending the phone can push.
 *
 * <p>Gradle does not run on the phone, so the honest options are a build without Gradle (the app's
 * own pipeline) or a build on CI. This does the second one as far as an app with no credentials
 * can: it writes a workflow file into the project, packs the project into a zip, and prints the
 * exact commands the user runs himself. It never pushes, never stores a token, and never claims a
 * CI result it did not read.</p>
 */
public final class CiHandoff {

    /** The workflow this writes. Plain Gradle, no secrets, artifact uploaded. */
    public static String workflow() {
        return String.join("\n",
                "# Written by Tahriyne Studio. Build on CI because Gradle does not run on the phone.",
                "name: studio-build",
                "on:",
                "  workflow_dispatch:",
                "  push:",
                "    branches: [ main ]",
                "jobs:",
                "  build:",
                "    runs-on: ubuntu-latest",
                "    steps:",
                "      - uses: actions/checkout@v4",
                "      - uses: actions/setup-java@v4",
                "        with:",
                "          distribution: temurin",
                "          java-version: '17'",
                "      - name: Build debug APK",
                "        run: chmod +x ./gradlew && ./gradlew assembleDebug --no-daemon",
                "      - uses: actions/upload-artifact@v4",
                "        with:",
                "          name: debug-apk",
                "          path: '**/build/outputs/apk/debug/*.apk'",
                "");
    }

    /** Where the workflow goes inside a project. */
    public static File workflowFile(File projectDir) {
        return new File(new File(new File(projectDir, ".github"), "workflows"), "studio-ci-build.yml");
    }

    private CiHandoff() {
    }

    /** Writes the workflow into the project. Returns the file it wrote. */
    public static File writeWorkflow(File projectDir) throws IOException {
        if (projectDir == null || !projectDir.isDirectory()) {
            throw new IOException("No project folder to write a workflow into");
        }
        File target = workflowFile(projectDir);
        File parent = target.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Cannot create " + parent);
        }
        try (FileOutputStream out = new FileOutputStream(target)) {
            out.write(workflow().getBytes(StandardCharsets.UTF_8));
        }
        return target;
    }

    /** Packs the project into a zip the user can push or upload himself. */
    public static File bundle(File projectDir, File outZip) throws IOException {
        if (projectDir == null || !projectDir.isDirectory()) {
            throw new IOException("No project folder to pack");
        }
        if (outZip.getParentFile() != null && !outZip.getParentFile().isDirectory()
                && !outZip.getParentFile().mkdirs()) {
            throw new IOException("Cannot create " + outZip.getParentFile());
        }
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(outZip))) {
            pack(projectDir, projectDir, zip);
        }
        return outZip;
    }

    private static void pack(File root, File file, ZipOutputStream zip) throws IOException {
        HostCancel.check();
        File[] children = file.listFiles();
        if (children == null) {
            if (file.isFile()) {
                String name = root.toURI().relativize(file.toURI()).getPath();
                zip.putNextEntry(new ZipEntry(name));
                zip.write(java.nio.file.Files.readAllBytes(file.toPath()));
                zip.closeEntry();
            }
            return;
        }
        if (children.length == 0 && file.isDirectory()) {
            String name = root.toURI().relativize(file.toURI()).getPath();
            if (!name.isEmpty()) {
                zip.putNextEntry(new ZipEntry(name.endsWith("/") ? name : name + "/"));
                zip.closeEntry();
            }
            return;
        }
        for (File child : children) {
            if (child.isDirectory() && (child.getName().equals(".git") || child.getName().equals("build"))) {
                continue;
            }
            pack(root, child, zip);
        }
    }

    /** The exact steps for the user, and what the app cannot do for him. */
    public static String instructions(File workflow, File zip) {
        return "اكتب الخطوات في الطرفية على حاسوبك:\n"
                + "  unzip " + zip.getAbsolutePath() + " -d myapp\n"
                + "  cd myapp && git init && git add . && git commit -m \"studio build\"\n"
                + "  git remote add origin <عنوان مستودعك> && git push -u origin main\n"
                + "ثم من صفحة Actions في المستودع شغّل studio-build ونزّل الـ artifact.\n"
                + "ملف الـ workflow مكتوب هنا: " + workflow.getAbsolutePath() + "\n"
                + "التطبيق لا يدفع إلى GitHub ولا يخزّن رمزًا ولا يقرأ نتيجة CI: هذه الخطوات لك، لا له.";
    }

    /** The host tool: write the workflow, pack the project, and say what is left to the user. */
    public static JsonObject handoff(Context context, JsonObject args) throws McpJson.McpToolException {
        String projectPath = McpJson.reqStr(args, "project");
        File project = new File(projectPath);
        if (!project.isDirectory()) {
            throw new McpJson.McpToolException("No project folder at " + projectPath);
        }
        try {
            File workflow = writeWorkflow(project);
            File zip = new File(new File(context.getCacheDir(), "ci-handoff"),
                    project.getName() + "-ci.zip");
            bundle(project, zip);
            JsonObject result = new JsonObject();
            result.addProperty("workflow", workflow.getAbsolutePath());
            result.addProperty("zip", zip.getAbsolutePath());
            result.addProperty("zip_bytes", zip.length());
            result.addProperty("sha256", McpHostTools.sha256(zip));
            result.addProperty("instructions", instructions(workflow, zip));
            result.addProperty("cannot", "push to GitHub, keep a token, or read the CI result back");
            return result;
        } catch (McpJson.McpToolException rethrow) {
            throw rethrow;
        } catch (Throwable error) {
            throw new McpJson.McpToolException("CI handoff failed: "
                    + (error.getMessage() == null ? error.toString() : error.getMessage()));
        }
    }
}
