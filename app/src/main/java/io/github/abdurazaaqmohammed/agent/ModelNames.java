package io.github.abdurazaaqmohammed.agent;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Reading and filtering model ids. Pure functions, so the settings screen's "free only" switch and
 * its search box can be checked without a device.
 */
public final class ModelNames {

    private ModelNames() {
    }

    /** A model is treated as free when its id says so; providers that are free wholesale mark all theirs. */
    public static boolean isFree(String id, boolean providerIsFree) {
        if (id == null) return false;
        if (providerIsFree) return true;
        String lower = id.toLowerCase(Locale.ROOT);
        return lower.contains(":free") || lower.contains("-free") || lower.startsWith("free");
    }

    /** Ids that match the query (case-insensitive substring) and pass the free filter, in order. */
    public static List<String> filter(List<String> ids, String query, boolean freeOnly, boolean providerIsFree) {
        List<String> out = new ArrayList<>();
        if (ids == null) return out;
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        for (String id : ids) {
            if (id == null || id.isEmpty()) continue;
            if (freeOnly && !isFree(id, providerIsFree)) continue;
            if (!q.isEmpty() && !id.toLowerCase(Locale.ROOT).contains(q)) continue;
            out.add(id);
        }
        return out;
    }

    /** Short, stable name for a chip: the last path segment of a provider-qualified id. */
    public static String shortName(String id) {
        if (id == null || id.isEmpty()) return "";
        int slash = id.lastIndexOf('/');
        return slash >= 0 && slash < id.length() - 1 ? id.substring(slash + 1) : id;
    }
}
