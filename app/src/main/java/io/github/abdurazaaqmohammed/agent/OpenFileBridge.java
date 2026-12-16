package io.github.abdurazaaqmohammed.agent;

/**
 * The text of the file the user is looking at, published by whichever screen holds it.
 *
 * A Smali class opened in the dex editor exists only inside the APK, so a file tool can never reach
 * it; this is how the assistant reads it, in full or in windows, without the screen having to keep
 * the chat alive. Read-only by construction: there is no way to write through it.
 */
public final class OpenFileBridge {

    private static volatile String name = "";
    private static volatile String text = "";

    private OpenFileBridge() {
    }

    /** Called by the screen holding the editor, on the main thread, whenever the file changes. */
    public static void publish(String fileName, String content) {
        name = fileName == null ? "" : fileName;
        text = content == null ? "" : content;
    }

    public static void clear() {
        name = "";
        text = "";
    }

    public static String name() {
        return name;
    }

    public static String text() {
        return text;
    }

    public static boolean has() {
        return !text.isEmpty();
    }
}
