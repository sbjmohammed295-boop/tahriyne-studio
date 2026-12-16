package io.github.abdurazaaqmohammed.agent;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * What the assistant is doing, as it happens, shared by the chat and the floating panel.
 *
 * One process-wide ring buffer: the chat writes, the panel reads, and leaving the chat screen does
 * not lose a line. Nothing here touches Android, so the ordering and the cap can be checked offline.
 */
public final class AgentActivityLog {

    public enum Kind { STAGE, TOOL_START, TOOL_OK, TOOL_FAIL, NOTE, WRITE, BUILD }

    public static final class Entry {
        public final Kind kind;
        public final String text;
        public final long atMs;

        Entry(Kind kind, String text, long atMs) {
            this.kind = kind;
            this.text = text == null ? "" : text;
            this.atMs = atMs;
        }

        /** One line for the panel: what happened, and when, without any formatting noise. */
        public String line() {
            long seconds = atMs / 1000L;
            long m = (seconds / 60) % 60, s = seconds % 60;
            String stamp = m + ":" + (s < 10 ? "0" + s : Long.toString(s));
            String mark = switch (kind) {
                case STAGE -> "\u00b7";
                case TOOL_START -> ">";
                case TOOL_OK -> "+";
                case TOOL_FAIL -> "!";
                case NOTE -> "#";
                case WRITE -> "~";
                case BUILD -> "$";
            };
            return stamp + "  " + mark + " " + text;
        }
    }

    public interface Listener {
        void onEntry(Entry entry);
    }

    private static final int CAP = 500;
    private static final List<Entry> ENTRIES = new ArrayList<>();
    private static final CopyOnWriteArrayList<Listener> LISTENERS = new CopyOnWriteArrayList<>();
    private static volatile boolean running;

    private AgentActivityLog() {
    }

    public static synchronized void add(Kind kind, String text) {
        Entry entry = new Entry(kind, text, System.currentTimeMillis());
        ENTRIES.add(entry);
        while (ENTRIES.size() > CAP) ENTRIES.remove(0);
        for (Listener listener : LISTENERS) {
            try {
                listener.onEntry(entry);
            } catch (RuntimeException ignored) {
                // A panel that has gone away must not break the assistant's work.
            }
        }
    }

    /** A copy, so a reader can walk it while the assistant keeps writing. */
    public static synchronized List<Entry> snapshot() {
        return new ArrayList<>(ENTRIES);
    }

    public static synchronized void clear() {
        ENTRIES.clear();
    }

    public static void addListener(Listener listener) {
        if (listener != null) LISTENERS.addIfAbsent(listener);
    }

    public static void removeListener(Listener listener) {
        LISTENERS.remove(listener);
    }

    /** True while a turn is in flight; the floating icon is shown only then. */
    public static boolean isRunning() {
        return running;
    }

    public static void setRunning(boolean value) {
        running = value;
    }
}
