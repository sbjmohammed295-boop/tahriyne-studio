package io.github.abdurazaaqmohammed.agent;

import android.content.Context;

import java.io.File;

/**
 * What the app itself knows about what he selected, so the assistant never answers "I have no
 * context" about a project it is already pointed at.
 *
 * <p>The app records the project when a decompile or a project build finishes, and the open file
 * when he opens one. That is local state. This class turns it into a short answer, and into one
 * line of prompt for a provider that can actually use it, without ever sending file contents.</p>
 */
final class AssistantSelection {

    private AssistantSelection() {
    }

    /** The project folder's own name, never the full path, or "" when nothing is recorded. */
    static String projectName(Context context) {
        String dir = AssistantProject.dir(context);
        if (dir == null || dir.isEmpty()) return "";
        File folder = new File(dir);
        String name = folder.getName();
        return name == null || name.isEmpty() ? dir : name;
    }

    static String projectKind(Context context) {
        String kind = AssistantProject.kind(context);
        return kind == null ? "" : kind;
    }

    static int projectFiles(Context context) {
        return AssistantProject.count(context);
    }

    /** The file he has open right now, or "" when none. */
    static String openFile(Context context) {
        String open = AssistantProject.openFile(context);
        return open == null ? "" : open;
    }

    /** True when the app is pointed at a project or a file at all. */
    static boolean anythingSelected(Context context) {
        return !projectName(context).isEmpty() || !openFile(context).isEmpty();
    }

    /** What he is asking about, when he asks. */
    enum Kind { NONE, PROJECT, CAPABILITY }

    private static final String[] PROJECT_PHRASES = {
            "شنو المشروع", "واش عرفت المشروع", "شكون المشروع", "المشروع اللي كنخدم عليه",
            "شنو الملف", "واش عرفت الملف", "فين كنخدم", "شنو كنخدم عليه", "شنو عندك",
            "واش كتشوف الملف", "واش عندك شي مشروع", "شنو الملف اللي مفتوح",
            "what project", "which project", "what file", "which file", "what am i working on",
            "which file am i working on", "what do you see"
    };

    private static final String[] CAPABILITY_PHRASES = {
            "شنو تقدر تدير", "شنو كتقدر تدير", "شنو المهارات", "واش تقدر تعدل", "واش تقدر ترفع",
            "what can you do", "what can you do here", "what are your skills", "can you edit"
    };

    static Kind question(String text) {
        String asked = AssistantStatus.strip(text);
        if (asked.isEmpty() || asked.length() > 64) return Kind.NONE;
        if (normalize(PROJECT_PHRASES).contains(asked)) return Kind.PROJECT;
        if (normalize(CAPABILITY_PHRASES).contains(asked)) return Kind.CAPABILITY;
        return Kind.NONE;
    }

    /** The phrases in the same shape strip() produces, so spelling variants still match. */
    private static java.util.Set<String> normalize(String[] phrases) {
        java.util.Set<String> all = new java.util.HashSet<>();
        for (String phrase : phrases) all.add(AssistantStatus.strip(phrase));
        return all;
    }

    /**
     * One line for the provider's system prompt: the project's name, its kind and the open file.
     * A name, not a path, and never any file content. Null when there is nothing to say.
     */
    static String promptLine(Context context) {
        boolean project = !projectName(context).isEmpty();
        boolean file = !openFile(context).isEmpty();
        // A SAF pick is deliberately left out: the project tools cannot read a document URI, so
        // saying they point at it would be false, and its name is his to share or not.
        if (!project && !file) return null;
        // Deliberately generic: which project, which file and which folder are his, and they do not
        // go to a provider without him choosing to share them. The model only needs to know that a
        // selection exists and that the tools already point at it.
        StringBuilder line = new StringBuilder(
                "The user has a selection open in the app that the file tools already point at.");
        if (project) line.append(" A project is open for reading and searching.");
        if (file) line.append(" One of its files is open in front of him.");
        line.append(" Do not ask him for a path or a name; ask the tools.");
        return line.toString();
    }
}
