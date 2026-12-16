package io.github.abdurazaaqmohammed.agent;

import android.content.Context;

import com.google.gson.JsonObject;

import io.github.abdurazaaqmohammed.MPManager.R;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

/**
 * Runs a project's own Gradle build on the phone, through Termux, and streams what it prints.
 *
 * <p>Nothing here compiles anything itself: the project's wrapper does the build, and this only
 * starts it, follows its log line by line into the activity panel, and can stop it. Every line is
 * an {@link AgentActivityLog.Kind#BUILD} entry, so the panel shows the build as it happens even
 * after the chat is closed.
 *
 * <p>The device needs Termux with RUN_COMMAND allowed (the app already talks to it for shell
 * work). When it is missing or refuses, the caller is told plainly instead of being left waiting.
 */
public final class ProjectBuild {

    private static final String EXIT_MARK = "__STUDIO_BUILD_EXIT__:";
    private static final long TIMEOUT_MS = 45L * 60L * 1000L;

    private static volatile boolean running;
    private static volatile File currentLog;

    private ProjectBuild() {
    }

    public static boolean isRunning() {
        return running;
    }

    /** @return a result object: started, or the reason it could not start. */
    public static JsonObject start(Context context, File projectDir, String task) {
        JsonObject out = new JsonObject();
        if (running) {
            out.addProperty("error", "A build is already running. Stop it first, or wait for it to finish.");
            return out;
        }
        if (projectDir == null || !projectDir.isDirectory()) {
            out.addProperty("error", "No project folder to build. Attach a project first.");
            return out;
        }
        File wrapper = new File(projectDir, "gradlew");
        boolean hasWrapper = wrapper.isFile();
        boolean hasScript = new File(projectDir, "build.gradle").isFile()
                || new File(projectDir, "build.gradle.kts").isFile()
                || new File(projectDir, "settings.gradle").isFile()
                || new File(projectDir, "settings.gradle.kts").isFile();
        if (!hasWrapper && !hasScript) {
            out.addProperty("error", "This folder is not a Gradle project: no gradlew and no build.gradle.");
            return out;
        }
        // Fail fast and say what is missing: no Termux, no JDK or no Gradle means the build cannot
        // run at all, and the rest of the app has to keep working without them.
        Toolchain.State toolchain = Toolchain.check(context, hasWrapper);
        if (!toolchain.ready) {
            out.addProperty("error", toolchainMessage(context, toolchain, hasWrapper));
            out.addProperty("termux", toolchain.termux);
            out.addProperty("java", toolchain.java);
            out.addProperty("gradle", toolchain.gradle);
            out.addProperty("needs_toolchain", true);
            return out;
        }
        String wanted = task == null || task.trim().isEmpty() ? "assembleDebug" : task.trim();
        if (!wanted.matches("[A-Za-z0-9_:.\\- ]{1,80}")) {
            out.addProperty("error", "That task name has characters a Gradle task cannot have.");
            return out;
        }
        File dir = new File(context.getFilesDir(), "builds/" + System.currentTimeMillis());
        if (!dir.isDirectory() && !dir.mkdirs()) {
            out.addProperty("error", "Cannot create the build log folder.");
            return out;
        }
        File log = new File(dir, "build.log");
        String quoted = projectDir.getAbsolutePath().replace("'", "'\\''");
        String command = "cd '" + quoted + "' && "
                + (hasWrapper ? "chmod +x gradlew 2>/dev/null; ./gradlew " : "gradle ")
                + wanted + " --no-daemon --console=plain; echo " + EXIT_MARK + "$?";
        JsonObject launched = TermuxBridge.run(context, command, projectDir.getAbsolutePath(), log);
        if (launched.has("error")) {
            out.add("error", launched.get("error"));
            return out;
        }
        running = true;
        currentLog = log;
        AgentActivityLog.setRunning(true);
        AgentActivityLog.add(AgentActivityLog.Kind.BUILD, "build started: " + wanted + " in " + projectDir.getName());
        startTailer(log);
        out.addProperty("started", true);
        out.addProperty("task", wanted);
        out.addProperty("project", projectDir.getPath());
        out.addProperty("log_path", log.getPath());
        out.addProperty("note", "The build runs in Termux. Its output appears in the activity panel as it prints;"
                + " read the log file with mp_file_read_text if you need the whole thing afterwards.");
        return out;
    }

