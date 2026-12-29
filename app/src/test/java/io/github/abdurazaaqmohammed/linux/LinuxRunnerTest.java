package io.github.abdurazaaqmohammed.linux;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

/**
 * The runner's parsing, against output captured from opencode 2.7.0 itself (x86-64 build, same
 * CLI, same event stream) rather than invented samples.
 */
public class LinuxRunnerTest {

    /** Real output of: opencode run --standalone --format json 'reply with exactly: OK' */
    private static final String OK_STREAM =
            "{\"type\":\"step_start\",\"timestamp\":1798579627914,\"sessionID\":\"ses_x\",\"part\":{\"type\":\"step-start\"}}\n"
                    + "{\"type\":\"text\",\"timestamp\":1798579627966,\"sessionID\":\"ses_x\",\"part\":{\"type\":\"text\",\"text\":\"OK\"}}\n"
                    + "{\"type\":\"step_finish\",\"timestamp\":1798579627971,\"sessionID\":\"ses_x\",\"part\":{\"type\":\"step-finish\",\"reason\":\"stop\",\"cost\":0}}\n";

    /** Real output of a run with a model that does not exist: exit code 1. */
    private static final String ERROR_STREAM =
            "{\"type\":\"error\",\"timestamp\":1798579654754,\"sessionID\":\"ses_x\",\"error\":{\"type\":\"provider.no-route\",\"message\":\"Model unavailable: nope/nothing\"}}\n";

    @Test
    public void readsTheAnswerOutOfTheEventStream() throws Exception {
        assertEquals("OK", LinuxRuntime.parseAnswer(OK_STREAM));
    }

    @Test
    public void anErrorEventBecomesTheErrorMessage() {
        try {
            LinuxRuntime.parseAnswer(ERROR_STREAM);
            fail("expected the error event to be raised");
        } catch (Exception e) {
            assertEquals("Model unavailable: nope/nothing", e.getMessage());
        }
    }

    @Test
    public void joinsSeveralTextPartsInOrder() throws Exception {
        String two = "{\"type\":\"text\",\"part\":{\"text\":\"first\"}}\n"
                + "{\"type\":\"tool_use\",\"part\":{\"type\":\"tool\",\"tool\":\"read\"}}\n"
                + "{\"type\":\"text\",\"part\":{\"text\":\"second\"}}\n";
        assertEquals("first\nsecond", LinuxRuntime.parseAnswer(two));
    }

    @Test
    public void aRunWithNoAnswerAndNoErrorStillSaysSomething() {
        try {
            LinuxRuntime.parseAnswer("some plain text that is not json\n");
            fail("expected a failure rather than an empty answer");
        } catch (Exception e) {
            assertTrue(e.getMessage().contains("plain text"));
        }
    }

    @Test
    public void quotesASingleArgumentForTheGuestShell() {
        assertEquals("'plain'", LinuxRuntime.shellQuote("plain"));
        assertEquals("'it'\\''s'", LinuxRuntime.shellQuote("it's"));
    }

    @Test
    public void flattensTheConversationIntoOnePrompt() {
        java.util.List<String[]> messages = new java.util.ArrayList<>();
        messages.add(new String[]{"system", "You are Studio."});
        messages.add(new String[]{"user", "first question"});
        messages.add(new String[]{"assistant", "first answer"});
        messages.add(new String[]{"user", "second question"});
        String prompt = LinuxRuntime.flatten(messages);
        assertTrue(prompt.startsWith("You are Studio."));
        assertTrue(prompt.contains("User: first question"));
        assertTrue(prompt.contains("Assistant: first answer"));
        assertTrue(prompt.contains("User: second question"));
        assertTrue(prompt.endsWith("no preamble."));
    }
}
