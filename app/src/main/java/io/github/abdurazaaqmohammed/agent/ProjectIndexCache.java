package io.github.abdurazaaqmohammed.agent;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * The list of files in a decoded project, kept between queries.
 *
 * <p>Smali Max walks the whole project on every search. On a big project that is thousands of
 * {@code listFiles} calls per keystroke-sized query, and the walk's answer only changes when
 * something is added to or removed from the folder tree. So the list is written once to the app's
 * cache, keyed on the project path and its folder's last-modified time, and read back while that
 * time is unchanged.</p>
 *
 * <p>It caches the list of paths, not their contents: a file edited in place keeps its path, so a
 * stale list cannot serve stale text. If the cache is missing, unreadable or written by an older
 * format, the walk simply happens and the cache is rewritten. Nothing here can fail a search.</p>
 */
public final class ProjectIndexCache {

    private static final String HEADER = "studio-index-1";

    private ProjectIndexCache() {
    }

    /** Where the cache lives, set once by the app; null means the cache is not used at all. */
    private static volatile File cacheDir;

    public static void setCacheDir(File dir) {
        cacheDir = dir;
    }

    public static File cacheDir() {
        return cacheDir;
    }

    /** The file list for a project, from the cache when it is still valid, else from a walk. */
    public static List<File> files(File root, int cap) {
        List<File> walked = new ArrayList<>();
        if (root == null || !root.isDirectory()) return walked;
        File store = cacheFileFor(root);
        long stamp = root.lastModified();
        if (store != null && store.isFile()) {
            List<File> cached = read(store, root, stamp, cap);
            if (cached != null) return cached;
        }
        SmaliIndex.walk(root, walked, cap);
        if (store != null) write(store, root, stamp, walked);
        return walked;
    }

    /** The cache file for one project, or null when caching is off or the name cannot be made. */
    static File cacheFileFor(File root) {
        File dir = cacheDir;
        if (dir == null || root == null) return null;
        try {
            if (!dir.isDirectory() && !dir.mkdirs()) return null;
            String key = Integer.toHexString(root.getAbsolutePath().hashCode());
            return new File(dir, "project-" + key + ".idx");
        } catch (Throwable error) {
            return null;
        }
    }

    private static List<File> read(File store, File root, long stamp, int cap) {
        try {
            List<String> lines = Files.readAllLines(store.toPath(), StandardCharsets.UTF_8);
            if (lines.size() < 2 || !HEADER.equals(lines.get(0))) return null;
            String[] header = lines.get(1).split("\t");
            if (header.length < 2) return null;
            if (!root.getAbsolutePath().equals(header[0])) return null;
            if (!String.valueOf(stamp).equals(header[1])) return null;
            List<File> out = new ArrayList<>();
            for (int i = 2; i < lines.size() && out.size() < cap; i++) {
                String path = lines.get(i);
                if (path.isEmpty()) continue;
                File file = new File(path);
                // A path that has since been deleted must not be served from the cache.
                if (file.isFile()) out.add(file);
            }
            return out;
        } catch (Throwable error) {
            return null;
        }
    }

    private static void write(File store, File root, long stamp, List<File> files) {
        try {
            StringBuilder sb = new StringBuilder();
            sb.append(HEADER).append('\n');
            sb.append(root.getAbsolutePath()).append('\t').append(stamp).append('\n');
            for (File file : files) sb.append(file.getAbsolutePath()).append('\n');
            Files.write(store.toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException ignored) {
            // A cache that cannot be written is not a problem worth reporting to anyone.
        }
    }

    /** Drops the cache for one project, for when a caller knows the tree changed. */
    public static void invalidate(File root) {
        File store = cacheFileFor(root);
        if (store != null && store.isFile()) store.delete();
    }
}
