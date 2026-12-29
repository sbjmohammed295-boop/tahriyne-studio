package io.github.abdurazaaqmohammed.linux;

import android.content.Context;
import android.os.Build;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The Linux on the phone: a one-time download of a small Alpine image and the opencode binary,
 * then a proot shell that runs opencode as a model behind Studio's chat.
 *
 * Nothing here ships in the APK. The image (3.9 MB) and opencode (127 MB, 263 MB unpacked) are
 * fetched once, checked against a pinned sha256, and kept in the app's files dir. About 275 MB
 * stays on the phone afterwards, which is why the setup screen states the size before it starts.
 */
public final class LinuxRuntime implements ProotEnv.Listener {

    /** Pinned by sha256, like the on-device models: a changed download is refused, not run. */
    private static final String ROOTFS_URL =
            "https://dl-cdn.alpinelinux.org/alpine/v3.20/releases/aarch64/alpine-minirootfs-3.20.9-aarch64.tar.gz";
    private static final long ROOTFS_BYTES = 3949657L;
    private static final String ROOTFS_SHA =
            "7e8b4adbf33b1363b90b50e614bbe7bf3d2c8863f9f1718cbc65a883b27c2f43";

    public static final String OPENCODE_VERSION = "2.7.0";
    private static final String OPENCODE_URL =
            "https://registry.npmjs.org/@opencode/cli-linux-arm64-musl/-/cli-linux-arm64-musl-"
                    + OPENCODE_VERSION + ".tgz";
    private static final long OPENCODE_BYTES = 127208946L;
    private static final String OPENCODE_SHA =
            "5c938221b3a8734a66d79f5bdc48e8e82b9eaa776f7761194a2c13399464f662";

    /**
     * The Alpine minirootfs carries musl but not libstdc++, and opencode's musl build needs
     * libstdc++.so.6 (which itself needs libgcc_s.so.1). Both come from Alpine's own packages for
     * the same release: two small .apk files, unpacked into the image at install time.
     */
    private static final String LIBSTDCXX_URL =
            "https://dl-cdn.alpinelinux.org/alpine/v3.20/main/aarch64/libstdc++-13.2.1_git20240309-r1.apk";
    private static final long LIBSTDCXX_BYTES = 885578L;
    private static final String LIBSTDCXX_SHA =
            "ee68ab3af02350f2135b6c0de393a55be88fbb20171e6182cdda6517c38b60a0";

    private static final String LIBGCC_URL =
            "https://dl-cdn.alpinelinux.org/alpine/v3.20/main/aarch64/libgcc-13.2.1_git20240309-r1.apk";
    private static final long LIBGCC_BYTES = 50808L;
    private static final String LIBGCC_SHA =
            "0d6aabf922c91c8bfc62cf625366a6669d67048c3a4fef2318a1246f152de2c0";

    /** The runtime library that proves the extra packages are in place. */
    private static final String LIBSTDCXX_FILE = "/usr/lib/libstdc++.so.6.0.32";

    /** Download plus unpack, with room to spare: the tarball and the tree exist together. */
    public static final long NEEDED_BYTES = 430L * 1024 * 1024;

    /** The free models opencode serves to its own client. "auto" lets it choose. */
    public static final String[] FREE_MODELS = {
            "auto",
            "opencode/big-pickle",
            "opencode/deepseek-v4.1-flash-free",
            "opencode/hy4-flash-free",
            "opencode/mimo-v2.6-flash-free",
            "opencode/nemotron-3.5-lightning-free",
    };

    private static final String OC_BIN = "/usr/local/lib/opencode/bin/opencode";

    /** opencode answers a plain prompt in seconds; a tool-using turn took 11 s here. */
    private static final long ASK_TIMEOUT_MS = 180_000L;

    public interface Progress {
        /** done/total in bytes for a download, or a file count for an unpack. */
        void onStep(String label, long done, long total);

        void onDone(boolean ok, String error);
    }

    private static volatile LinuxRuntime instance;

