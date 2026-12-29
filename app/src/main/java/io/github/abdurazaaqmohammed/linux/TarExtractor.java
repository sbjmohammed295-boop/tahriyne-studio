package io.github.abdurazaaqmohammed.linux;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.IOException;

/**
 * Minimal tar reader: regular files, directories, symlinks, hardlinks,
 * GNU long names and pax headers. Enough for a Debian rootfs tarball.
 */
public class TarExtractor {

    public interface Progress {
        /** @param done bytes of the compressed stream consumed, total compressed size */
        void onEntry(String name, long done, long total);
    }

    private static final int BLOCK = 512;

    private final File root;
    private final Fs fs;
    private final Progress progress;
    private final long total;
    private CountingInputStream counter;
    private int files;
    private int links;
    private int failures;
    private final java.util.List<String[]> retryLinks = new java.util.ArrayList<>();
    private final java.util.List<String> failedNames = new java.util.ArrayList<>();

    /**
     * Keep reading after a zero-block archive end. An Alpine .apk is several gzip'd tars in a row
     * (signature, control, data) and decompresses to one continuous stream; without this the
     * reader stops at the end of the first tar and the files are never reached.
     */
    private boolean continueAcrossArchives;

    public void setContinueAcrossArchives(boolean keepGoing) {
        this.continueAcrossArchives = keepGoing;
    }

    /** Leading path component to drop, e.g. "package" for an npm tarball. */
    private String stripPrefix;

    public void setStripPrefix(String prefix) {
        this.stripPrefix = prefix == null || prefix.isEmpty() ? null : prefix;
    }

    /** clean(), then the optional strip. Empty means "do not extract this entry". */
    private String targetName(String raw) {
        String n = clean(raw);
        if (stripPrefix == null || n.isEmpty()) return n;
        if (n.equals(stripPrefix)) return "";
        if (!n.startsWith(stripPrefix + "/")) return "";
        return n.substring(stripPrefix.length() + 1);
    }

    public TarExtractor(File root, Fs fs, long compressedTotal, Progress progress) {
        this.root = root;
        this.fs = fs;
        this.total = compressedTotal;
        this.progress = progress;
    }

    public int files() {
        return files;
    }

    public int links() {
        return links;
    }

    public int failures() {
        return failures;
    }

    /** Names (and reasons) of entries that could not be created, for the self-test. */
    public java.util.List<String> failedNames() {
        return failedNames;
    }

    public void setCounter(CountingInputStream c) {
        this.counter = c;
    }

    /** @param in decompressed tar stream */
    public void extract(InputStream in) throws IOException {
        byte[] header = new byte[BLOCK];
        String longName = null;
        String longLink = null;
        String paxPath = null;
        String paxLink = null;

        while (true) {
            int n = readFully(in, header, BLOCK);
            if (n == 0) break;
            if (n < BLOCK) throw new IOException("tar header مقطوع");
            if (isZero(header)) {
                if (continueAcrossArchives) {
                    // one tar ended; the next one starts after its padding
                    continue;
                }
                // end of archive (a second zero block ends it; ignore the rest)
                int n2 = readFully(in, header, BLOCK);
                if (n2 < BLOCK || isZero(header)) break;
            }

            String name = str(header, 0, 100);
            int mode = (int) oct(header, 100, 8);
            long size = oct(header, 124, 12);
            char type = (char) header[156];
            String linkName = str(header, 157, 100);
            long mtime = oct(header, 136, 12);
            String magic = str(header, 257, 6);

            if (magic.startsWith("ustar")) {
                String prefix = str(header, 345, 155);
                if (!prefix.isEmpty()) name = prefix + "/" + name;
            }

            if (type == 'L') {                     // GNU long name
                longName = readString(in, size);
                continue;
            }
            if (type == 'K') {                     // GNU long link name
                longLink = readString(in, size);
                continue;
            }
            if (type == 'x' || type == 'X') {      // pax extended header
                String pax = readString(in, size);
                String p = paxValue(pax, "path");
                if (p != null) paxPath = p;
                String l = paxValue(pax, "linkpath");
                if (l != null) paxLink = l;
                continue;
            }
            if (type == 'g') {                     // pax global header
                skipFully(in, padded(size));
                continue;
            }

            if (longName != null) { name = longName; longName = null; }
            if (paxPath != null) { name = paxPath; paxPath = null; }
            if (longLink != null) { linkName = longLink; longLink = null; }
            if (paxLink != null) { linkName = paxLink; paxLink = null; }

            name = targetName(name);
            if (name.isEmpty()) {
                skipFully(in, padded(size));
                continue;
            }

            File target = new File(root, name);
            String abs = target.getAbsolutePath();

            try {
                switch (type) {
                    case '5': { // directory
                        if (!target.isDirectory() && !target.mkdirs() && !target.isDirectory()) {
                            throw new IOException("mkdir فشل");
                        }
                        safeChmod(abs, mode);
                        break;
                    }
                    case '2': { // symlink
                        File parent = target.getParentFile();
                        if (parent != null) parent.mkdirs();
                        // delete() is unlink(): it also removes a dangling symlink, which exists()
                        // would not see, and that is the usual cause of EEXIST here
                        try {
                            target.delete();
                        } catch (Throwable ignored) {
                        }
                        try {
                            fs.symlink(linkName, abs);
                            links++;
                        } catch (Exception e) {
                            retryLinks.add(new String[]{linkName, abs, name});
                        }
                        break;
                    }
                    case '1': { // hardlink
                        File parent = target.getParentFile();
                        if (parent != null) parent.mkdirs();
                        File existing = new File(root, targetName(linkName));
                        if (target.exists()) target.delete();
                        if (existing.exists()) {
                            fs.link(existing.getAbsolutePath(), abs);
                        } else {
                            // target not extracted yet: copy what we can, otherwise skip
                            failures++;
                        }
                        links++;
                        break;
                    }
                    case '0':
                    case '7':
                    case 0: { // regular file
                        File parent = target.getParentFile();
                        if (parent != null) parent.mkdirs();
                        writeFile(in, target, size);
                        safeChmod(abs, mode);
                        if (mtime > 0) {
                            try {
                                fs.setMtime(abs, mtime * 1000L);
                            } catch (Throwable ignored) {
                            }
                        }
                        files++;
                        break;
                    }
                    default: { // fifo, device, etc: no meaning inside proot
                        skipFully(in, padded(size));
                        break;
                    }
                }
            } catch (Exception e) {
                failures++;
                // the payload still has to be consumed for regular files
                if (type == '0' || type == '7' || type == 0) skipFully(in, padded(size));
            }

            if (progress != null && (files + links) % 20 == 0) {
                progress.onEntry(name, counter == null ? 0 : counter.count(), total);
            }
        }
        for (String[] r : retryLinks) {
            try {
                File t = new File(r[1]);
                if (t.exists()) t.delete();
                fs.symlink(r[0], r[1]);
                links++;
            } catch (Exception e) {
                failures++;
                if (failedNames.size() < 20) failedNames.add(r[2] + ": " + e.getMessage());
            }
        }
        if (progress != null) progress.onEntry("", counter == null ? 0 : counter.count(), total);
    }

