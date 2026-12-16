package io.github.abdurazaaqmohammed.feature.video;

import java.util.List;

/**
 * Frame arithmetic for the exported video: what size the output is, and how each clip sits in it.
 *
 * The renderer only trims and joins, so every clip must end up at one common size. This picks that
 * size and the fit for each clip, and it is pure maths so the choices can be tested without a phone.
 */
public final class VideoGeometry {

    public enum Fit { COVER, CONTAIN }

    public static final class Size {
        public final int width;
        public final int height;

        public Size(int width, int height) {
            this.width = Math.max(2, width & ~1);
            this.height = Math.max(2, height & ~1);
        }

        public boolean equals(Object other) {
            if (!(other instanceof Size s)) return false;
            return s.width == width && s.height == height;
        }

        public int hashCode() {
            return width * 31 + height;
        }

        public String toString() {
            return width + "x" + height;
        }
    }

    private VideoGeometry() {
    }

    /**
     * The output size for a set of clips: the smallest picked display size, rounded to even sides,
     * so no clip is upscaled and every clip fits the same frame.
     */
    public static Size commonSize(List<EditPlan.Clip> clips) {
        int w = Integer.MAX_VALUE, h = Integer.MAX_VALUE;
        if (clips != null) {
            for (EditPlan.Clip c : clips) {
                if (c == null || !c.usable()) continue;
                w = Math.min(w, c.displayWidth());
                h = Math.min(h, c.displayHeight());
            }
        }
        if (w == Integer.MAX_VALUE || h == Integer.MAX_VALUE) return new Size(1280, 720);
        return new Size(w, h);
    }

    /** How a source frame is placed in the output frame. COVER fills and crops, CONTAIN letterboxes. */
    public static Fit fitFor(EditPlan.Clip clip, Size output) {
        if (clip == null || output == null) return Fit.CONTAIN;
        long src = (long) clip.displayWidth() * output.height;
        long dst = (long) output.width * clip.displayHeight();
        return src == dst ? Fit.CONTAIN : Fit.COVER;
    }

    /** True when every usable clip already has the output size, so joining them needs no scaling. */
    public static boolean sameSize(List<EditPlan.Clip> clips, Size output) {
        if (output == null || clips == null) return false;
        boolean any = false;
        for (EditPlan.Clip c : clips) {
            if (c == null || !c.usable()) continue;
            any = true;
            if (c.displayWidth() != output.width || c.displayHeight() != output.height) return false;
        }
        return any;
    }

    /** Even, positive frame dimensions for an encoder: odd numbers are rejected by H.264 encoders. */
    public static int evenDimension(int value) {
        return Math.max(2, value & ~1);
    }
}
