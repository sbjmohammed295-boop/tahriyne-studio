package io.github.abdurazaaqmohammed.agent;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One supported, harmless edit of a project he opened: the value of an existing string resource.
 *
 * <p>The model supplies no path, no file name, no line and no code. It names the resource key and
 * the new text, and the app finds the file, reads the current value itself, builds the before and
 * after, and records that exact change at the moment it asks. Nothing the model says about the
 * preview is trusted: the preview is the app's own read of the file.</p>
 */
public final class ProjectEditProposal {

    /** The only edit kind that exists today. Adding another means adding a validated branch here. */
    public static final String STRING_RESOURCE = "STRING_RESOURCE";

    private static final Pattern KEY = Pattern.compile("[a-z][a-z0-9_]{0,63}");
    private static final int MAX_VALUE = 200;

    public final String key;
    public final String newValue;
    public final String fileRel;
    public final String before;
    public final String after;
    public final String expectedSha256;

    private ProjectEditProposal(String key, String newValue, String fileRel, String before, String after,
                                String expectedSha256) {
        this.key = key;
        this.newValue = newValue;
        this.fileRel = fileRel;
        this.before = before;
        this.after = after;
        this.expectedSha256 = expectedSha256;
    }

    /** The one line he sees, built from the file the app read, not from the model's words. */
    public String preview() {
        return fileRel + ": " + key + " = \"" + oldValue() + "\" -> \"" + newValue + "\"";
    }

    public String oldValue() {
        Matcher matcher = stringEntry(key).matcher(before);
        return matcher.find() ? matcher.group(1) : "";
    }

    /** Reads a typed proposal out of the model's reply, or null when the reply is not one. */
    public static JsonObject parse(String reply) {
        if (reply == null || reply.length() > 800) return null;
        String json = reply.strip();
        if (!json.startsWith("{")) return null;
        try {
            JsonObject item = JsonParser.parseString(json).getAsJsonObject();
            if (!item.has("studio_project_edit") || !item.get("studio_project_edit").isJsonPrimitive()) return null;
            if (!STRING_RESOURCE.equals(item.get("studio_project_edit").getAsString())) return null;
            if (!item.has("key") || !item.get("key").isJsonPrimitive()) return null;
            if (!item.has("value") || !item.get("value").isJsonPrimitive()) return null;
            return item;
        } catch (RuntimeException notJson) {
            return null;
        }
    }

    /**
     * The change, derived from the project as it is on disk now, or a reason it cannot be made.
     * Every refusal here is a fact about the project, not a guess about intent.
     */
    public static Result derive(File projectDir, JsonObject proposal) {
        if (projectDir == null || !projectDir.isDirectory()) return Result.refused("no project is open");
        String key = proposal.get("key").getAsString();
        String value = proposal.get("value").getAsString();
        if (!KEY.matcher(key).matches()) return Result.refused("that resource name is not a string resource name");
        if (value.isBlank() || value.length() > MAX_VALUE) return Result.refused("that value is empty or too long");
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (Character.isISOControl(ch) || Character.getType(ch) == Character.FORMAT) {
                return Result.refused("that value contains a control character");
            }
        }
        File strings = new File(projectDir, "res/values/strings.xml");
        if (!strings.isFile()) return Result.refused("this project has no res/values/strings.xml");
        String before;
        try {
            if (strings.length() > 512 * 1024) return Result.refused("strings.xml is too large to change safely");
            before = Files.readString(strings.toPath(), StandardCharsets.UTF_8);
        } catch (Exception unreadable) {
            return Result.refused("strings.xml could not be read");
        }
        Matcher matcher = stringEntry(key).matcher(before);
        if (!matcher.find()) return Result.refused("no string resource named " + key + " in this project");
        String oldValue = matcher.group(1);
        int start = matcher.start();
        int end = matcher.end();
        if (oldValue.equals(value)) return Result.refused("the resource already has that value");
        if (matcher.find()) return Result.refused(key + " appears more than once, so the change would be ambiguous");
        String after = before.substring(0, start)
                + "<string name=\"" + key + "\">" + escape(value) + "</string>"
                + before.substring(end);
        try {
            return Result.ok(new ProjectEditProposal(key, value, "res/values/strings.xml", before, after,
                    sha256(before)));
        } catch (Exception cannotHash) {
            return Result.refused("the file could not be fingerprinted");
        }
    }

    /** Re-checks the file on disk before applying: the project may have changed since the preview. */
    public String currentFileSha256(File projectDir) throws Exception {
        File file = new File(projectDir, fileRel);
        if (!file.isFile()) return "";
        return sha256(Files.readString(file.toPath(), StandardCharsets.UTF_8));
    }

    public static final class Result {
        public final ProjectEditProposal change;
        public final String refusal;

        private Result(ProjectEditProposal change, String refusal) {
            this.change = change;
            this.refusal = refusal;
        }

        static Result ok(ProjectEditProposal change) {
            return new Result(change, null);
        }

        static Result refused(String why) {
            return new Result(null, why);
        }

        public boolean accepted() {
            return change != null;
        }
    }

    private static Pattern stringEntry(String key) {
        return Pattern.compile("<string\\s+name=\"" + Pattern.quote(key) + "\"\\s*>([^<]*)</string>");
    }

    private static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String sha256(String text) throws Exception {
        StringBuilder hex = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))) {
            hex.append(String.format("%02x", b));
        }
        return hex.toString();
    }
}
