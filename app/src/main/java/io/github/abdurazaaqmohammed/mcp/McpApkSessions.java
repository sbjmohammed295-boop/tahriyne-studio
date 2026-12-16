package io.github.abdurazaaqmohammed.mcp;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * APK edit sessions for the MCP server. Opening a session copies the APK into
 * {@code <home>/mcp_workspace/<sessionId>/apk.apk}; every edit tool mutates
 * that working copy only — the source APK is never touched — and
 * {@code mp_apk_build} writes the result elsewhere (home by default).
 *
 * <p>A working copy stays with its source APK: opening the same, unchanged APK
 * again picks the earlier copy up again, so edits survive leaving the screen,
 * recreating the activity and restarting the app. The work dir records which
 * file it came from and what that file looked like in {@code source.txt} and
 * {@code source.stamp}; if the source changed on disk since, a fresh copy is
 * taken instead.
 */
public class McpApkSessions {

    private static final String SOURCE_FILE = "source.txt";
    private static final String STAMP_FILE = "source.stamp";

    public static final class Session {
        public final String id;
        public final String sourcePath;
        public final File workDir;
        public final File workApk;
        /** True when this session continues an earlier working copy of the same APK. */
        public final boolean resumed;

        Session(String id, String sourcePath, File workDir, File workApk, boolean resumed) {
            this.id = id;
            this.sourcePath = sourcePath;
            this.workDir = workDir;
            this.workApk = workApk;
            this.resumed = resumed;
        }
    }

    private final McpToolContext ctx;
    private final Map<String, Session> sessions = new LinkedHashMap<>();

    public McpApkSessions(McpToolContext ctx) {
        this.ctx = ctx;
    }

    public synchronized Session create(String sourcePath) throws McpJson.McpToolException {
        File source = new File(sourcePath);
        if (!source.isFile()) {
            throw new McpJson.McpToolException("APK not found: " + sourcePath);
        }
        for (Session open : sessions.values()) {
            if (open.sourcePath.equals(source.getPath())) {
                return open;
            }
        }
        Session adopted = adopt(source);
        if (adopted != null) {
            sessions.put(adopted.id, adopted);
            return adopted;
        }
        String id = UUID.randomUUID().toString().substring(0, 8);
        File workDir = new File(ctx.home(), "mcp_workspace/" + id);
        if (!workDir.isDirectory() && !workDir.mkdirs()) {
            throw new McpJson.McpToolException("Cannot create workspace dir " + workDir);
        }
        File workApk = new File(workDir, "apk.apk");
        try (InputStream in = new FileInputStream(source);
             FileOutputStream out = new FileOutputStream(workApk)) {
            byte[] buffer = new byte[16384];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
        } catch (IOException e) {
            throw new McpJson.McpToolException("Failed to copy APK into workspace: " + e.getMessage());
        }
        recordSource(source, workDir);
        Session session = new Session(id, source.getPath(), workDir, workApk, false);
        sessions.put(id, session);
        return session;
    }

    public synchronized Session get(String id) throws McpJson.McpToolException {
        Session session = sessions.get(id);
        if (session == null) {
            throw new McpJson.McpToolException("Unknown or closed APK session: " + id
                    + ". Open one with mp_apk_open first.");
        }
        return session;
    }

    public synchronized Map<String, Session> all() {
        return sessions;
    }

    public synchronized boolean close(String id) {
        Session session = sessions.remove(id);
        if (session == null) return false;
        deleteTree(session.workDir);
        return true;
    }

    public synchronized void closeAll() {
        for (String id : sessions.keySet().toArray(new String[0])) {
            close(id);
        }
    }

    /** An earlier working copy of this same APK, when the APK itself has not changed since. */
    private Session adopt(File source) {
        File[] dirs = new File(ctx.home(), "mcp_workspace").listFiles();
        if (dirs == null) return null;
        Arrays.sort(dirs, new Comparator<File>() {
            @Override public int compare(File a, File b) {
                return Long.compare(b.lastModified(), a.lastModified());
            }
        });
        for (File dir : dirs) {
            if (!dir.isDirectory()) continue;
            File work = new File(dir, "apk.apk");
            if (!work.isFile() || work.length() == 0) continue;
            String recorded = readText(new File(dir, SOURCE_FILE));
            if (recorded == null || !recorded.equals(source.getPath())) continue;
            if (!stampOf(source).equals(readText(new File(dir, STAMP_FILE)))) continue;
            recordSource(source, dir);
            return new Session(dir.getName(), source.getPath(), dir, work, true);
        }
        return null;
    }

    private static void recordSource(File source, File workDir) {
        writeText(new File(workDir, SOURCE_FILE), source.getPath());
        writeText(new File(workDir, STAMP_FILE), stampOf(source));
    }

    private static String stampOf(File file) {
        return file.length() + ":" + file.lastModified();
    }

    private static String readText(File file) {
        if (!file.isFile()) return null;
        try (InputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[(int) Math.min(file.length(), 4096)];
            int read = in.read(buffer);
            if (read <= 0) return null;
            return new String(buffer, 0, read, "UTF-8").trim();
        } catch (IOException e) {
            return null;
        }
    }

    private static void writeText(File file, String text) {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(text.getBytes("UTF-8"));
        } catch (IOException ignored) {
            // The working copy still works; it just will not be picked up again after a restart.
        }
    }

    private static void deleteTree(File file) {
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteTree(child);
            }
        }
        file.delete();
    }
}
