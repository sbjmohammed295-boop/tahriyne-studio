package io.github.abdurazaaqmohammed.agent;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Short guidance packs that teach the model how to read the language of the file the user has open.
 *
 * They are plain text assets, not code: nothing here runs, and nothing here can touch a file. One
 * pack is chosen from the open file's extension, the same way the open-file excerpt is chosen, and it
 * is added to the turn's instructions only while that language is the file in focus.
 */
public final class LanguagePacks {

    /** How much of a pack is allowed into one turn. Well above the packs' own size, as a guard. */
    public static final int MAX_CHARS = 8000;

    public static final String SMALI = "smali";
    public static final String JAVA = "java";
    public static final String KOTLIN = "kotlin";
    public static final String PYTHON = "python";
    public static final String SHELL = "shell";
    public static final String JAVASCRIPT = "javascript";
    public static final String XML = "xml";
    public static final String ANDROID_BUILD = "android-build";

    /** Always-on pack: how to answer, not how to read a language. */
    public static final String ANSWER = "answer";

    /** The Smali Max skill pack: the screen and the assistant read the same rules. */
    public static final String SMALI_MAX = "smali-max";

    private static final ConcurrentHashMap<String, String> CACHE = new ConcurrentHashMap<>();

    private LanguagePacks() {
    }

    /**
     * Which pack belongs to a file name, or null when the language has none.
     *
     * The dex editor hands over a logical name such as {@code com.example.Main.smali}, so the test is
     * on the extension, never on the whole path.
     */
    public static String idForFile(String file) {
        if (file == null) return null;
        String name = file.trim().toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        // A dot at position 0 is a hidden file such as ".smali", not a smali source file.
        if (dot <= 0 || dot == name.length() - 1) return null;
        String ext = name.substring(dot + 1);
        switch (ext) {
            case "smali":
                return SMALI;
            case "java":
                return JAVA;
            case "kt":
            case "kts":
                return KOTLIN;
            case "py":
            case "pyw":
                return PYTHON;
            case "sh":
            case "bash":
            case "zsh":
            case "bashrc":
            case "zshrc":
                return SHELL;
            case "xml":
                return XML;
            case "js":
            case "mjs":
            case "cjs":
            case "jsx":
            case "ts":
            case "tsx":
                return JAVASCRIPT;
            default:
                return null;
        }
    }

    /** Read one pack from the bundled assets, capped. Returns null when it is missing or empty. */
    public static String load(Context context, String id) {
        if (context == null || id == null) return null;
        String cached = CACHE.get(id);
        if (cached != null) return cached;
        try (InputStream in = context.getAssets().open("lang/" + id + ".txt")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
                if (out.size() > MAX_CHARS * 4) break;
            }
            String text = out.toString("UTF-8").trim();
            if (text.isEmpty()) return null;
            if (text.length() > MAX_CHARS) text = text.substring(0, MAX_CHARS);
            CACHE.put(id, text);
            return text;
        } catch (Exception e) {
            return null;
        }
    }

    /** The pack for an open file, or null when this file's language has none. */
    public static String forFile(Context context, String file) {
        return load(context, idForFile(file));
    }

    /**
     * The pack for a decoded project with no single file in focus: the work there is smali and
     * resource XML, so those two packs apply. Without this the assistant answered questions about a
     * project it was holding with no editing guidance at all.
     */
    public static String forProject(Context context) {
        String smali = load(context, SMALI);
        String build = load(context, ANDROID_BUILD);
        if (smali == null) return build;
        if (build == null) return smali;
        return smali + "\n\n" + build;
    }

    /**
     * The tone pack. Loaded on every turn, whatever is open, because the way it answers is the
     * part he complained about most: lectures instead of work, and an objection repeated turn
     * after turn.
     */
    /** The pack for the Smali Max screen, so the assistant works the way the screen is built. */
    public static String smaliMaxPack(Context context) {
        return load(context, SMALI_MAX);
    }

    public static String answerPack(Context context) {
        return load(context, ANSWER);
    }

    /** The build pack on its own, for a project made of Gradle files rather than a decoded APK. */
    public static String buildPack(Context context) {
        return load(context, ANDROID_BUILD);
    }
}
