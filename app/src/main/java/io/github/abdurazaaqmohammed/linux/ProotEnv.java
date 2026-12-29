package io.github.abdurazaaqmohammed.linux;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Runs a Linux rootfs inside the app through proot, and talks to it over pipes.
 *
 * Adapted from the layer proven on the user's phone in MedShell 0.1.4/0.1.5. The hard-won facts
 * are kept exactly as they were found:
 *
 * <ul>
 *   <li>The app must target SDK 28. Android 10+ refuses execve() of files in an app data dir for
 *       apps targeting 29+.</li>
 *   <li>proot needs its own static loader: Termux's proot looks for it at a Termux path that does
 *       not exist here, and then every exec fails with "No such file or directory" on a perfectly
 *       good rootfs. It ships as lib/arm64-v8a/libprootloader.so and PROOT_LOADER points at it.</li>
 *   <li>The merged-usr directories are bound, so the guest does not depend on symlinks surviving
 *       extraction.</li>
 *   <li>extractNativeLibs is on, so the native library dir holds real executable files.</li>
 * </ul>
 *
 * There is no pty (Java cannot open /dev/ptmx without the NDK), so full-screen programs and
 * Ctrl-C do not work; the escape hatch is restarting the shell.
 */
public final class ProotEnv {

    public interface Listener {
        void onOutput(String text);

        void onExit(int code);

        void onDead(String reason);
    }

    public interface Unpack {
        void onProgress(int pct, int files);

        void onDone(boolean ok, String error, int files, int links, int failures);
    }

    /** The sentinel a finished command prints, so the reader knows where one command ends. */
    private static final String EXIT_TAG = "\u0001EXIT:";

    private final Context ctx;
    private Process proc;
    private OutputStream stdin;
    private Thread reader;
    private volatile Listener listener;
    private volatile boolean alive;
    private volatile boolean busy;
    private final StringBuilder buffer = new StringBuilder();

    public ProotEnv(Context c) {
        this.ctx = c.getApplicationContext();
    }

    public File rootfsDir() {
        return new File(ctx.getFilesDir(), "linux");
    }

    public boolean ready() {
        return new File(rootfsDir(), ".ready").exists();
    }

    public String nativeLibDir() {
        return ctx.getApplicationInfo().nativeLibraryDir;
    }

    /** Extracts a gzip'd tar rootfs into filesDir/linux and marks it ready. Blocking. */
    public void unpack(InputStream compressed, Unpack cb) {
        File root = rootfsDir();
        deleteTree(root);
        root.mkdirs();
        try {
            CountingInputStream counter = new CountingInputStream(compressed);
            java.util.zip.GZIPInputStream gz = new java.util.zip.GZIPInputStream(counter, 65536);
            final int[] seen = {0};
            TarExtractor tx = new TarExtractor(root, new AndroidFs(), 0, (name, done, total) -> {
                if (name == null || name.isEmpty()) return;
                seen[0]++;
                if (seen[0] % 20 == 0) cb.onProgress(0, seen[0]);
            });
            tx.setCounter(counter);
            tx.extract(gz);
            gz.close();
            new File(root, "etc").mkdirs();
            write(new File(root, "etc/resolv.conf"), "nameserver 1.1.1.1\nnameserver 8.8.8.8\n");
            new File(root, "root").mkdirs();
            new File(root, "root/work").mkdirs();
            new File(root, "tmp").mkdirs();
            repair(root);
            if (!presentInGuest(root, shellGuestPath(root))) {
                cb.onDone(false, "no shell in the extracted image", tx.files(), tx.links(), tx.failures());
                return;
            }
            write(new File(root, ".ready"), "1\n");
            cb.onDone(true, null, tx.files(), tx.links(), tx.failures());
        } catch (Throwable t) {
            cb.onDone(false, t.getClass().getSimpleName() + ": " + t.getMessage(), 0, 0, 0);
        }
    }

    /** The shell this image actually has: Alpine ships /bin/sh (busybox), not bash. */
    public static String shellGuestPath(File root) {
        String[] candidates = {"/usr/bin/bash", "/bin/bash", "/bin/sh"};
        for (String c : candidates) {
            if (presentInGuest(root, c)) return c;
        }
        return "/bin/sh";
    }

    /**
     * Existence inside the guest, where a symlink like Alpine's /bin/sh -> /bin/busybox is absolute
     * and resolves against the guest root, not against the host running this code.
     */
    public static boolean presentInGuest(File root, String guestPath) {
        File f = new File(root, guestPath);
        if (f.isFile()) return true;
        if (!isLink(f)) return false;
        String target;
        try {
            target = android.system.Os.readlink(f.getAbsolutePath());
        } catch (Throwable t) {
            return true;
        }
        if (!target.startsWith("/")) return true;
        return presentInGuest(root, target);
    }

