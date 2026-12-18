package io.github.abdurazaaqmohammed.mcp;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Which tools are allowed to run at all.
 *
 * <p>A tool is a capability, not a menu item. Reading is on, because an assistant that cannot read
 * is useless; anything that writes, deletes, rebuilds, signs or installs is off until the user
 * switches that tool on by name. The switch is per tool and it is kept in the app's own
 * preferences, so nothing here depends on the model behaving.</p>
 *
 * <p>The classification is by name on purpose: a new tool gets a decision from its name rather
 * than silently inheriting "allowed", and a name that matches nothing is treated as a write, which
 * is the safe side.</p>
 */
public final class ToolConsent {

    /** Reading the phone, the app's own folders and an APK's insides. Allowed by default. */
    private static final String[] READ_MARKERS = {
            "_list", "_read", "_info", "_search", "_get_", "_sessions", "_outline", "_xref",
            "_verify", "_check", "_scan", "_report", "_manifest", "_available", "_installed",
            "_colors", "_strings", "_signature", "_inspect", "_disassemble", "_control_flow",
            "_map_address", "_policy", "_design_report",
    };

    /** Changing something: files, entries, images, strings, colours. Needs the user's yes. */
    private static final String[] WRITE_MARKERS = {
            "_write", "_delete", "_move", "_copy", "_rename", "_mkdir", "_touch", "_append",
            "_patch", "_truncate", "_upload", "_download", "_set_", "_replace", "_add_", "_merge",
            "_extract", "_create", "_scaffold", "_export", "_unpack", "_dump",
    };

    /** Runs a toolchain and produces an artifact. Needs the user's yes, every time it is turned on. */
    private static final String[] BUILD_MARKERS = {
            "_build", "_rebuild", "_sign", "_install", "_decompile",
    };

    private ToolConsent() {
    }

    /** read, write or build. Unknown names are treated as build, the strictest. */
    public static String kind(String tool) {
        String name = tool == null ? "" : tool.toLowerCase(Locale.ROOT);
        for (String marker : BUILD_MARKERS) {
            if (name.contains(marker)) return "build";
        }
        for (String marker : WRITE_MARKERS) {
            if (name.contains(marker)) return "write";
        }
        for (String marker : READ_MARKERS) {
            if (name.contains(marker)) return "read";
        }
        return "build";
    }

    /** Reading needs no switch. Everything else does. */
    public static boolean needsConsent(String tool) {
        return !"read".equals(kind(tool));
    }

    private static SharedPreferences prefs(Context context) {
        return androidx.preference.PreferenceManager.getDefaultSharedPreferences(context);
    }

    private static String key(String tool) {
        return "mcp_consent_" + (tool == null ? "" : tool);
    }

    /** Whether this tool may run right now. */
    public static boolean allows(Context context, String tool) {
        if (tool == null || tool.isEmpty()) return false;
        if (!needsConsent(tool)) return true;
        try {
            return prefs(context).getBoolean(key(tool), false);
        } catch (Throwable error) {
            return false;
        }
    }

    public static void setAllowed(Context context, String tool, boolean allowed) {
        if (tool == null || tool.isEmpty()) return;
        try {
            prefs(context).edit().putBoolean(key(tool), allowed).apply();
        } catch (Throwable ignored) {
        }
    }

    /** Turns on every tool of one kind, or turns them all off. */
    public static void setAll(Context context, List<String> tools, boolean allowed) {
        if (tools == null) return;
        SharedPreferences.Editor editor = prefs(context).edit();
        for (String tool : tools) {
            if (!needsConsent(tool)) continue;
            editor.putBoolean(key(tool), allowed);
        }
        editor.apply();
    }

    /** How many of these tools are switched on, for the screen's summary line. */
    public static int allowedCount(Context context, List<String> tools) {
        int count = 0;
        if (tools == null) return 0;
        for (String tool : tools) {
            if (allows(context, tool)) count++;
        }
        return count;
    }

    /** The sentence a blocked call returns, so the model can say something true to the user. */
    public static String refusal(String tool) {
        return "This tool is switched off: " + tool + " (" + kind(tool) + "). The user has to turn it on"
                + " in Studio's MCP settings before it can run. Nothing was changed.";
    }

    /** The tools of one kind, for a settings section. */
    public static List<String> ofKind(List<String> tools, String kind) {
        List<String> out = new ArrayList<>();
        if (tools == null) return out;
        for (String tool : tools) {
            if (kind(tool).equals(kind)) out.add(tool);
        }
        return out;
    }
}
