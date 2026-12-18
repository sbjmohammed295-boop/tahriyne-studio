package io.github.abdurazaaqmohammed.mcp;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The boundary around the file tools: a path that climbs out of the allowed folder, or a link that
 * points out of it, must be refused before any I/O happens.
 *
 * <p>Every case is resolved the way the tools resolve it - canonical file - so a ".." that looks
 * harmless in the string is judged by where it actually lands.</p>
 */
public class PathTraversalTest {

    private File temp(String prefix) throws Exception {
        return Files.createTempDirectory(prefix).toFile();
    }

    private McpPathPolicy policyFor(File home) {
        return new McpPathPolicy(home, "[]");
    }

    @Test
    public void aDotDotPathThatClimbsOutIsRefused() throws Exception {
        File home = temp("studio-home");
        File outside = temp("studio-outside");
        File secret = new File(outside, "secret.txt");
        Files.writeString(secret.toPath(), "private");
        McpPathPolicy policy = policyFor(home);
        try {
            File resolved = policy.resolve(home.getPath() + "/../" + outside.getName() + "/secret.txt");
            assertNotNull(resolved);
            assertFalse("a path that lands outside home must not be readable",
                    policy.canRead(resolved.getCanonicalPath()));
            assertFalse("and must not be writable", policy.canWrite(resolved.getCanonicalPath()));
        } finally {
            deleteTree(home);
            deleteTree(outside);
        }
    }

    @Test
    public void aRelativeClimbIsRefusedToo() throws Exception {
        File home = temp("studio-home");
        McpPathPolicy policy = policyFor(home);
        try {
            File resolved = policy.resolve("../../../../etc/passwd");
            assertNotNull(resolved);
            assertFalse(policy.canRead(resolved.getCanonicalPath()));
            assertFalse(policy.canWrite(resolved.getCanonicalPath()));
        } finally {
            deleteTree(home);
        }
    }

    @Test
    public void aSymlinkThatPointsOutIsJudgedByWhereItLands() throws Exception {
        File home = temp("studio-home");
        File outside = temp("studio-outside");
        File target = new File(outside, "target.txt");
        Files.writeString(target.toPath(), "private");
        McpPathPolicy policy = policyFor(home);
        try {
            Path link = new File(home, "escape").toPath();
            try {
                Files.createSymbolicLink(link, target.toPath());
            } catch (Throwable unsupported) {
                return; // a platform without symlinks cannot test this case
            }
            File resolved = policy.resolve(new File(home, "escape").getPath());
            assertFalse("a link out of home must not be readable",
                    policy.canRead(resolved.getCanonicalPath()));
        } finally {
            deleteTree(home);
            deleteTree(outside);
        }
    }

    @Test
    public void aPlainFileInsideHomeIsAllowed() throws Exception {
        File home = temp("studio-home");
        McpPathPolicy policy = policyFor(home);
        try {
            File inside = new File(home, "notes.txt");
            Files.writeString(inside.toPath(), "mine");
            String canonical = inside.getCanonicalPath();
            assertTrue("a file in the home folder is readable", policy.canRead(canonical));
            assertTrue("and writable", policy.canWrite(canonical));
        } finally {
            deleteTree(home);
        }
    }

    @Test
    public void aDenyRuleWinsOverTheHomeFolder() throws Exception {
        File home = temp("studio-home");
        File inside = new File(home, "keep-out");
        assertTrue(inside.mkdirs());
        String rules = "[{\"path\":\"" + inside.getPath().replace("\\", "\\\\") + "\",\"mode\":\"deny\"}]";
        McpPathPolicy policy = new McpPathPolicy(home, rules);
        try {
            assertFalse(policy.canRead(new File(inside, "x.txt").getCanonicalPath()));
            assertFalse(policy.canWrite(new File(inside, "x.txt").getCanonicalPath()));
        } finally {
            deleteTree(home);
        }
    }

    private static void deleteTree(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        file.delete();
    }
}