    private void safeChmod(String path, int mode) {
        try {
            fs.chmod(path, mode & 07777);
        } catch (Throwable ignored) {
        }
    }

    private void writeFile(InputStream in, File target, long size) throws IOException {
        FileOutputStream out = new FileOutputStream(target);
        try {
            byte[] buf = new byte[16384];
            long left = size;
            while (left > 0) {
                int want = (int) Math.min(buf.length, left);
                int n = in.read(buf, 0, want);
                if (n < 0) throw new IOException("ملف مقطوع: " + target.getName());
                out.write(buf, 0, n);
                left -= n;
            }
        } finally {
            out.close();
        }
        skipFully(in, padded(size) - size);
    }

    private String readString(InputStream in, long size) throws IOException {
        byte[] b = new byte[(int) size];
        int n = readFully(in, b, b.length);
        skipFully(in, padded(size) - size);
        return new String(b, 0, Math.max(0, n), "UTF-8");
    }

    private static String paxValue(String pax, String key) {
        // "12 path=/x/y\n"
        String[] lines = pax.split("\n");
        for (String line : lines) {
            int sp = line.indexOf(' ');
            if (sp < 0) continue;
            String kv = line.substring(sp + 1);
            if (kv.startsWith(key + "=")) return kv.substring(key.length() + 1);
        }
        return null;
    }

    private static String clean(String name) {
        String n = name;
        while (n.startsWith("./")) n = n.substring(2);
        if (n.startsWith("/")) n = n.substring(1);
        if (n.equals(".") || n.contains("..")) return "";
        return n;
    }

    private static long padded(long size) {
        long rem = size % BLOCK;
        return rem == 0 ? size : size + (BLOCK - rem);
    }

    private static String str(byte[] b, int off, int len) {
        int end = off;
        while (end < off + len && b[end] != 0) end++;
        return new String(b, off, end - off).trim();
    }

    private static long oct(byte[] b, int off, int len) {
        long v = 0;
        boolean any = false;
        for (int i = off; i < off + len; i++) {
            byte c = b[i];
            if (c == 0 || c == ' ') {
                if (any) break;
                continue;
            }
            if (c < '0' || c > '7') break;
            v = (v << 3) + (c - '0');
            any = true;
        }
        return v;
    }

    private static boolean isZero(byte[] b) {
        for (byte x : b) if (x != 0) return false;
        return true;
    }

    private static int readFully(InputStream in, byte[] buf, int len) throws IOException {
        int off = 0;
        while (off < len) {
            int n = in.read(buf, off, len - off);
            if (n < 0) break;
            off += n;
        }
        return off;
    }

    private static void skipFully(InputStream in, long n) throws IOException {
        long left = n;
        while (left > 0) {
            long s = in.skip(left);
            if (s <= 0) {
                if (in.read() < 0) return;
                left--;
            } else {
                left -= s;
            }
        }
    }
}
