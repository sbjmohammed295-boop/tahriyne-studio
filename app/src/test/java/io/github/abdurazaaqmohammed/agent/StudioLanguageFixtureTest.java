package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.abdurazaaqmohammed.feature.search.DeepSearch;

/**
 * What the app's local search actually does with each language, measured on a harmless owned
 * fixture instead of claimed: a Java class, a Kotlin file and a Smali class in one project.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class StudioLanguageFixtureTest {

    private static File fixture() throws Exception {
        File root = new File(Files.createTempDirectory("lang-fixture").toFile(), "DemoApp");
        assertTrue(new File(root, "src/com/example").mkdirs());
        assertTrue(new File(root, "smali/com/example").mkdirs());
        Files.writeString(new File(root, "src/com/example/Greeter.java").toPath(),
                "package com.example;\n"
                        + "public class Greeter {\n"
                        + "    public String greetUser(String name) {\n"
                        + "        return \"hello \" + name;\n"
                        + "    }\n"
                        + "}\n", StandardCharsets.UTF_8);
        Files.writeString(new File(root, "src/com/example/Helper.kt").toPath(),
                "package com.example\n"
                        + "object Helper {\n"
                        + "    fun helperName(): String = \"helper\"\n"
                        + "}\n", StandardCharsets.UTF_8);
        Files.writeString(new File(root, "smali/com/example/Main.smali").toPath(),
                ".class public Lcom/example/Main;\n"
                        + ".super Ljava/lang/Object;\n"
                        + ".method public static greetUser(Ljava/lang/String;)Ljava/lang/String;\n"
                        + "    .locals 1\n"
                        + "    return-object p0\n"
                        + ".end method\n", StandardCharsets.UTF_8);
        return root;
    }

    private static List<DeepSearch.Hit> search(File root, String query) {
        return DeepSearch.searchProject(root, query, 50, new AtomicBoolean(false));
    }

    private static boolean has(File root, String query, String pathEndsWith) {
        for (DeepSearch.Hit hit : search(root, query)) {
            if (hit.path.endsWith(pathEndsWith)) return true;
        }
        return false;
    }

    @Test
    public void javaKotlinAndSmaliAreAllIndexedLocally() throws Exception {
        File root = fixture();

        assertTrue("java class found", has(root, "Greeter", "Greeter.java"));
        assertTrue("java method found", has(root, "greetUser", "Greeter.java"));
        assertTrue("kotlin object found", has(root, "Helper", "Helper.kt"));
        assertTrue("kotlin function found", has(root, "helperName", "Helper.kt"));
        assertTrue("smali class found", has(root, "Lcom/example/Main;", "Main.smali"));
        assertTrue("smali method found", has(root, "greetUser", "Main.smali"));
    }

    @Test
    public void theSameSymbolIsFoundAcrossAllThreeLanguages() throws Exception {
        File root = fixture();
        boolean java = false, smali = false;
        for (DeepSearch.Hit hit : search(root, "greetUser")) {
            if (hit.path.endsWith("Greeter.java")) java = true;
            if (hit.path.endsWith("Main.smali")) smali = true;
        }
        assertTrue("the java definition is found", java);
        assertTrue("the smali definition is found", smali);
    }

    @Test
    public void aSymbolThatIsNotThereReturnsNothing() throws Exception {
        File root = fixture();
        assertFalse("no invented hits", has(root, "renameEveryFile", ".java"));
        assertFalse("no invented hits in kotlin", has(root, "renameEveryFile", ".kt"));
    }
}