    private final Context ctx;
    private final ProotEnv env;
    private final List<ProotEnv.Listener> watchers = new CopyOnWriteArrayList<>();
    private final Object askLock = new Object();
    private volatile String lastDeath;

    private LinuxRuntime(Context c) {
        this.ctx = c.getApplicationContext();
        this.env = new ProotEnv(this.ctx);
    }

    public static LinuxRuntime get(Context c) {
        LinuxRuntime r = instance;
        if (r == null) {
            synchronized (LinuxRuntime.class) {
                r = instance;
                if (r == null) {
                    r = new LinuxRuntime(c);
                    instance = r;
                }
            }
        }
        return r;
    }

    /** proot here is arm64 only: the binaries come from Termux's aarch64 packages. */
    public static boolean supported() {
        String[] abis = Build.SUPPORTED_ABIS;
        if (abis == null) return false;
        for (String abi : abis) if (abi != null && abi.contains("arm64")) return true;
        return false;
    }

    public File rootfsDir() {
        return env.rootfsDir();
    }

    public boolean rootfsReady() {
        return env.ready();
    }

    public File opencodeBinary() {
        return new File(rootfsDir(), OC_BIN);
    }

    public boolean installed() {
        return rootfsReady() && opencodeBinary().isFile();
    }

    public long usableBytes() {
        try {
            return ctx.getFilesDir().getUsableSpace();
        } catch (Throwable t) {
            return -1;
        }
    }

    /** Human-readable one-liner for the setup screen. */
    public String statusLine() {
        if (!supported()) return "This build runs opencode on arm64 phones only; this phone reports " + Build.SUPPORTED_ABIS[0] + ".";
        if (!rootfsReady()) return "Not set up yet. Nothing has been downloaded.";
        if (!installed()) return "The Linux image is here; opencode is still missing.";
        return "Ready: Alpine image and opencode " + OPENCODE_VERSION + " on this phone.";
    }

    public void addWatcher(ProotEnv.Listener l) {
        if (l != null && !watchers.contains(l)) watchers.add(l);
    }

    public void removeWatcher(ProotEnv.Listener l) {
        watchers.remove(l);
    }

    public boolean shellAlive() {
        return env.alive();
    }

    // ---------------------------------------------------------------- install

