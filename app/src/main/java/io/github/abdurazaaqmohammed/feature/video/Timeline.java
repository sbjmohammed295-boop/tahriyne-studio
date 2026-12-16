package io.github.abdurazaaqmohammed.feature.video;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Turns picked clips and a template into the exact cuts the renderer will make.
 *
 * Pure arithmetic over microseconds, so the result can be checked without a phone: the plan says
 * which part of which clip goes where, how long the result will be, and why it refused when it did.
 * The renderer never decides anything itself; it executes this.
 */
public final class Timeline {

    /** Shortest cut worth keeping. Below this a clip is skipped rather than flashed. */
    public static final long MIN_SEGMENT_US = 500_000L;

    public enum Problem { NONE, NO_CLIPS, CLIPS_UNUSABLE, TITLE_TOO_LONG }

    public static final class Segment {
        public final int clipIndex;
        public final long inUs;
        public final long outUs;

        Segment(int clipIndex, long inUs, long outUs) {
            this.clipIndex = clipIndex;
            this.inUs = inUs;
            this.outUs = outUs;
        }

        public long durationUs() {
            return outUs - inUs;
        }
    }

    public static final class Result {
        public final List<Segment> segments;
        public final boolean titleCard;
        public final String title;
        public final long titleDurationUs;
        public final Problem problem;

        Result(List<Segment> segments, boolean titleCard, String title, long titleDurationUs, Problem problem) {
            this.segments = Collections.unmodifiableList(segments);
            this.titleCard = titleCard;
            this.title = title;
            this.titleDurationUs = titleDurationUs;
            this.problem = problem;
        }

        public boolean ok() {
            return problem == Problem.NONE;
        }

        public long bodyDurationUs() {
            long total = 0;
            for (Segment s : segments) total += s.durationUs();
            return total;
        }

        public long totalDurationUs() {
            return bodyDurationUs() + (titleCard ? titleDurationUs : 0);
        }
    }

    private Timeline() {
    }

    /**
     * Build the plan. Each usable clip gets an equal share of the template's target length, capped by
     * the clip's own length and the template's per-cut ceiling; whatever a short clip leaves over is
     * handed to the longer ones. Cuts are taken from the start of each clip, in the order picked.
     */
    public static Result build(EditPlan plan, EditSkill skill) {
        if (plan == null || skill == null) {
            return new Result(new ArrayList<>(), false, "", 0, Problem.NO_CLIPS);
        }
        List<Integer> usable = new ArrayList<>();
        for (int i = 0; i < plan.clips.size(); i++) {
            if (plan.clips.get(i).usable()) usable.add(i);
        }
        if (usable.isEmpty()) {
            return new Result(new ArrayList<>(), false, "", 0,
                    plan.clips.isEmpty() ? Problem.NO_CLIPS : Problem.CLIPS_UNUSABLE);
        }

        long budget = skill.targetTotalUs;
        long share = Math.max(MIN_SEGMENT_US, budget / usable.size());
        long[] take = new long[plan.clips.size()];
        long spent = 0;
        for (int idx : usable) {
            long cap = Math.min(skill.maxClipUs, plan.clips.get(idx).durationUs);
            long want = Math.min(cap, share);
            take[idx] = want;
            spent += want;
        }
        long left = budget - spent;
        if (left > 0) {
            for (int pass = 0; pass < 4 && left > 0; pass++) {
                for (int idx : usable) {
                    long cap = Math.min(skill.maxClipUs, plan.clips.get(idx).durationUs);
                    long room = cap - take[idx];
                    if (room <= 0) continue;
                    long add = Math.min(room, Math.max(MIN_SEGMENT_US, left / usable.size()));
                    add = Math.min(add, left);
                    take[idx] += add;
                    left -= add;
                }
            }
        }

        List<Segment> segments = new ArrayList<>();
        for (int idx : usable) {
            if (take[idx] < MIN_SEGMENT_US) continue;
            segments.add(new Segment(idx, 0, take[idx]));
        }
        if (segments.isEmpty()) {
            return new Result(new ArrayList<>(), false, "", 0, Problem.CLIPS_UNUSABLE);
        }

        boolean title = skill.titleCard && plan.title != null && !plan.title.trim().isEmpty();
        long titleUs = title ? skill.titleDurationUs : 0;
        if (title && plan.title.length() > 60) {
            return new Result(new ArrayList<>(), false, "", 0, Problem.TITLE_TOO_LONG);
        }
        return new Result(segments, title, title ? plan.title.trim() : "", titleUs, Problem.NONE);
    }

    /** "0:12" style length for the screen. */
    public static String formatUs(long micros) {
        if (micros <= 0) return "0:00";
        long seconds = Math.round(micros / 1_000_000d);
        long m = seconds / 60, s = seconds % 60;
        return m + ":" + (s < 10 ? "0" + s : Long.toString(s));
    }
}