    /** Recreates the merged-usr links and the ELF loader link if extraction missed them. */
    public static void repair(File root) {
        String[][] links = {{"bin", "usr/bin"}, {"sbin", "usr/sbin"}, {"lib", "usr/lib"}, {"lib64", "usr/lib64"}};
        for (String[] l : links) {
            File link = new File(root, l[0]);
            File target = new File(root, l[1]);
            if (!target.isDirectory()) continue;
            if (isLink(link)) {
                if (!link.exists()) link.delete();
                else continue;
            } else if (link.isDirectory()) {
                continue;
            }
            try {
                android.system.Os.symlink(l[1], link.getAbsolutePath());
            } catch (Throwable ignored) {
            }
        }
        File loader = new File(root, "usr/lib/ld-linux-aarch64.so.1");
        File real = new File(root, "usr/lib/aarch64-linux-gnu/ld-linux-aarch64.so.1");
        if (!loader.exists() && real.exists()) {
            try {
                if (isLink(loader)) loader.delete();
                android.system.Os.symlink("aarch64-linux-gnu/ld-linux-aarch64.so.1", loader.getAbsolutePath());
            } catch (Throwable ignored) {
            }
        }
    }

    static boolean isLink(File f) {
        try {
            return (android.system.Os.lstat(f.getAbsolutePath()).st_mode & android.system.OsConstants.S_IFMT)
                    == android.system.OsConstants.S_IFLNK;
        } catch (Throwable t) {
            return false;
        }
    }

    public List<String> argv(String shell) {
        List<String> cmd = new ArrayList<>();
        cmd.add(new File(nativeLibDir(), "libproot.so").getAbsolutePath());
        cmd.add("--link2symlink");
        cmd.add("-0");
        cmd.add("--kill-on-exit");
        cmd.add("-r");
        String root;
        try {
            root = rootfsDir().getCanonicalPath();
        } catch (Throwable t) {
            root = rootfsDir().getAbsolutePath();
        }
        cmd.add(root);
        cmd.add("-b");
        cmd.add("/dev");
        cmd.add("-b");
        cmd.add("/proc");
        cmd.add("-b");
        cmd.add("/sys");
        // Debian's /bin, /sbin, /lib are symlinks into usr/, so binding the real directories over
        // them makes the guest independent of those symlinks. Alpine keeps real directories there
        // with busybox in /bin, and binding usr/bin over /bin would hide it - so only bind where
        // the guest path really is a merged-usr link (or missing).
        String[][] merged = {{"usr/bin", "/bin"}, {"usr/sbin", "/sbin"}, {"usr/lib", "/lib"}, {"usr/lib64", "/lib64"}};
        for (String[] m : merged) {
            File real = new File(rootfsDir(), m[0]);
            File guest = new File(rootfsDir(), m[1].substring(1));
            boolean mergedUsr = isLink(guest) || !guest.exists();
            if (real.isDirectory() && mergedUsr) {
                cmd.add("-b");
                cmd.add(real.getAbsolutePath() + ":" + m[1]);
            }
        }
        cmd.add("-w");
        cmd.add("/root");
        cmd.add(shell);
        return cmd;
    }

    /** Blocking, waits for the process: call it off the UI thread. */
    public synchronized boolean start(Listener l) {
        listener = l;
        if (alive) return true;
        if (!ready()) {
            if (l != null) l.onDead("rootfs not unpacked");
            return false;
        }
        repair(rootfsDir());
        String shell = shellGuestPath(rootfsDir());
        try {
            ProcessBuilder pb = new ProcessBuilder(argv(shell));
            pb.directory(rootfsDir());
            pb.redirectErrorStream(true);
            pb.environment().put("LD_LIBRARY_PATH", nativeLibDir());
            pb.environment().put("PROOT_TMP_DIR", ctx.getCacheDir().getAbsolutePath());
            pb.environment().put("PROOT_NO_SECCOMP", "1");
            pb.environment().put("PROOT_LOADER", nativeLibDir() + "/libprootloader.so");
            pb.environment().put("HOME", "/root");
            pb.environment().put("PATH", "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin");
            pb.environment().put("TERM", "xterm-256color");
            pb.environment().put("LANG", "C.UTF-8");
            Process p = pb.start();
            boolean survived = !p.waitFor(2500, TimeUnit.MILLISECONDS);
            if (survived) {
                proc = p;
                stdin = p.getOutputStream();
                alive = true;
                busy = false;
                reader = new Thread(this::pump, "proot-shell");
                reader.setDaemon(true);
                reader.start();
                return true;
            }
            String out = readAvailable(p);
            p.destroy();
            if (l != null) l.onOutput("$ " + shell + "\n" + out + "\n");
            if (l != null) l.onDead("proot could not start a shell: " + out);
        } catch (Throwable t) {
            if (l != null) l.onOutput("$ " + shell + "\n" + t + "\n");
            if (l != null) l.onDead("proot could not start a shell: " + t);
        }
        return false;
    }