    /**
     * One sentence for the user, in his language, naming exactly what is missing.
     *
     * <p>Nothing is retried and nothing waits: this is the whole answer when the toolchain is not
     * there, and the app keeps working without it.
     */
    private static String toolchainMessage(Context context, Toolchain.State state, boolean hasWrapper) {
        int id;
        if (!state.termux) {
            id = R.string.build_needs_termux;
        } else if (!state.java) {
            id = R.string.build_needs_jdk;
        } else if (!hasWrapper && !state.gradle) {
            id = R.string.build_needs_gradle;
        } else {
            id = R.string.build_termux_silent;
        }
        try {
            return context.getString(id);
        } catch (Throwable ignored) {
            return "The build toolchain is not available on this phone.";
        }
    }

    /** @return whether a stop was sent to a running build. */
    public static JsonObject stop(Context context) {
        JsonObject out = new JsonObject();
        if (!running) {
            out.addProperty("stopped", false);
            out.addProperty("note", "No build is running.");
            return out;
        }
        File dir = new File(context.getFilesDir(), "builds");
        File log = new File(dir, "stop-" + System.currentTimeMillis() + ".log");
        String command = "pkill -f GradleWrapperMain 2>/dev/null; "
                + "pkill -f 'org.gradle.launcher' 2>/dev/null; "
                + "pkill -f gradlew 2>/dev/null; echo stop-sent";
        JsonObject launched = TermuxBridge.run(context, command, null, log);
        AgentActivityLog.add(AgentActivityLog.Kind.BUILD, "stop requested for the running build");
        out.addProperty("stopped", !launched.has("error"));
        if (launched.has("error")) out.add("error", launched.get("error"));
        out.addProperty("note", "Stop was sent through Termux. The panel reports the exit code when the build ends.");
        return out;
    }

    /** The log the running build writes to, or null. */
    public static File currentLog() {
        return currentLog;
    }

    private static void startTailer(final File log) {
        Thread thread = new Thread(() -> {
            long deadline = System.currentTimeMillis() + TIMEOUT_MS;
            long position = 0L;
            StringBuilder carry = new StringBuilder();
            try {
                while (System.currentTimeMillis() < deadline) {
                    if (!log.isFile() || log.length() <= position) {
                        if (!running) return;
                        Thread.sleep(400L);
                        continue;
                    }
                    try (RandomAccessFile raf = new RandomAccessFile(log, "r")) {
                        raf.seek(position);
                        long remaining = log.length() - position;
                        byte[] buffer = new byte[(int) Math.min(1 << 16, Math.max(1L, remaining))];
                        int read = raf.read(buffer);
                        if (read > 0) {
                            position += read;
                            carry.append(new String(buffer, 0, read, StandardCharsets.UTF_8));
                        }
                    }
                    int newline;
                    while ((newline = carry.indexOf("\n")) >= 0) {
                        String line = carry.substring(0, newline).replace("\r", "");
                        carry.delete(0, newline + 1);
                        if (handleLine(line)) return;
                    }
                }
                AgentActivityLog.add(AgentActivityLog.Kind.BUILD,
                        "build stopped being watched after 45 minutes; the log is at " + log.getPath());
            } catch (InterruptedException ignored) {
                // Leaving the process alone: the build itself keeps running in Termux.
            } catch (Exception error) {
                AgentActivityLog.add(AgentActivityLog.Kind.BUILD, "build output stopped: " + error);
            } finally {
                running = false;
                AgentActivityLog.setRunning(false);
            }
        }, "studio-build");
        thread.setDaemon(true);
        thread.start();
    }

    /** @return true when this line ends the build. */
    private static boolean handleLine(String line) {
        if (line.contains(EXIT_MARK)) {
            String code = line.substring(line.indexOf(EXIT_MARK) + EXIT_MARK.length()).trim();
            boolean ok = "0".equals(code);
            AgentActivityLog.add(AgentActivityLog.Kind.BUILD,
                    "build finished with exit code " + code + (ok ? " (succeeded)" : " (failed)"));
            running = false;
            AgentActivityLog.setRunning(false);
            return true;
        }
        if (!line.trim().isEmpty()) {
            AgentActivityLog.add(AgentActivityLog.Kind.BUILD, line);
        }
        return false;
    }
}
