package org.telegram.relay.home;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * Which card each placed widget shows ({@code relay_home_widgets} preferences): per app widget id the Mattermost user
 * and server it belongs to (stable across a sign-in again, review decision 10) and the card's id ({@code bot.slug}; a
 * re-posted slug revives the widget). Also the person's last «Add to Home Screen» pick, which a widget placed within
 * a few minutes takes before the pin callback arrives.
 */
public final class RelayHomeWidgetConfig {
    private static final String PREFS = "relay_home_widgets";
    /** A pick older than this is not a new widget's choice any more. */
    static final long PENDING_MS = 10 * 60 * 1000L;

    public final String userId;
    public final String serverUrl;
    public final String cardId;
    /** The card's title when it was chosen (the removed state names it). */
    public final String title;

    RelayHomeWidgetConfig(String userId, String serverUrl, String cardId, String title) {
        this.userId = userId;
        this.serverUrl = serverUrl;
        this.cardId = cardId;
        this.title = title;
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** The widget's choice, or null (not configured yet). */
    public static RelayHomeWidgetConfig get(Context c, int appWidgetId) {
        SharedPreferences p = prefs(c);
        String card = p.getString("c" + appWidgetId, null);
        String user = p.getString("u" + appWidgetId, null);
        if (card == null || user == null) return null;
        return new RelayHomeWidgetConfig(user, p.getString("s" + appWidgetId, null), card, p.getString("t" + appWidgetId, ""));
    }

    public static void set(Context c, int appWidgetId, String userId, String serverUrl, String cardId, String title) {
        prefs(c).edit()
                .putString("u" + appWidgetId, userId)
                .putString("s" + appWidgetId, serverUrl)
                .putString("c" + appWidgetId, cardId)
                .putString("t" + appWidgetId, title != null ? title : "")
                .apply();
    }

    public static void remove(Context c, int[] appWidgetIds) {
        SharedPreferences.Editor e = prefs(c).edit();
        for (int id : appWidgetIds) e.remove("u" + id).remove("s" + id).remove("c" + id).remove("t" + id);
        e.apply();
    }

    /** The person chose «Add to Home Screen» for a card. */
    static void setPending(Context c, String userId, String serverUrl, String cardId, String title) {
        prefs(c).edit()
                .putString("pending.u", userId)
                .putString("pending.s", serverUrl)
                .putString("pending.c", cardId)
                .putString("pending.t", title != null ? title : "")
                .putLong("pending.at", System.currentTimeMillis())
                .apply();
    }

    /** The last pick when it is recent, or null. */
    static RelayHomeWidgetConfig pending(Context c) {
        SharedPreferences p = prefs(c);
        long at = p.getLong("pending.at", 0);
        if (at <= 0 || System.currentTimeMillis() - at > PENDING_MS) return null;
        String card = p.getString("pending.c", null);
        String user = p.getString("pending.u", null);
        if (card == null || user == null) return null;
        return new RelayHomeWidgetConfig(user, p.getString("pending.s", null), card, p.getString("pending.t", ""));
    }

    static void clearPending(Context c) {
        prefs(c).edit().remove("pending.u").remove("pending.s").remove("pending.c").remove("pending.t").remove("pending.at").apply();
    }

    static JsonArray debugState(Context c) {
        JsonArray a = new JsonArray();
        for (int id : RelayHomeWidgetProvider.placedIds(c)) {
            JsonObject o = new JsonObject();
            o.addProperty("appWidgetId", id);
            RelayHomeWidgetConfig cfg = get(c, id);
            if (cfg != null) {
                o.addProperty("card", cfg.cardId);
                o.addProperty("user", cfg.userId);
                o.addProperty("title", cfg.title);
            }
            o.addProperty("shown", RelayHomeWidgetProvider.lastShown(id));
            a.add(o);
        }
        return a;
    }
}
