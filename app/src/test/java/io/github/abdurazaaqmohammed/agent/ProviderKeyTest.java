package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * A key that is cut, clipped or rewritten on the way to storage looks exactly like a good one on a
 * screen full of dots, and the provider only says "invalid credential". These hold the value itself.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class ProviderKeyTest {

    /** A key as long as the ones providers hand out, with punctuation that must survive. */
    private static final String LONG_KEY =
            "oc_sk_ca056fbe9931_bOOeoG9OsvzT_Vd4ntrPYz8uF7Kq4pQi"
                    + "-0123456789abcdefghijklmnopqrstuvwxyz.ABCDEFG_HIJKLMNOP";

    @Test
    public void aLongKeyIsStoredAndSentExactlyAsTyped() {
        Context context = ApplicationProvider.getApplicationContext();
        AgentStore.prefs(context).edit()
                .putString(AgentStore.P_URL, "https://opencode.ai/zen/v1")
                .putString(AgentStore.P_KEY, AgentStore.normalizeKey(LONG_KEY))
                .putString(AgentStore.P_MODEL, "mimo-v2.6-flash-free")
                .apply();

        assertEquals("stored verbatim", LONG_KEY, AgentStore.prefs(context).getString(AgentStore.P_KEY, ""));
        AgentClient client = AgentStore.client(context);
        assertEquals("and sent verbatim", LONG_KEY, client.apiKey());
        assertEquals("the same client talks to the endpoint the user set",
                "https://opencode.ai/zen/v1", client.getBaseUrl());
        assertEquals(LONG_KEY.length() + "|" + LONG_KEY.substring(LONG_KEY.length() - 4),
                AgentStore.keySummary(LONG_KEY));
    }

    @Test
    public void onlyTheWhitespaceAPasteAddsIsRemoved() {
        assertEquals("oc_sk_abc", AgentStore.normalizeKey("  oc_sk_abc\n"));
        assertEquals("", AgentStore.normalizeKey(null));
        assertEquals("", AgentStore.normalizeKey("   "));
        // Nothing inside the value is touched: punctuation, case and length all stay.
        assertEquals(LONG_KEY, AgentStore.normalizeKey("\n" + LONG_KEY + " "));
        assertFalse("a key is not clipped", AgentStore.normalizeKey(LONG_KEY).length() < LONG_KEY.length());
    }

    @Test
    public void theSummaryShowsLengthAndLastFourSoACutKeyIsVisible() {
        String cut = LONG_KEY.substring(0, 20);
        assertEquals("24|" + LONG_KEY.substring(20, 24), AgentStore.keySummary(LONG_KEY.substring(0, 24)));
        assertTrue("a shortened key reports a different length",
                !AgentStore.keySummary(cut).equals(AgentStore.keySummary(LONG_KEY)));
        assertEquals("", AgentStore.keySummary(""));
        assertEquals("4|abcd", AgentStore.keySummary("abcd"));
    }

    @Test
    public void aSavedProviderKeepsItsOwnKeyUnchanged() {
        Context context = ApplicationProvider.getApplicationContext();
        AgentStore.Provider p = new AgentStore.Provider();
        p.id = "opencode";
        p.url = "https://opencode.ai/zen/v1";
        p.key = AgentStore.normalizeKey(LONG_KEY);
        p.model = "mimo-v2.6-flash-free";
        AgentStore.saveProvider(context, p);
        AgentStore.Provider back = AgentStore.provider(context, "opencode");
        assertEquals(LONG_KEY, back.key);
    }
}
