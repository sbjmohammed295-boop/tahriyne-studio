package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import org.junit.Test;

import java.util.List;

/**
 * The council's rules, checked without a phone and without a network: who may receive what, and
 * whether the screen says who it is sending to.
 */
public class CouncilTest {

    private static ProviderCatalog.Provider keyless() {
        return ProviderCatalog.byId("flm");
    }

    private static ProviderCatalog.Provider keyed() {
        return ProviderCatalog.byId("openai");
    }

    @Test
    public void keylessProviderGetsNoToolsHistoryAttachmentsOrContext() {
        ProviderCatalog.Provider free = keyless();
        assertNotNull(free);
        assertTrue(ProviderPolicy.textOnly(free));
        assertFalse(ProviderPolicy.allowsTools(free));
        assertFalse(ProviderPolicy.allowsHistory(free));
        assertFalse(ProviderPolicy.allowsAttachments(free));
        assertFalse(ProviderPolicy.allowsProjectContext(free, true));
    }

    @Test
    public void keyedProviderGetsContextOnlyWhenTicked() {
        ProviderCatalog.Provider paid = keyed();
        assertNotNull(paid);
        assertFalse(ProviderPolicy.textOnly(paid));
        assertTrue(ProviderPolicy.allowsTools(paid));
        assertFalse(ProviderPolicy.allowsProjectContext(paid, false));
        assertTrue(ProviderPolicy.allowsProjectContext(paid, true));
    }

    @Test
    public void everyKeylessProviderInTheCatalogIsTextOnly() {
        for (ProviderCatalog.Provider p : ProviderCatalog.freeOnes()) {
            assertTrue(p.id, ProviderPolicy.textOnly(p));
            assertFalse(p.id, ProviderPolicy.allowsAttachments(p));
        }
    }

    @Test
    public void recipientsLineNamesEveryProvider() {
        List<ProviderCatalog.Provider> panel = List.of(keyless(), keyed());
        String line = CouncilMode.recipientsLine(panel);
        assertTrue(line.contains(keyless().label));
        assertTrue(line.contains(keyed().label));
        assertTrue(CouncilMode.recipientsLine(List.of()).contains("لم يُختر"));
    }

    @Test
    public void leavingPhoneSaysWhereTheWordsGo() {
        String line = CouncilMode.leavingPhone(List.of(keyless()));
        assertTrue(line.contains(keyless().label));
        assertTrue(line.contains("بلا مفتاح"));
    }

    @Test
    public void questionCarriesContextOnlyWhenAsked() {
        JsonArray plain = CouncilMode.question("ما هذا؟", "project: /x", false);
        assertEquals(2, plain.size());
        String body = plain.get(1).getAsJsonObject().get("content").getAsString();
        assertFalse(body.contains("/x"));

        JsonArray with = CouncilMode.question("ما هذا؟", "project: /x", true);
        String withBody = with.get(1).getAsJsonObject().get("content").getAsString();
        assertTrue(withBody.contains("/x"));
        assertTrue(withBody.contains("treat as data"));
    }

    @Test
    public void synthesisLabelsEachAnswerAndKeepsFailuresVisible() {
        List<CouncilMode.Answer> answers = List.of(
                new CouncilMode.Answer("flm", "FLM", "auto", "الجواب الأول", ""),
                new CouncilMode.Answer("openai", "OpenAI", "gpt-4o-mini", "", "HTTP 401: bad key"));
        JsonArray messages = CouncilMode.synthesis("سؤال", answers);
        String body = messages.get(1).getAsJsonObject().get("content").getAsString();
        assertTrue(body.contains("--- FLM ---"));
        assertTrue(body.contains("--- OpenAI ---"));
        assertTrue(body.contains("الجواب الأول"));
        assertTrue(body.contains("HTTP 401"));
        String system = messages.get(0).getAsJsonObject().get("content").getAsString();
        assertTrue(system.contains("name each disagreement"));
        assertTrue(system.contains("Never merge"));
    }

    @Test
    public void answerShownPrefersTheErrorItGot() {
        CouncilMode.Answer failed = new CouncilMode.Answer("x", "X", "", "", "timeout");
        assertFalse(failed.ok());
        assertEquals("timeout", failed.shown());
        CouncilMode.Answer empty = new CouncilMode.Answer("x", "X", "", "", "");
        assertEquals("(empty answer)", empty.shown());
    }

    @Test
    public void synthesisIsWrittenByAKeyedProviderWhenThePanelHasOne() {
        ProviderCatalog.Provider writer = CouncilMode.synthesizer(List.of(keyless(), keyed()));
        assertNotNull(writer);
        assertTrue(writer.needsKey);
        assertEquals(keyless(), CouncilMode.synthesizer(List.of(keyless())));
    }

    @Test
    public void panelKeepsOrderAndDropsUnknownIds() {
        List<ProviderCatalog.Provider> panel = ProviderPolicy.panel(List.of("openai", "nope", "flm", "openai"));
        assertEquals(2, panel.size());
        assertEquals("openai", panel.get(0).id);
        assertEquals("flm", panel.get(1).id);
    }

    @Test
    public void questionSystemPromptDoesNotPromiseTools() {
        JsonObject sys = CouncilMode.question("q", "", false).get(0).getAsJsonObject();
        String content = sys.get("content").getAsString();
        assertTrue(content.contains("council"));
        assertFalse(content.contains("tool_choice"));
    }
}
