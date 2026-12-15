package org.relaychat.agent.home;

import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URLDecoder;

/**
 * The Android widget's pure decisions (docs relay-home-widgets.md, «Implementation map (Android)»): the size bucket of
 * a placed widget, what a placed widget shows, and the chat button's link ({@code relay://home/add?bot=&slug=}).
 */
public final class HomeWidgetRules {
    public enum Size { SMALL, MEDIUM, LARGE }

    /**
     * Narrower than this is a small widget: a 2×2 on a wide-cell launcher stays small (172 dp on the Pixel launcher,
     * up to ~230 dp elsewhere; the medium scoreboard's ± need ~215 dp), a 4×2 (360 dp on the Pixel) is medium.
     */
    public static final int MEDIUM_MIN_WIDTH_DP = 250;
    /**
     * At least this tall (and not narrow) is a large widget. A 4×2 widget on the Pixel launcher is about 220 dp tall (a
     * medium, though taller than iOS's), a 4×3 about 330 dp.
     */
    public static final int LARGE_MIN_HEIGHT_DP = 300;
    /** The three layouts' sizes for {@code RemoteViews(Map<SizeF, RemoteViews>)} (API 31+): width, height in dp. */
    public static final float[][] SIZES_DP = {{110f, 110f}, {MEDIUM_MIN_WIDTH_DP, 110f}, {MEDIUM_MIN_WIDTH_DP, LARGE_MIN_HEIGHT_DP}};

    private HomeWidgetRules() {
    }

    /** The bucket of a widget {@code widthDp} × {@code heightDp} (0: unknown → medium, the default size). */
    public static Size size(int widthDp, int heightDp) {
        if (widthDp <= 0 || heightDp <= 0) return Size.MEDIUM;
        if (widthDp < MEDIUM_MIN_WIDTH_DP) return Size.SMALL;
        if (heightDp >= LARGE_MIN_HEIGHT_DP) return Size.LARGE;
        return Size.MEDIUM;
    }

    public enum State {
        /** The card. */
        CARD,
        /** No card chosen and none to choose: «Ask a bot to make a widget». */
        EMPTY,
        /** The account the widget belongs to is not signed in (or the server refused its session). */
        SIGNED_OUT,
        /** The chosen card is gone (deleted, expired, its bot removed): «Widget removed · Long-press to edit». */
        REMOVED,
        /** The server has no home widgets (an older plugin). */
        UNSUPPORTED,
        /** The account's list has not been read yet on this device: the chosen title alone, nothing claimed. */
        LOADING,
        /** Relay is locked with its passcode: «Unlock Relay to see this widget», no values. */
        LOCKED
    }

    /**
     * What a placed widget shows. {@code chosen}: the card id the widget was set to (null: none, and there was none to
     * take as the default); {@code signedIn}: its account has a session here; {@code loaded}: the list was read on this
     * device (else a missing card is not «removed» yet); {@code locked}: Relay's passcode lock is on now; the store's
     * answers otherwise. A card kept from before an older server's 404 is still drawn.
     */
    public static State state(String chosen, boolean signedIn, boolean unauthorized, boolean unsupported, boolean loaded, boolean locked, HomeCard card) {
        if (!signedIn || unauthorized) return State.SIGNED_OUT;
        if (locked) return State.LOCKED;
        if (card != null) return State.CARD;
        if (unsupported) return State.UNSUPPORTED;
        if (!loaded) return State.LOADING;
        if (chosen == null) return State.EMPTY;
        return State.REMOVED;
    }

    /** {@code relay://home/add?bot=<bot>&slug=<slug>} → {bot, slug}; null when it is not one. */
    public static String[] parseAdd(String url) {
        if (url == null) return null;
        try {
            URI u = new URI(url.trim());
            if (!"relay".equalsIgnoreCase(u.getScheme()) || !"home".equalsIgnoreCase(u.getHost())) return null;
            String path = u.getPath() != null ? u.getPath().replaceAll("^/+|/+$", "") : "";
            if (!"add".equalsIgnoreCase(path)) return null;
            String bot = null;
            String slug = null;
            String q = u.getRawQuery();
            if (q != null) {
                for (String pair : q.split("&")) {
                    int eq = pair.indexOf('=');
                    if (eq <= 0) continue;
                    String k = decode(pair.substring(0, eq));
                    String v = decode(pair.substring(eq + 1));
                    if ("bot".equals(k) && !v.isEmpty()) bot = v;
                    if ("slug".equals(k) && !v.isEmpty()) slug = v;
                }
            }
            return bot != null && slug != null ? new String[]{bot, slug} : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** The chat button's link for a card. */
    public static String addLink(String bot, String slug) {
        return "relay://home/add?bot=" + encode(bot) + "&slug=" + encode(slug);
    }

    private static String decode(String s) throws UnsupportedEncodingException {
        return URLDecoder.decode(s, "UTF-8");
    }

    private static String encode(String s) {
        try {
            return java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            return s;
        }
    }
}
