package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.List;

/**
 * The project file-list cache: it answers the same as a walk, it notices when the tree changes, and
 * it can never fail a search.
 */
public class ProjectIndexCacheTest {

    @Test
    public void theCachedListMatchesTheWalk() throws Exception {
        File project = Files.createTempDirectory("index-project").toFile();
        File cache = Files.createTempDirectory("index-cache").toFile();
        try {
            File smali = new File(project, "smali/com/example");
            assertTrue(smali.mkdirs());
            Files.writeString(new File(smali, "Main.smali").toPath(), ".class public Lcom/example/Main;\n");
            Files.writeString(new File(project, "AndroidManifest.xml").toPath(), "<manifest/>");

            ProjectIndexCache.setCacheDir(cache);
            List<File> first = ProjectIndexCache.files(project, 20000);
            List<File> second = ProjectIndexCache.files(project, 20000);
            assertEquals(first.size(), second.size());
            assertTrue("both files are in the list", first.size() == 2);
            assertTrue("a cache file was written", cache.listFiles() != null && cache.listFiles().length > 0);
        } finally {
            ProjectIndexCache.setCacheDir(null);
            deleteTree(project);
            deleteTree(cache);
        }
    }

    @Test
    public void aNewFileShowsUpBecauseTheFolderStampChanged() throws Exception {
        File project = Files.createTempDirectory("index-project").toFile();
        File cache = Files.createTempDirectory("index-cache").toFile();
        try {
            File first = new File(project, "one.smali");
            Files.writeString(first.toPath(), ".class public La;\n");
            ProjectIndexCache.setCacheDir(cache);
            assertEquals(1, ProjectIndexCache.files(project, 20000).size());

            File second = new File(project, "two.smali");
            Files.writeString(second.toPath(), ".class public Lb;\n");
            // A folder's timestamp has one-second resolution on some systems; make the change visible.
            project.setLastModified(System.currentTimeMillis() + 2000L);
            assertEquals("the new file is found", 2, ProjectIndexCache.files(project, 20000).size());
        } finally {
            ProjectIndexCache.setCacheDir(null);
            deleteTree(project);
            deleteTree(cache);
        }
    }

    @Test
    public void aDeletedFileIsNotServedFromTheCache() throws Exception {
        File project = Files.createTempDirectory("index-project").toFile();
        File cache = Files.createTempDirectory("index-cache").toFile();
        try {
            File only = new File(project, "only.smali");
            Files.writeString(only.toPath(), ".class public La;\n");
            ProjectIndexCache.setCacheDir(cache);
            assertEquals(1, ProjectIndexCache.files(project, 20000).size());
            assertTrue(only.delete());
            assertEquals("a path that no longer exists is dropped", 0,
                    ProjectIndexCache.files(project, 20000).size());
        } finally {
            ProjectIndexCache.setCacheDir(null);
            deleteTree(project);
            deleteTree(cache);
        }
    }

    @Test
    public void withNoCacheFolderItStillAnswers() throws Exception {
        File project = Files.createTempDirectory("index-project").toFile();
        try {
            Files.writeString(new File(project, "a.smali").toPath(), ".class public La;\n");
            ProjectIndexCache.setCacheDir(null);
            assertEquals(1, ProjectIndexCache.files(project, 20000).size());
        } finally {
            deleteTree(project);
        }
    }

    @Test
    public void aMissingFolderIsAnEmptyListNotACrash() {
        ProjectIndexCache.setCacheDir(null);
        assertNotNull(ProjectIndexCache.files(new File("/definitely-not-here-3f9a"), 100));
        assertEquals(0, ProjectIndexCache.files(new File("/definitely-not-here-3f9a"), 100).size());
        assertEquals(0, ProjectIndexCache.files(null, 100).size());
    }

    @Test
    public void theCapIsRespected() throws Exception {
        File project = Files.createTempDirectory("index-project").toFile();
        try {
            for (int i = 0; i < 20; i++) {
                Files.writeString(new File(project, "f" + i + ".smali").toPath(), ".class public La;\n");
            }
            ProjectIndexCache.setCacheDir(null);
            assertEquals(5, ProjectIndexCache.files(project, 5).size());
        } finally {
            deleteTree(project);
        }
    }

    private static void deleteTree(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        file.delete();
    }
}
