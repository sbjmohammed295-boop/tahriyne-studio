package io.github.abdurazaaqmohammed.feature.video;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * What the user picked and what they asked for, with no Android in it.
 *
 * A clip carries its own measured length, so everything downstream can be computed and tested
 * without touching a media file: the plan is arithmetic over these numbers.
 */
public final class EditPlan {

    /** One picked video. {@code source} is an opaque id the caller resolves to a stream. */
    public static final class Clip {
        public final String source;
        public final String name;
        public final long durationUs;
        public final int width;
        public final int height;
        public final int rotationDegrees;

        public Clip(String source, String name, long durationUs, int width, int height, int rotationDegrees) {
            this.source = source == null ? "" : source;
            this.name = name == null || name.isEmpty() ? "video" : name;
            this.durationUs = Math.max(0, durationUs);
            this.width = Math.max(0, width);
            this.height = Math.max(0, height);
            this.rotationDegrees = rotationDegrees;
        }

        /** The clip's length once the display rotation is applied: a quarter turn swaps the sides. */
        public int displayWidth() {
            return rotationDegrees % 180 == 0 ? width : height;
        }

        public int displayHeight() {
            return rotationDegrees % 180 == 0 ? height : width;
        }

        public boolean usable() {
            return durationUs >= Timeline.MIN_SEGMENT_US && width > 0 && height > 0;
        }
    }

    public final List<Clip> clips;
    public final String title;
    public final String skillId;

    public EditPlan(List<Clip> clips, String title, String skillId) {
        List<Clip> copy = new ArrayList<>();
        if (clips != null) {
            for (Clip c : clips) if (c != null) copy.add(c);
        }
        this.clips = Collections.unmodifiableList(copy);
        this.title = title == null ? "" : title.trim();
        this.skillId = skillId == null ? "" : skillId;
    }

    public int usableCount() {
        int n = 0;
        for (Clip c : clips) if (c.usable()) n++;
        return n;
    }

    /** Sum of the picked clips, before any template trims them. */
    public long rawDurationUs() {
        long total = 0;
        for (Clip c : clips) total += c.durationUs;
        return total;
    }
}
