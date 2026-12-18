package io.github.abdurazaaqmohammed.agent;

import java.io.File;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Recognises a split bundle: an {@code .apks} file from a store or from APKMirror is a zip of split
 * APKs, not one APK.
 *
 * <p>Nothing in Studio rebuilds a bundle into a single APK, and the engine would fail deep inside
 * signing, which reads as "signing is broken" when the real answer is "this is not one APK". So the
 * picker says what the file is, in one line, instead of letting the wrong error speak.</p>
 */
public final class ApkBundle {

    private ApkBundle() {
    }

    /** True when this file is a zip holding split APKs rather than a single installable APK. */
    public static boolean isSplitBundle(File file) {
        if (file == null || !file.isFile()) return false;
        if (file.getName().toLowerCase(java.util.Locale.US).endsWith(".apks")) return true;
        try (ZipFile zip = new ZipFile(file)) {
            boolean hasBaseApk = false;
            boolean hasSplit = false;
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if (name.equals("toc.pb") || name.startsWith("splits/")) return true;
                if (name.endsWith(".apk")) {
                    // Several APKs inside one zip is the bundle layout: base plus config splits.
                    if (hasBaseApk) {
                        hasSplit = true;
                    }
                    hasBaseApk = true;
                }
                if (name.equals("AndroidManifest.xml") || name.equals("resources.arsc")) {
                    // A real APK carries these at the top level; a bundle does not.
                    return false;
                }
            }
            return hasSplit;
        } catch (Throwable notAZip) {
            return false;
        }
    }

    /** The one line the screens show for a bundle. */
    public static String refusal(File file) {
        return file == null ? "" : file.getName()
                + " is a split bundle (several APKs in one file, like .apks from APKMirror), not one"
                + " APK. Studio cannot rebuild it as a single APK yet. Pick the base APK on its own,"
                + " or install the bundle with an installer that supports splits.";
    }
}
