package io.github.abdurazaaqmohammed.feature.video;

import java.util.List;

import io.github.abdurazaaqmohammed.MPManager.R;

/**
 * The three templates, in the order the screen shows them.
 *
 * None of them asks for a burned-in title card: this renderer trims and joins without re-encoding,
 * so a title it cannot write is not promised. The title the user types names the output file.
 */
public final class SkillCatalog {

    public static final String PROMO = "promo";
    public static final String FAST = "fast";
    public static final String MEMORIES = "memories";

    private static final List<EditSkill> ALL = List.of(
            new EditSkill(EditSkill.Kind.PROMO, PROMO,
                    R.string.studio_editor_template_ad, R.string.studio_editor_template_ad_brief,
                    15_000_000L, 4_000_000L, false, 0L),
            new EditSkill(EditSkill.Kind.FAST, FAST,
                    R.string.studio_editor_template_fast, R.string.studio_editor_template_fast_brief,
                    10_000_000L, 2_500_000L, false, 0L),
            new EditSkill(EditSkill.Kind.MEMORIES, MEMORIES,
                    R.string.studio_editor_template_memory, R.string.studio_editor_template_memory_brief,
                    30_000_000L, 6_000_000L, false, 0L));

    private SkillCatalog() {
    }

    public static List<EditSkill> all() {
        return ALL;
    }

    /** Never null: an unknown id falls back to the first template instead of a dead screen. */
    public static EditSkill byId(String id) {
        if (id != null) {
            for (EditSkill s : ALL) if (s.id.equals(id)) return s;
        }
        return ALL.get(0);
    }
}
