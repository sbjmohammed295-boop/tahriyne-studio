package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * "What are you doing?" has to be answered from the app's own state. These are the messages that
 * qualify, and the messages that must not, because a status shortcut that swallows a real request
 * would be worse than the bug it fixes.
 */
public class AssistantStatusTest {

    @Test
    public void shortStatusQuestionsAreRecognised() {
        for (String question : new String[]{
                "شنو كدير؟", "واش كملتي", "فين وصلنا", "واش مازال خدام", "شنو كاين دابا",
                "شنو درتي", "اخر حاجه", "واش ساليتي", "كملتي؟",
                "status", "what are you doing?", "did you finish", "where were we", "any progress"}) {
            assertTrue(question, AssistantStatus.isStatusQuestion(question));
        }
    }

    @Test
    public void realRequestsAreNotSwallowed() {
        for (String request : new String[]{
                "نعم", "لا", "بدل ليا عنوان التطبيق", "كمل التعديل", "شنو كدير فهاد الملف",
                "عدل strings.xml", "what do you think about this file", "status of the build please",
                "", "   "}) {
            assertFalse(request, AssistantStatus.isStatusQuestion(request));
        }
    }

    @Test
    public void theAnswerFollowsTheSavedState() {
        assertEquals(AssistantStatus.Kind.RUNNING, AssistantStatus.kindOf(true, "OFFERED"));
        assertEquals(AssistantStatus.Kind.WAITING, AssistantStatus.kindOf(false, "OFFERED"));
        assertEquals(AssistantStatus.Kind.WAITING, AssistantStatus.kindOf(false, "APPLYING"));
        assertEquals(AssistantStatus.Kind.DONE, AssistantStatus.kindOf(false, "APPLIED"));
        assertEquals(AssistantStatus.Kind.FAILED, AssistantStatus.kindOf(false, "FAILED"));
        assertEquals(AssistantStatus.Kind.INTERRUPTED, AssistantStatus.kindOf(false, "INTERRUPTED"));
        assertEquals(AssistantStatus.Kind.IDLE, AssistantStatus.kindOf(false, null));
    }
}
