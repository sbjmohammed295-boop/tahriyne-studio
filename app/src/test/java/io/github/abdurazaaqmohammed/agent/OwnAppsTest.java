package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
 * His own apps: the local list, and the honest answer about whether an APK is one of them.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class OwnAppsTest {

    private Context context() {
        return ApplicationProvider.getApplicationContext();
    }

    private static final String CERT_A = "AE:75:A0:67:E9:DA:62:CE:D4:4C:5D:CB:B3:B6:2B:93:98:80:A2:FF:2A:67:14:CB:A3:8C:4E:A8:43:F8:D2:DF";
    private static final String CERT_B = "A1:04:C6:BD:86:45:E0:FB:E3:CB:25:B9:C3:E8:9B:7A:61:38:17:98:E0:53:EF:13:53:B1:78:BE:DF:10:23:D3";

    @Test
    public void aCertificateIsComparedWhateverItsCaseOrSpacing() {
        assertEquals("AE:75:A0", OwnApps.normalizeCertificate(" ae:75:a0 "));
        assertEquals("AE:75:A0", OwnApps.normalizeCertificate("AE : 75 : A0"));
    }

    @Test
    public void anAppIsRememberedAndFoundByCertificate() {
        Context context = context();
        OwnApps.remove(context, "com.example.mine");
        OwnApps.add(context, new OwnApps.App("تطبيقي", "com.example.mine", CERT_A));
        OwnApps.App found = OwnApps.match(context, "com.example.mine", CERT_A.toLowerCase());
        assertNotNull(found);
        assertEquals("تطبيقي", found.name);
        String line = OwnApps.describeMatch(context, "com.example.mine", CERT_A);
        assertTrue(line, line.contains("من تطبيقاتك"));
        assertTrue(line, line.contains("الشهادة مطابقة"));
    }

    @Test
    public void theCertificateWinsOverAReusedPackageName() {
        Context context = context();
        OwnApps.remove(context, "com.example.reused");
        OwnApps.add(context, new OwnApps.App("mine", "com.example.reused", CERT_A));
        // Same package id, different signer: this is somebody else's build.
        OwnApps.App match = OwnApps.match(context, "com.example.reused", CERT_B);
        assertNotNull("a package match is still reported", match);
        String line = OwnApps.describeMatch(context, "com.example.reused", CERT_B);
        assertTrue(line, line.contains("الشهادة مختلفة"));
    }

    @Test
    public void anUnknownApkSaysSoAndCountsTheList() {
        Context context = context();
        String line = OwnApps.describeMatch(context, "com.someone.else", CERT_B);
        assertTrue(line, line.contains("ليس في قائمة تطبيقاتك"));
    }

    @Test
    public void addingTheSamePackageTwiceReplacesInsteadOfDuplicating() {
        Context context = context();
        OwnApps.remove(context, "com.example.dup");
        assertTrue(OwnApps.add(context, new OwnApps.App("first", "com.example.dup", CERT_A)));
        assertFalse(OwnApps.add(context, new OwnApps.App("second", "com.example.dup", CERT_B)));
        int count = 0;
        for (OwnApps.App app : OwnApps.all(context)) {
            if ("com.example.dup".equals(app.packageName)) {
                count++;
                assertEquals("second", app.name);
            }
        }
        assertEquals(1, count);
        assertTrue(OwnApps.remove(context, "com.example.dup"));
        assertNull(OwnApps.match(context, "com.example.dup", CERT_B));
    }

    @Test
    public void anEmptyEntryIsNotStored() {
        Context context = context();
        assertFalse(OwnApps.add(context, new OwnApps.App("", "", "")));
    }
}