    /** Download and unpack whatever is missing. Blocking: call it on a worker thread. */
    public void install(Progress p) {
        if (!supported()) {
            p.onDone(false, "arm64 only");
            return;
        }
        long free = usableBytes();
        if (free >= 0 && free < NEEDED_BYTES) {
            p.onDone(false, "not enough space: " + mb(NEEDED_BYTES) + " MB needed, " + mb(free) + " MB free");
            return;
        }
        File cache = ctx.getCacheDir();
        try {
            if (!rootfsReady()) {
                File tar = new File(cache, "alpine-rootfs.tar.gz");
                download(ROOTFS_URL, tar, ROOTFS_BYTES, ROOTFS_SHA, p, "Linux image (Alpine, " + mb(ROOTFS_BYTES) + " MB)");
                p.onStep("Unpacking the Linux image", 0, 0);
                final boolean[] ok = {false};
                final String[] err = {null};
                try (InputStream in = new java.io.FileInputStream(tar)) {
                    env.unpack(in, new ProotEnv.Unpack() {
                        @Override
                        public void onProgress(int pct, int files) {
                            p.onStep("Unpacking the Linux image", files, 0);
                        }

                        @Override
                        public void onDone(boolean good, String error, int files, int links, int failures) {
                            ok[0] = good;
                            err[0] = error;
                        }
                    });
                }
                tar.delete();
                if (!ok[0]) {
                    p.onDone(false, "unpack failed: " + err[0]);
                    return;
                }
            }
            if (!new File(rootfsDir(), LIBSTDCXX_FILE).isFile()) {
                File stdcxx = new File(cache, "libstdcxx.apk");
                File libgcc = new File(cache, "libgcc.apk");
                download(LIBSTDCXX_URL, stdcxx, LIBSTDCXX_BYTES, LIBSTDCXX_SHA, p,
                        "libstdc++ (opencode needs it, " + mb(LIBSTDCXX_BYTES) + " KB)");
                download(LIBGCC_URL, libgcc, LIBGCC_BYTES, LIBGCC_SHA, p,
                        "libgcc (" + mb(LIBGCC_BYTES) + " KB)");
                p.onStep("Unpacking the runtime libraries", 0, 0);
                String err = installLibs(stdcxx, libgcc);
                stdcxx.delete();
                libgcc.delete();
                if (err != null) {
                    p.onDone(false, err);
                    return;
                }
            }
            if (!opencodeBinary().isFile()) {
                File tgz = new File(cache, "opencode-" + OPENCODE_VERSION + ".tgz");
                download(OPENCODE_URL, tgz, OPENCODE_BYTES, OPENCODE_SHA, p, "opencode " + OPENCODE_VERSION + " (" + mb(OPENCODE_BYTES) + " MB)");
                p.onStep("Unpacking opencode (about 250 MB on disk, this takes a minute)", 0, 0);
                String err = unpackOpencode(tgz, p);
                tgz.delete();
                if (err != null) {
                    p.onDone(false, err);
                    return;
                }
            }
            p.onDone(true, null);
        } catch (Exception e) {
            p.onDone(false, e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    /** Unpacks the two Alpine packages and copies their usr/lib into the image. */
    private String installLibs(File stdcxxApk, File libgccApk) {
        File tmp = new File(ctx.getCacheDir(), "apk");
        ProotEnv.deleteTree(tmp);
        tmp.mkdirs();
        try {
            for (File apk : new File[]{stdcxxApk, libgccApk}) {
                File into = new File(tmp, apk.getName());
                into.mkdirs();
                try (InputStream in = new java.io.FileInputStream(apk)) {
                    java.util.zip.GZIPInputStream gz = new java.util.zip.GZIPInputStream(in, 65536);
                    TarExtractor tx = new TarExtractor(into, new AndroidFs(), 0, null);
                    tx.setContinueAcrossArchives(true);
                    tx.extract(gz);
                    gz.close();
                }
            }
            File src = new File(tmp, "libstdc++-13.2.1_git20240309-r1.apk/usr/lib");
            File srcGcc = new File(tmp, "libgcc-13.2.1_git20240309-r1.apk/usr/lib");
            File dest = new File(rootfsDir(), "usr/lib");
            dest.mkdirs();
            int copied = 0;
            for (File dir : new File[]{src, srcGcc}) {
                File[] kids = dir.listFiles();
                if (kids == null) continue;
                for (File k : kids) {
                    File target = new File(dest, k.getName());
                    if (target.exists()) target.delete();
                    if (ProotEnv.isLink(k)) {
                        try {
                            android.system.Os.symlink(android.system.Os.readlink(k.getAbsolutePath()),
                                    target.getAbsolutePath());
                        } catch (Throwable ignored) {
                        }
                    } else {
                        copy(k, target);
                    }
                    copied++;
                }
            }
            ProotEnv.deleteTree(tmp);
            if (copied == 0) return "the runtime libraries did not unpack";
            if (!new File(rootfsDir(), LIBSTDCXX_FILE).isFile()) {
                return "libstdc++ is still missing after unpacking";
            }
            return null;
        } catch (Exception e) {
            ProotEnv.deleteTree(tmp);
            return "libraries: " + e.getMessage();
        }
    }

    private static void copy(File from, File to) throws IOException {
        try (java.io.FileInputStream in = new java.io.FileInputStream(from);
             java.io.FileOutputStream out = new java.io.FileOutputStream(to)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
        try {
            android.system.Os.chmod(to.getAbsolutePath(), 0644);
        } catch (Throwable ignored) {
        }
    }

    private String unpackOpencode(File tgz, Progress p) {
        File target = new File(rootfsDir(), "/usr/local/lib/opencode");
        ProotEnv.deleteTree(target);
        target.mkdirs();
        try (InputStream in = new java.io.FileInputStream(tgz)) {
            CountingInputStream counter = new CountingInputStream(in);
            java.util.zip.GZIPInputStream gz = new java.util.zip.GZIPInputStream(counter, 65536);
            TarExtractor tx = new TarExtractor(target, new AndroidFs(), tgz.length(), (name, done, total) ->
                    p.onStep("Unpacking opencode", done, total));
            tx.setCounter(counter);
            tx.setStripPrefix("package");
            tx.extract(gz);
            gz.close();
            File bin = opencodeBinary();
            if (!bin.isFile()) return "opencode binary missing after unpack";
            try {
                android.system.Os.chmod(bin.getAbsolutePath(), 0755);
            } catch (Throwable ignored) {
            }
            File link = new File(rootfsDir(), "/usr/local/bin/opencode");
            link.getParentFile().mkdirs();
            try {
                if (ProotEnv.isLink(link)) link.delete();
                android.system.Os.symlink(OC_BIN, link.getAbsolutePath());
            } catch (Throwable ignored) {
            }
            new File(rootfsDir(), "/root/work").mkdirs();
            return null;
        } catch (Exception e) {
            return "unpack failed: " + e.getMessage();
        }
    }

    private void download(String url, File dest, long expectedSize, String expectedSha,
                          Progress p, String label) throws IOException {
        File part = new File(dest.getAbsolutePath() + ".part");
        if (part.exists()) part.delete();
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(30000);
        c.setReadTimeout(60000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "Tahriyne-Studio");
        int code = c.getResponseCode();
        if (code >= 400) throw new IOException("HTTP " + code + " from " + url);
        long total = expectedSize > 0 ? expectedSize : c.getContentLengthLong();
        MessageDigest sha;
        try {
            sha = MessageDigest.getInstance("SHA-256");
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 is unavailable on this device");
        }
        long done = 0;
        long lastReport = 0;
        try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(part)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                sha.update(buf, 0, n);
                done += n;
                long now = System.currentTimeMillis();
                if (now - lastReport > 250) {
                    lastReport = now;
                    p.onStep(label, done, total);
                }
            }
            out.flush();
            out.getFD().sync();
        }
        p.onStep(label, done, total);
        if (expectedSize > 0 && done != expectedSize) {
            part.delete();
            throw new IOException("short download: " + done + " of " + expectedSize + " bytes");
        }
        String got = hex(sha.digest());
        if (!got.equalsIgnoreCase(expectedSha)) {
            part.delete();
            throw new IOException("checksum mismatch: got " + got.substring(0, 16) + "..., expected "
                    + expectedSha.substring(0, 16) + "...");
        }
        if (dest.exists()) dest.delete();
        if (!part.renameTo(dest)) throw new IOException("could not move the download into place");
    }

    // ---------------------------------------------------------------- run

    /** Starts the proot shell if it is not running. Blocking. */
    public boolean startShell() {
        if (env.alive()) return true;
        if (!installed()) return false;
        lastDeath = null;
        boolean ok = env.start(this);
        if (!ok) env.stop();
        return ok;
    }

    public void stop() {
        env.stop();
    }

    /** Runs one shell command and returns its output. Serialized: one command at a time. */
    public String run(String command, long timeoutMs) throws IOException {
        synchronized (askLock) {
            if (!env.alive() && !startShell()) throw new IOException("the Linux shell did not start" + (lastDeath == null ? "" : ": " + lastDeath));
            return env.runCapture(command, timeoutMs);
        }
    }

    /**
     * Asks opencode and returns its answer.
     *
     * <p>The free models need no key and no account, but they are served only to opencode's own
     * client, so the real CLI runs here instead of Studio calling the Zen endpoint directly.
     */
    public String ask(String prompt, String model) throws IOException {
        StringBuilder cmd = new StringBuilder("cd /root/work && ");
        cmd.append(OC_BIN).append(" run --standalone --format json");
        if (model != null && !model.trim().isEmpty() && !"auto".equals(model.trim())) {
            cmd.append(" --model ").append(shellQuote(model.trim()));
        }
        cmd.append(' ').append(shellQuote(prompt));
        cmd.append(" < /dev/null 2>&1");
        String raw = run(cmd.toString(), ASK_TIMEOUT_MS);
        return parseAnswer(raw);
    }

    /** Reads opencode's newline-delimited JSON events: text parts out, error events as errors. */
    static String parseAnswer(String raw) throws IOException {
        if (raw == null) return "";
        StringBuilder text = new StringBuilder();
        String error = null;
        for (String line : raw.split("\n")) {
            String t = line.trim();
            if (!t.startsWith("{")) {
                if (!t.isEmpty() && error == null && t.startsWith("Error")) error = t;
                continue;
            }
            try {
                JsonObject o = JsonParser.parseString(t).getAsJsonObject();
                String type = o.has("type") ? o.get("type").getAsString() : "";
                if ("text".equals(type) && o.has("part") && o.get("part").isJsonObject()) {
                    JsonObject part = o.getAsJsonObject("part");
                    JsonElement txt = part.get("text");
                    if (txt != null && txt.isJsonPrimitive()) {
                        if (text.length() > 0) text.append('\n');
                        text.append(txt.getAsString());
                    }
                } else if ("error".equals(type) && o.has("error")) {
                    JsonElement e = o.get("error");
                    if (e.isJsonObject() && e.getAsJsonObject().has("message")) {
                        error = e.getAsJsonObject().get("message").getAsString();
                    } else {
                        error = e.toString();
                    }
                }
            } catch (Exception ignored) {
                // not one of our events; ignore the line
            }
        }
        String out = text.toString().trim();
        if (out.isEmpty()) {
            if (error != null) throw new IOException(error);
            String trimmed = raw.trim();
            if (trimmed.isEmpty()) throw new IOException("opencode printed nothing");
            throw new IOException(trimmed.length() > 400 ? trimmed.substring(trimmed.length() - 400) : trimmed);
        }
        return out;
    }

    /** Single-quotes a value for the guest shell. */
    static String shellQuote(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    /** Splits a chat message list into one prompt: opencode is a CLI, it takes a message, not a wire. */
    public static String flatten(List<String[]> messages) {
        StringBuilder system = new StringBuilder();
        StringBuilder turns = new StringBuilder();
        for (String[] m : messages) {
            String role = m[0] == null ? "" : m[0];
            String content = m[1] == null ? "" : m[1];
            if ("system".equals(role)) {
                if (system.length() > 0) system.append('\n');
                system.append(content);
            } else if ("user".equals(role)) {
                turns.append("User: ").append(content).append('\n');
            } else if ("assistant".equals(role)) {
                turns.append("Assistant: ").append(content).append('\n');
            } else if ("tool".equals(role)) {
                turns.append("Tool result: ").append(content).append('\n');
            }
        }
        StringBuilder out = new StringBuilder();
        if (system.length() > 0) out.append(system).append("\n\n");
        if (turns.length() > 0) {
            out.append("Conversation so far:\n").append(turns).append('\n');
            out.append("Answer the last user message. Reply with the answer only, no preamble.");
        } else {
            out.append("Say hello in one short line.");
        }
        return out.toString();
    }

    public List<String> models() {
        List<String> out = new ArrayList<>();
        for (String m : FREE_MODELS) out.add(m);
        return out;
    }

    static String mb(long bytes) {
        return String.format(Locale.US, "%.0f", bytes / (1024.0 * 1024.0));
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format(Locale.US, "%02x", x));
        return sb.toString();
    }

    // ---------------------------------------------------------------- ProotEnv.Listener

    @Override
    public void onOutput(String text) {
        for (ProotEnv.Listener l : watchers) {
            try {
                l.onOutput(text);
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    public void onExit(int code) {
        for (ProotEnv.Listener l : watchers) {
            try {
                l.onExit(code);
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    public void onDead(String reason) {
        lastDeath = reason;
        for (ProotEnv.Listener l : watchers) {
            try {
                l.onDead(reason);
            } catch (Throwable ignored) {
            }
        }
    }
}
