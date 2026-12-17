package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** The stream reader, on a recorded OpenAI-style stream: pieces as they arrive, message at the end. */
public class SseStreamTest {

    private static final String[] STREAM = {
            "data: {\"model\":\"nvidia/nemotron-3-super-120b\",\"choices\":[{\"index\":0,\"delta\":{\"role\":\"assistant\"}}]}",
            "",
            "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"سنبدل \"}}]}",
            "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"الاسم\"}}]}",
            "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\" فالمانيفست.\"}}]}",
            "",
            "data: [DONE]",
    };

    @Test
    public void piecesArriveAsTheyComeAndTheMessageIsAssembled() {
        List<String> pieces = new ArrayList<>();
        SseStream stream = new SseStream(pieces::add);
        for (String line : STREAM) stream.feed(line);
        assertEquals(3, pieces.size());
        assertEquals("سنبدل الاسم فالمانيفست.", stream.content());
        assertTrue(stream.hasText());
        assertTrue(stream.done());
        assertEquals("nvidia/nemotron-3-super-120b", stream.model());
        assertEquals("سنبدل الاسم فالمانيفست.", stream.message().get("content").getAsString());
    }

    @Test
    public void toolCallsAreJoinedFromTheirPieces() {
        SseStream stream = new SseStream(null);
        stream.feed("data: {\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"call_1\","
                + "\"function\":{\"name\":\"mp_project_write_text\",\"arguments\":\"{\\\"path\\\":\"}}]}}]}");
        stream.feed("data: {\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":0,"
                + "\"function\":{\"arguments\":\"\\\"smali/a.smali\\\"}\"}}]}}]}");
        stream.feed("data: {\"choices\":[{\"index\":0,\"delta\":{},\"finish_reason\":\"tool_calls\"}]}");
        var calls = stream.toolCalls();
        assertEquals(1, calls.size());
        var function = calls.get(0).getAsJsonObject().getAsJsonObject("function");
        assertEquals("mp_project_write_text", function.get("name").getAsString());
        assertEquals("{\"path\":\"smali/a.smali\"}", function.get("arguments").getAsString());
        assertEquals("tool_calls", stream.finishReason());
        assertTrue(stream.message().has("tool_calls"));
    }

    @Test
    public void junkLinesAreIgnoredInsteadOfBreakingTheTurn() {
        SseStream stream = new SseStream(null);
        stream.feed("");
        stream.feed("event: ping");
        stream.feed("data: not json");
        stream.feed("data: {\"choices\":[]}");
        assertEquals("", stream.content());
        assertFalse(stream.done());
        // A well-formed event with no choices is counted but adds nothing to the answer.
        assertEquals(1, stream.events());
    }
}
