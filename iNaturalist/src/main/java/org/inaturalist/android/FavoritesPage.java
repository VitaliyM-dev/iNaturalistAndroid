package org.inaturalist.android;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One page of a user's favorites, as listed on the website (https://www.inaturalist.org/faves/username).
 * The API has no way of searching for observations that were faved by a user, so the IDs come from that web page.
 */
class FavoritesPage {
    private static final Pattern OBSERVATION = Pattern.compile("id=[\"']observation-(\\d+)[\"']");
    private static final Pattern NEXT_PAGE = Pattern.compile("rel=[\"'][^\"']*\\bnext\\b[^\"']*[\"']");
    private static final Pattern NO_FAVORITES = Pattern.compile("class=[\"'][^\"']*\\bnocontent\\b[^\"']*[\"']");

    /** The faved observations, latest favorite first */
    final List<Integer> observationIds;
    final boolean hasMore;

    private FavoritesPage(List<Integer> observationIds, boolean hasMore) {
        this.observationIds = observationIds;
        this.hasMore = hasMore;
    }

    /** Returns null if this isn't a favorites page (e.g. an error page) */
    static FavoritesPage parse(String html) {
        if (html == null) return null;

        Set<Integer> ids = new LinkedHashSet<>();
        Matcher matcher = OBSERVATION.matcher(html);
        while (matcher.find()) {
            try {
                ids.add(Integer.valueOf(matcher.group(1)));
            } catch (NumberFormatException e) {
                // Not an observation ID
            }
        }

        if (ids.isEmpty() && !NO_FAVORITES.matcher(html).find()) return null;

        return new FavoritesPage(new ArrayList<>(ids), !ids.isEmpty() && NEXT_PAGE.matcher(html).find());
    }
}
