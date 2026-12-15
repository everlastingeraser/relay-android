package org.relaychat.agent.browserkit;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The browser's start page (docs/relay-browser-v2.md, 1.7; iOS {@code RelayBrowserKit.StartPageModel}): what Relay knows
 * instead of {@code about:blank} and a keyboard. Pure: the app gathers the inputs, the view draws the sections.
 */
public final class StartPageModel {
    public static final int MAX_FAVORITES = 8;
    public static final int MAX_RECENT = 6;

    /** An agent's page that is live now. */
    public static final class LiveTask {
        public static final String NEEDS_YOU = "needsYou";
        public static final String PERSON_HAS_PAGE = "personHasPage";
        public static final String WORKING = "working";
        public static final String WAITING = "waiting";

        /** The session's task key (what «Открыть» watches). */
        public final String id;
        public final String bot;
        /** The task's title ("Запись МИД · Минск"), "" when it has none. */
        public final String title;
        public final String site;
        /** {@link #NEEDS_YOU}, {@link #PERSON_HAS_PAGE}, {@link #WORKING} or {@link #WAITING}. */
        public final String state;
        /** The current step, or the hand-over message while it needs the person. */
        public final String line;

        public LiveTask(String id, String bot, String title, String site, String state, String line) {
            this.id = nz(id);
            this.bot = nz(bot);
            this.title = nz(title);
            this.site = nz(site);
            this.state = nz(state);
            this.line = nz(line);
        }

        int rank() {
            switch (state) {
                case NEEDS_YOU: return 0;
                case PERSON_HAS_PAGE: return 1;
                case WORKING: return 2;
                case WAITING: return 3;
                default: return 9;
            }
        }
    }

    public static final class Site {
        public final String url;
        public final String title;
        public final String host;

        public Site(String url, String title) {
            this.url = nz(url);
            this.title = nz(title).trim();
            this.host = AgentStepPhrase.siteOf(this.url);
        }

        /** The tile's name: the title when short, else the host's first label ("dns-shop" for dns-shop.ru). */
        public String shortName() {
            if (!title.isEmpty() && title.codePointCount(0, title.length()) <= 12) return title;
            int dot = host.indexOf('.');
            String label = dot >= 0 ? host.substring(0, dot) : host;
            return label.isEmpty() ? url : label;
        }

        /** One letter for the tile. */
        public String letter() {
            String name = !title.isEmpty() && title.codePointCount(0, title.length()) <= 12 ? title : (host.isEmpty() ? url : host);
            if (name.isEmpty()) return "•";
            return new String(Character.toChars(name.codePointAt(0))).toUpperCase(Locale.ROOT);
        }

        /** A stable tile colour index (0..count-1) from the host (djb2-xor, as iOS). */
        public int colorIndex(int count) {
            if (count <= 0) return 0;
            int hash = 5381;
            byte[] bytes;
            try {
                bytes = host.getBytes("UTF-8");
            } catch (java.io.UnsupportedEncodingException e) {
                bytes = host.getBytes();
            }
            for (byte b : bytes) hash = (hash * 33) ^ (b & 0xFF);
            return (int) ((hash & 0xFFFFFFFFL) % count);
        }
    }

    public final List<LiveTask> live;
    public final List<Site> favorites;
    public final List<Site> recent;

    /**
     * The sections, empty ones left out: live work first (what needs the person before what runs), then favourites,
     * then recent sites that are not favourites (one per host, newest first).
     */
    public StartPageModel(List<LiveTask> live, List<Site> favorites, List<Site> recent) {
        List<LiveTask> tasks = new ArrayList<LiveTask>(live != null ? live : Collections.<LiveTask>emptyList());
        // Stable: equal ranks keep their order.
        Collections.sort(tasks, new Comparator<LiveTask>() {
            @Override
            public int compare(LiveTask a, LiveTask b) {
                return a.rank() - b.rank();
            }
        });
        this.live = Collections.unmodifiableList(tasks);
        List<Site> shownFavorites = new ArrayList<Site>();
        if (favorites != null) {
            for (Site s : favorites) {
                if (isWebSite(s.url) && shownFavorites.size() < MAX_FAVORITES) shownFavorites.add(s);
            }
        }
        this.favorites = Collections.unmodifiableList(shownFavorites);
        Set<String> seen = new HashSet<String>();
        for (Site s : shownFavorites) seen.add(s.host);
        List<Site> recentSites = new ArrayList<Site>();
        if (recent != null) {
            for (Site s : recent) {
                if (!isWebSite(s.url) || s.host.isEmpty() || seen.contains(s.host)) continue;
                seen.add(s.host);
                recentSites.add(s);
                if (recentSites.size() == MAX_RECENT) break;
            }
        }
        this.recent = Collections.unmodifiableList(recentSites);
    }

    public boolean isEmpty() {
        return live.isEmpty() && favorites.isEmpty() && recent.isEmpty();
    }

    /** The model as one comparable string (the view is rebuilt only when it changes; the debug state). */
    public String signature() {
        StringBuilder b = new StringBuilder();
        for (LiveTask t : live) b.append("L|").append(t.id).append('|').append(t.bot).append('|').append(t.title).append('|').append(t.site).append('|').append(t.state).append('|').append(t.line).append('\n');
        for (Site s : favorites) b.append("F|").append(s.url).append('|').append(s.title).append('\n');
        for (Site s : recent) b.append("R|").append(s.url).append('|').append(s.title).append('\n');
        return b.toString();
    }

    /** http(s) pages only: not the blank start page itself, bot apps, files or data. */
    public static boolean isWebSite(String url) {
        String lower = nz(url).toLowerCase(Locale.ROOT);
        return lower.startsWith("https://") || lower.startsWith("http://");
    }

    static String nz(String s) {
        return s != null ? s : "";
    }
}
