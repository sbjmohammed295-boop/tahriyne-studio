package io.github.abdurazaaqmohammed.agent;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

import io.github.abdurazaaqmohammed.mcp.McpToolRegistry;

/**
 * Where the chat is, and what that place can do. Two things depend on it: which tools the
 * screen sends (a Dex editor has no use for the APK rebuild tools, and paying for all 78 on
 * every request is what made replies slow), and which conversation the panel belongs to.
 *
 * <p>Pure functions over plain strings, so a test can hold both without an activity.</p>
 */
final class AssistantTools {

    private AssistantTools() {
    }

    /**
     * Tool groups for one screen. The always-on core (list, read, search) is added by the
     * registry itself, so this only names what the screen adds on top of that.
     */
    static List<String> groupsFor(String activityName, String openFile) {
        String screen = activityName == null ? "" : activityName.toLowerCase(Locale.ROOT);
        String file = openFile == null ? "" : openFile.toLowerCase(Locale.ROOT);
        var groups = new LinkedHashSet<String>();
        if (screen.contains("dexeditor") || screen.contains("graph")) {
            groups.add(McpToolRegistry.GROUP_DEX);
            groups.add(McpToolRegistry.GROUP_FILE);
        } else if (screen.contains("mcpserver") || screen.contains("toolscenter")) {
            groups.add(McpToolRegistry.GROUP_APK);
            groups.add(McpToolRegistry.GROUP_ZIP);
            groups.add(McpToolRegistry.GROUP_DEX);
            groups.add(McpToolRegistry.GROUP_FILE);
        } else if (screen.contains("apk")) {
            groups.add(McpToolRegistry.GROUP_APK);
            groups.add(McpToolRegistry.GROUP_ZIP);
            groups.add(McpToolRegistry.GROUP_FILE);
        } else if (screen.contains("browser") || screen.contains("files")) {
            groups.add(McpToolRegistry.GROUP_FILE);
            groups.add(McpToolRegistry.GROUP_ZIP);
        } else {
            groups.add(McpToolRegistry.GROUP_FILE);
        }
        // The assistant itself is where he asks for the whole job - decode this APK, change it, give me
        // the signed APK - so its own screens carry every tool the job needs, not just the file ones.
        if (screen.contains("aiagent") || screen.contains("assistant") || screen.contains("chat")
                || screen.contains("studio")) {
            groups.add(McpToolRegistry.GROUP_DEX);
            groups.add(McpToolRegistry.GROUP_APK);
            groups.add(McpToolRegistry.GROUP_ZIP);
            groups.add(McpToolRegistry.GROUP_FILE);
        }
        // A project screen is a project screen even with nothing open: the decompiler and the
        // project browser are where he asks about a decoded APK, so the project tools belong there.
        if (screen.contains("decompile") || screen.contains("project")) {
            groups.add(McpToolRegistry.GROUP_DEX);
            groups.add(McpToolRegistry.GROUP_FILE);
        }
        // What is actually open decides too: a smali file needs the dex/project tools even
        // when the screen that holds it is a plain editor.
        if (file.endsWith(".apk")) {
            groups.add(McpToolRegistry.GROUP_APK);
            groups.add(McpToolRegistry.GROUP_ZIP);
            groups.add(McpToolRegistry.GROUP_DEX);
        } else if (file.endsWith(".zip") || file.endsWith(".jar") || file.endsWith(".aar")) {
            groups.add(McpToolRegistry.GROUP_ZIP);
        } else if (file.endsWith(".dex") || file.endsWith(".smali") || file.endsWith(".java")) {
            groups.add(McpToolRegistry.GROUP_DEX);
        }
        return List.copyOf(groups);
    }

    /**
     * The key a screen's own conversation lives under when no single file owns it.
     *
     * <p>The unit is the screen plus what it is showing: opening another class in the same
     * project, minimising the app or restarting it all land on the same conversation, and a
     * different APK or project is a different one. The screen part is the activity, never
     * its title, because the title changes with the open tab.</p>
     */
    static String panelKey(String screen, String scope) {
        String clean = scope == null || scope.isBlank() ? "-" : scope.trim();
        return "studio://assistant/screen/" + slug(screen) + "|" + clean;
    }

    static String slug(String screen) {
        if (screen == null) return "screen";
        StringBuilder out = new StringBuilder();
        boolean dash = false;
        for (int i = 0; i < screen.length() && out.length() < 64; i++) {
            char c = Character.toLowerCase(screen.charAt(i));
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) {
                out.append(c);
                dash = false;
            } else if (!dash && out.length() > 0) {
                out.append('-');
                dash = true;
            }
        }
        int end = out.length();
        while (end > 0 && out.charAt(end - 1) == '-') end--;
        return end == 0 ? "screen" : out.substring(0, end);
    }

    /**
     * The tool names the app actually sends for one screen and one open file.
     *
     * <p>This is the same path the chat uses at runtime: the groups from {@link #groupsFor}, fed to
     * the registry. It exists so the list can be read out of the running app and out of a test that
     * calls this method, instead of a test that rebuilds the list its own way and proves nothing.</p>
     */
    static List<String> toolNames(io.github.abdurazaaqmohammed.mcp.McpToolRegistry registry,
                                  String screen, String openFile) {
        List<String> names = new java.util.ArrayList<>();
        if (registry == null) return names;
        var tools = registry.openAiTools(groupsFor(screen, openFile));
        for (var element : tools) {
            try {
                names.add(element.getAsJsonObject().getAsJsonObject("function").get("name").getAsString());
            } catch (Throwable ignored) {
                // A malformed entry is the registry's problem, not the list's.
            }
        }
        return names;
    }

    /** For a log line or a test: how many groups a screen asked for. */
    static int count(Collection<String> groups) {
        return groups == null ? 0 : groups.size();
    }
}