    static String readAvailable(Process p) {
        try {
            InputStream in = p.getInputStream();
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[4096];
            int n;
            while (in.available() > 0 && (n = in.read(b, 0, Math.min(b.length, in.available()))) > 0) bos.write(b, 0, n);
            return stripAnsi(new String(bos.toByteArray(), "UTF-8")).trim();
        } catch (Throwable t) {
            return "";
        }
    }

    public synchronized void exec(String command) throws IOException {
        if (!alive || stdin == null) throw new IOException("shell not running");
        busy = true;
        stdin.write((command + "\nprintf '\\001EXIT:%d\\001\\n' \"$?\"\n").getBytes("UTF-8"));
        stdin.flush();
    }

    /**
     * Runs one command and waits for its exit sentinel. One command at a time: proot's shell is a
     * single pipe, so a second caller would interleave its output with the first.
     *
     * @return everything the command printed
     * @throws IOException on timeout or a dead shell; the shell is restarted by the caller
     */
    public synchronized String runCapture(String command, long timeoutMs) throws IOException {
        if (!alive || stdin == null) throw new IOException("shell not running");
        final StringBuilder out = new StringBuilder();
        final CountDownLatch done = new CountDownLatch(1);
        final int[] code = {Integer.MIN_VALUE};
        Listener previous = listener;
        listener = new Listener() {
            @Override
            public void onOutput(String text) {
                out.append(text);
                if (previous != null) previous.onOutput(text);
            }

            @Override
            public void onExit(int c) {
                code[0] = c;
                done.countDown();
                if (previous != null) previous.onExit(c);
            }

            @Override
            public void onDead(String reason) {
                done.countDown();
                if (previous != null) previous.onDead(reason);
            }
        };
        try {
            exec(command);
            boolean finished;
            try {
                finished = done.await(timeoutMs, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("interrupted");
            }
            if (!finished) {
                stop();
                throw new IOException("timed out after " + (timeoutMs / 1000) + "s; the shell was restarted");
            }
            if (code[0] != Integer.MIN_VALUE) lastExit = code[0];
            return out.toString();
        } finally {
            listener = previous;
        }
    }

    private volatile int lastExit = -1;

    /** The exit code of the last runCapture, or -1 when it did not report one. */
    public int lastExit() {
        return lastExit;
    }

    public synchronized void stop() {
        alive = false;
        busy = false;
        try {
            if (stdin != null) stdin.close();
        } catch (Throwable ignored) {
        }
        try {
            if (proc != null) proc.destroy();
        } catch (Throwable ignored) {
        }
        proc = null;
        stdin = null;
    }

    public boolean alive() {
        return alive;
    }

    public boolean busy() {
        return busy;
    }

    public String buffer() {
        return buffer.toString();
    }

    private void pump() {
        StringBuilder pending = new StringBuilder();
        Reader r = null;
        try {
            r = new InputStreamReader(proc.getInputStream(), "UTF-8");
            char[] buf = new char[8192];
            while (alive) {
                int n = r.read(buf);
                if (n < 0) break;
                pending.append(buf, 0, n);
                drain(pending);
            }
        } catch (Throwable ignored) {
        } finally {
            alive = false;
            busy = false;
            if (listener != null) listener.onDead("shell closed");
        }
    }

    private void drain(StringBuilder pending) {
        while (true) {
            int idx = pending.indexOf(EXIT_TAG);
            if (idx < 0) {
                if (pending.indexOf("\u0001") < 0 && pending.length() > 0) {
                    emit(pending.toString());
                    pending.setLength(0);
                }
                return;
            }
            int end = pending.indexOf("\u0001", idx + EXIT_TAG.length());
            if (end < 0) {
                if (idx > 0) {
                    emit(pending.substring(0, idx));
                    pending.delete(0, idx);
                }
                return;
            }
            if (idx > 0) emit(pending.substring(0, idx));
            String num = pending.substring(idx + EXIT_TAG.length(), end).trim();
            pending.delete(0, end + 1);
            int code;
            try {
                code = Integer.parseInt(num);
            } catch (Throwable t) {
                code = -1;
            }
            busy = false;
            if (listener != null) listener.onExit(code);
        }
    }

    private void emit(String text) {
        if (text.isEmpty()) return;
        String clean = stripAnsi(text);
        if (clean.isEmpty()) return;
        buffer.append(clean);
        if (buffer.length() > 400000) buffer.delete(0, buffer.length() - 400000);
        if (listener != null) listener.onOutput(clean);
    }

    public static String stripAnsi(String s) {
        return s.replaceAll("\u001B\\[[0-9;?]*[ -/]*[@-~]", "")
                .replaceAll("\u001B\\][^\u0007]*\u0007", "")
                .replace("\r", "");
    }

    private void write(File f, String content) {
        try {
            File p = f.getParentFile();
            if (p != null) p.mkdirs();
            FileOutputStream o = new FileOutputStream(f);
            o.write(content.getBytes("UTF-8"));
            o.close();
        } catch (Throwable ignored) {
        }
    }

    public static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        f.delete();
    }
}
