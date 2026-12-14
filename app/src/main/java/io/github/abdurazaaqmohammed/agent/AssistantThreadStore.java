package io.github.abdurazaaqmohammed.agent;

import android.content.Context;
import android.util.AtomicFile;
import com.google.gson.Gson;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** One local journal per source identity. No credentials, uploaded bytes or provider settings. */
final class AssistantThreadStore {
    private static final Gson GSON = new Gson();
    private static final int MAX_FILE = 2 * 1024 * 1024;
    private final File dir;

    record Target(String key, String label) {
        Target { if (key == null || key.isBlank() || key.length() > 4096) throw new IllegalArgumentException(); }
    }
    record Message(String role, String text, String providerText) {}
    record ThreadData(Target target, long updated, String draft, String context, String summary,
                      String excerpt, String lineIdentity, int sourceLine, List<String> files, List<Message> messages) {}

    AssistantThreadStore(Context context) {
        this(new File(context.getNoBackupFilesDir(), "assistant-threads-v1"));
    }

    AssistantThreadStore(File dir) {
        this.dir = dir;
    }

    ThreadData read(Target target) {
        ThreadData data = read(fileFor(target));
        return data != null && target.key().equals(data.target().key()) ? data : null;
    }

    private ThreadData read(File file) {
        if (!file.exists() || file.length() > MAX_FILE) return null;
        try {
            byte[] bytes = new AtomicFile(file).readFully();
            if (bytes.length > MAX_FILE) return null;
            ThreadData data = GSON.fromJson(new String(bytes, StandardCharsets.UTF_8), ThreadData.class);
            return data != null && data.target() != null && data.messages() != null && data.files() != null ? data : null;
        } catch (IOException | RuntimeException e) { return null; }
    }

    boolean save(ThreadData data) {
        AtomicFile file = new AtomicFile(fileFor(data.target()));
        FileOutputStream stream = null;
        try {
            byte[] bytes = GSON.toJson(data).getBytes(StandardCharsets.UTF_8);
            if (bytes.length > MAX_FILE) return false;
            stream = file.startWrite();
            stream.write(bytes);
            file.finishWrite(stream);
            return true;
        } catch (IOException | RuntimeException e) {
            if (stream != null) file.failWrite(stream);
            return false;
        }
    }

    List<Target> recent() {
        File[] files = dir.listFiles((parent, name) -> name.matches("[0-9a-f]{64}\\.json"));
        if (files == null) return List.of();
        java.util.Arrays.sort(files, Comparator.<File>comparingLong(File::lastModified).reversed());
        List<Target> result = new ArrayList<>();
        for (File file : files) {
            ThreadData data = read(file);
            if (data != null) result.add(data.target());
            if (result.size() >= 25) break;
        }
        return result;
    }

    private File fileFor(Target target) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(target.key().getBytes(StandardCharsets.UTF_8));
            StringBuilder name = new StringBuilder(69);
            for (byte b : hash) name.append(Character.forDigit((b >>> 4) & 15, 16)).append(Character.forDigit(b & 15, 16));
            return new File(dir, name.append(".json").toString());
        } catch (java.security.NoSuchAlgorithmException e) { throw new AssertionError(e); }
    }
}
