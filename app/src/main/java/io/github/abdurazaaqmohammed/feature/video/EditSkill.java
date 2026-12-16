package io.github.abdurazaaqmohammed.feature.video;

/**
 * One template. It says what the edit will look like before anything is rendered: how long the
 * result is, how long each cut may be, and whether a title card is written at the head.
 *
 * The values are honest promises: the renderer only ever trims and joins, so a template can change
 * rhythm and the title card, and nothing here claims an effect the renderer cannot produce.
 */
public final class EditSkill {

    public enum Kind { PROMO, FAST, MEMORIES }

    public final Kind kind;
    public final String id;
    public final int nameRes;
    public final int briefRes;
    public final long targetTotalUs;
    public final long maxClipUs;
    public final boolean titleCard;
    public final long titleDurationUs;

    EditSkill(Kind kind, String id, int nameRes, int briefRes, long targetTotalUs, long maxClipUs,
              boolean titleCard, long titleDurationUs) {
        this.kind = kind;
        this.id = id;
        this.nameRes = nameRes;
        this.briefRes = briefRes;
        this.targetTotalUs = targetTotalUs;
        this.maxClipUs = maxClipUs;
        this.titleCard = titleCard;
        this.titleDurationUs = titleDurationUs;
    }
}
