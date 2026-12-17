package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * The editing guidance has to be in the build, not only in the source tree: a pack that is missing
 * from the assets is a pack the assistant never sees.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class LanguagePacksTest {

    @Test
    public void aDecodedManifestAndASmaliFileEachFindTheirPack() {
        assertEquals(LanguagePacks.SMALI, LanguagePacks.idForFile("smali/com/example/Main.smali"));
        assertEquals(LanguagePacks.XML, LanguagePacks.idForFile("AndroidManifest.xml"));
        assertEquals(LanguagePacks.XML, LanguagePacks.idForFile("res/values/strings.xml"));
        assertEquals(LanguagePacks.JAVA, LanguagePacks.idForFile("MainActivity.java"));
        assertNull("an unknown extension has no pack", LanguagePacks.idForFile("notes.txt"));
        assertNull(LanguagePacks.idForFile(null));
    }

    @Test
    public void theSmaliAndXmlPacksAreBundledAndCarryTheEditingRules() {
        Context context = ApplicationProvider.getApplicationContext();
        String smali = LanguagePacks.load(context, LanguagePacks.SMALI);
        assertNotNull("smali pack is in assets/lang", smali);
        assertTrue("it teaches the register count rule", smali.contains(".registers"));
        assertTrue("it teaches const-string editing", smali.contains("const-string"));
        assertTrue("it names the rebuild tool", smali.contains("mp_project_rebuild"));
        assertTrue("it warns against editing an APK in place", smali.contains("Never edit a `.apk`"));

        String xml = LanguagePacks.load(context, LanguagePacks.XML);
        assertNotNull("xml pack is in assets/lang", xml);
        assertTrue("it covers the manifest exported rule", xml.contains("android:exported"));
        assertTrue("it covers string escaping", xml.contains("&amp;"));

        assertNotNull("a project with nothing open still gets the smali guidance",
                LanguagePacks.forProject(context));
    }
}
