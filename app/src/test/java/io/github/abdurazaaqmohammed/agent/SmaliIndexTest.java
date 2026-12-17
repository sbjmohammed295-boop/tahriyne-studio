package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.List;

/** Smali Max's index, on a project shaped the way the decompiler writes one. */
public class SmaliIndexTest {

    private File root;
    private SmaliIndex index;

    @Before
    public void setUp() throws Exception {
        root = Files.createTempDirectory("smalimax").toFile();
        File classes = new File(root, "smali/classes/com/example");
        //noinspection ResultOfMethodCallIgnored
        classes.mkdirs();
        Files.write(new File(classes, "Player.smali").toPath(), (""
                + ".class public Lcom/example/Player;\n"
                + ".super Ljava/lang/Object;\n"
                + "\n"
                + ".field private name:Ljava/lang/String;\n"
                + "\n"
                + ".method public constructor <init>()V\n"
                + "    .locals 1\n"
                + "    invoke-direct {p0}, Ljava/lang/Object;-><init>()V\n"
                + "    return-void\n"
                + ".end method\n"
                + "\n"
                + ".method public play(I)V\n"
                + "    .locals 2\n"
                + "    const-string v0, \"IPTV Player\"\n"
                + "    if-eqz p1, :done\n"
                + "    invoke-virtual {p0, v0}, Lcom/example/Player;->log(Ljava/lang/String;)V\n"
                + "    :done\n"
                + "    return-void\n"
                + ".end method\n"
                + "\n"
                + ".method public log(Ljava/lang/String;)V\n"
                + "    .locals 0\n"
                + "    return-void\n"
                + ".end method\n").getBytes("UTF-8"));
        File res = new File(root, "resources/package_1/res/values");
        //noinspection ResultOfMethodCallIgnored
        res.mkdirs();
        Files.write(new File(res, "strings.xml").toPath(),
                ("<resources><string name=\"app_name\">IPTV Player</string></resources>\n").getBytes("UTF-8"));
        index = new SmaliIndex(root);
    }

    @Test
    public void searchesTheProjectAndReportsPathAndLine() {
        List<SmaliIndex.Hit> hits = index.search("IPTV Player", "string", 20);
        assertEquals("a string literal in smali and in strings.xml", 2, hits.size());
        assertTrue(hits.get(0).line > 0);
        assertTrue(hits.get(0).text.contains("IPTV Player"));
    }

    @Test
    public void findsAClassDefinitionAndAMethodDefinition() {
        SmaliIndex.Hit classHit = index.definition("Lcom/example/Player;");
        assertNotNull(classHit);
        assertEquals(1, classHit.line);
        assertTrue(classHit.file.getName().equals("Player.smali"));

        SmaliIndex.Hit method = index.definition("Lcom/example/Player;->play(");
        assertNotNull(method);
        assertEquals(12, method.line);
    }

    @Test
    public void listsMethodsAndCutsOneOutWhole() {
        File file = new File(root, "smali/classes/com/example/Player.smali");
        List<SmaliIndex.Symbol> methods = index.methods(file);
        assertEquals(3, methods.size());
        assertEquals("<init>", methods.get(0).name);
        assertEquals("play", methods.get(1).name);
        String body = index.methodBody(file, methods.get(1).line);
        assertTrue(body.startsWith(".method public play(I)V"));
        assertTrue(body.endsWith(".end method"));
        assertTrue(body.contains("if-eqz p1, :done"));
    }

    @Test
    public void findUsagesListsTheCaller() {
        List<SmaliIndex.Hit> usages = index.usages("->log(", 10);
        assertEquals(1, usages.size());
        assertTrue(usages.get(0).text.contains("invoke-virtual"));
    }

    @Test
    public void referencesAreOfferedForJumping() {
        File file = new File(root, "smali/classes/com/example/Player.smali");
        assertTrue(index.classReferences(file, 20).contains("Lcom/example/Player;"));
        assertTrue(index.methodReferences(file, 20).contains("log"));
    }
}
