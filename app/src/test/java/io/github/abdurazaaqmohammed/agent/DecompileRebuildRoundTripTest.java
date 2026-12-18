package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.File;
import java.nio.file.Files;
import java.util.List;

/**
 * The two paths he uses most, end to end on real code: decompile an APK into a project, then rebuild
 * that project into a signed APK.
 *
 * <p>This runs the same reandroid calls the decompile screen makes and then the same ProjectRebuild
 * the rebuild button calls, so a break in either shows up here instead of on his phone.</p>
 */
@RunWith(RobolectricTestRunner.class)
public class DecompileRebuildRoundTripTest {

    private Context context() {
        return ApplicationProvider.getApplicationContext();
    }

    @Test
    public void anApkDecompilesAndTheProjectRebuildsIntoASignedApk() throws Exception {
        Context context = context();
        File apk = new File("src/test/resources/fixture-v2.apk");
        assertTrue("fixture", apk.isFile());
        File work = Files.createTempDirectory("round-trip").toFile();
        File input = new File(work, "fixture.apk");
        Files.copy(apk.toPath(), input.toPath());

        // --- the decompile screen's two phases, same options -------------------------------
        int api = io.github.abdurazaaqmohammed.feature.apk.FrameworkExtractor.MIN_API;
        io.github.abdurazaaqmohammed.feature.apk.FrameworkExtractor.ensureFrameworkExtracted(context, api);
        // The rebuild reads the framework for the project's targetSdk, and the app prepares all of
        // them at startup. Do the same here, or the compile step asks for a file nobody wrote.
        io.github.abdurazaaqmohammed.feature.apk.FrameworkExtractor.extractAllMissing(context);
        File project = new File(work, "fixture_decoded");

        com.reandroid.apkeditor.decompile.DecompileOptions options =
                new com.reandroid.apkeditor.decompile.DecompileOptions();
        options.inputFile = input;
        options.outputFile = project;
        options.frameworkVersion = api;
        options.type = com.reandroid.apkeditor.decompile.DecompileOptions.TYPE_XML;
        options.dexLib = com.reandroid.apkeditor.decompile.DecompileOptions.DEX_LIB_INTERNAL;
        options.dex = true;
        options.noDexDebug = true;
        options.keepResPath = true;
        options.splitJson = true;
        options.validateResDir = true;
        options.force = true;
        com.reandroid.apk.APKLogger logger = new com.reandroid.apk.APKLogger() {
            @Override public void logMessage(String msg) { }
            @Override public void logError(String msg, Throwable tr) {
                System.out.println("ENGINE ERROR: " + msg + " " + tr);
            }
            @Override public void logVerbose(String msg) { }
        };
        options.newCommandExecutor(logger).runCommand();

        assertTrue("the decompile wrote a project folder", project.isDirectory());
        assertTrue("the manifest decoded", new File(project, "AndroidManifest.xml").isFile());
        // reandroid keeps its own layout (resources/, res-files/, path-map.json), not apktool's res/.
        assertTrue("resources decoded, project holds: " + java.util.Arrays.toString(project.list()),
                new File(project, "resources.arsc").isFile()
                        || new File(project, "res").isDirectory()
                        || new File(project, "resources").isDirectory()
                        || new File(project, "res-files").isDirectory());

        // Phase 2: smali, one dex at a time.
        com.reandroid.apkeditor.decompile.DecompileOptions smaliOptions =
                new com.reandroid.apkeditor.decompile.DecompileOptions();
        smaliOptions.dexLib = com.reandroid.apkeditor.decompile.DecompileOptions.DEX_LIB_INTERNAL;
        smaliOptions.dex = false;
        smaliOptions.noDexDebug = true;
        com.reandroid.apkeditor.smali.SmaliDecompiler smali =
                new com.reandroid.apkeditor.smali.SmaliDecompiler(null, smaliOptions);
        smali.setApkLogger(logger);
        com.reandroid.apk.ApkModule module = com.reandroid.apk.ApkModule.loadApkFile(input);
        try {
            List<com.reandroid.apk.DexFileInputSource> dexes = module.listDexFiles();
            assertTrue("the fixture has a dex", !dexes.isEmpty());
            for (com.reandroid.apk.DexFileInputSource source : dexes) {
                smali.decodeDex(source, project);
            }
        } finally {
            module.close();
        }
        File smaliDir = new File(project, "smali");
        assertTrue("smali decoded: " + project.list(), smaliDir.isDirectory());
        assertTrue("smali classes decoded", countFiles(smaliDir) > 0);

        // --- the rebuild button's path ---------------------------------------------------
        File out = new File(work, "rebuilt_signed.apk");
        File signed = ProjectRebuild.build(context, project, out);
        assertTrue("the rebuild produced an APK", signed.isFile());
        assertTrue("the APK has bytes", signed.length() > 0);

        // The APK is a real zip with a manifest and a resource table, and it carries a signature.
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(signed)) {
            assertNotNull("the rebuilt APK has a manifest", zip.getEntry("AndroidManifest.xml"));
            assertNotNull("the rebuilt APK has resources", zip.getEntry("resources.arsc"));
            assertNotNull("the rebuilt APK has a dex", zip.getEntry("classes.dex"));
        }
        ApkScan.Report report = ApkScan.scan(signed);
        assertNotNull(report);
        assertTrue("the rebuilt APK is signed: " + report.certificates, !report.certificates.isEmpty());
        String decodedManifest = new String(Files.readAllBytes(
                new File(project, "AndroidManifest.xml").toPath()), java.nio.charset.StandardCharsets.UTF_8);
        assertTrue("the project kept its package", decodedManifest.contains("fixture"));
    }

    private static int countFiles(File dir) {
        int count = 0;
        File[] children = dir.listFiles();
        if (children == null) return 0;
        for (File child : children) {
            count += child.isDirectory() ? countFiles(child) : 1;
        }
        return count;
    }
}
