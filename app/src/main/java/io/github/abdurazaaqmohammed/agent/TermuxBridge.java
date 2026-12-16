package io.github.abdurazaaqmohammed.agent;

import android.content.Context;
import android.content.Intent;

import com.google.gson.JsonObject;

import java.io.File;

import io.github.abdurazaaqmohammed.feature.system.shell.TerminalKeyMapper;

/**
 * Runs a shell command inside Termux (needs Termux installed, "allow-external-apps = true" in
 * ~/.termux/termux.properties and the Termux RUN_COMMAND permission). Output is redirected to a log
 * file so the agent can read it back with the file tools.
 */
public final class TermuxBridge {

    private TermuxBridge() {
    }

    public static JsonObject run(Context context, String command, String workdir, File logFile) {
        JsonObject out = new JsonObject();
        // Asked once per process and remembered: this used to hit the package manager on every
        // shell or build action.
        if (!Toolchain.termuxInstalled(context)) {
            out.addProperty("error", "Termux is not installed");
            return out;
        }
        String wrapped = "( " + command + " ) > '" + logFile.getPath().replace("'", "'\\''") + "' 2>&1";
        Intent intent = new Intent(TerminalKeyMapper.TERMUX_RUN_COMMAND_ACTION);
        intent.setClassName(TerminalKeyMapper.TERMUX_PACKAGE, TerminalKeyMapper.TERMUX_RUN_COMMAND_SERVICE);
        intent.putExtra("com.termux.RUN_COMMAND_PATH", TerminalKeyMapper.TERMUX_BASH_PATH);
        intent.putExtra("com.termux.RUN_COMMAND_ARGUMENTS", TerminalKeyMapper.buildTermuxArguments(wrapped));
        intent.putExtra("com.termux.RUN_COMMAND_WORKDIR",
                workdir == null || workdir.isEmpty() ? "/data/data/com.termux/files/home" : workdir);
        intent.putExtra("com.termux.RUN_COMMAND_BACKGROUND", true);
        try {
            context.startService(intent);
            out.addProperty("started", true);
            out.addProperty("output_file", logFile.getPath());
            out.addProperty("note", "Command runs in Termux in the background. Wait a few seconds, then read output_file with mp_file_read_text. If it never appears, Termux may lack storage access or allow-external-apps.");
        } catch (Exception e) {
            out.addProperty("error", String.valueOf(e.getMessage()));
        }
        return out;
    }
}
