package org.relaychat.agent.home;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import org.relaychat.agent.apps.Util;
import org.relaychat.agent.hub.HubLink;

/**
 * One home card as the plugin's person list carries it (org.relaychat.browser 0.18.0, {@code GET v1/home}; server
 * {@code homeView}): {@code id} ({@code bot.slug}), bot, bot_username, bot_display_name, channel_id, slug, title,
 * template, fields, visual, link, stale_after, expires_at, live, checked_at, data_rev, created_at, updated_at.
 * Immutable: the view is copied in and out.
 */
public final class HomeCard {
    private final JsonObject view;
    public final String id;
    public final String bot;
    public final String slug;
    /** The card's title (trimmed), else its slug. */
    public final String title;
    public final String template;
    public final String channelId;
    public final HubLink link;
    public final long createdAt;
    /** ms; {@code updated_at}, else {@code created_at}. */
    public final long updatedAt;
    /** ms of a live card's last check; 0: none. */
    public final long checkedAt;
    public final long dataRev;
    /** ms; 0: never. */
    public final long expiresAt;
    /** Seconds after which the data is stale: {@code stale_after}, else 2 × a live card's {@code every}; 0: never. */
    public final long staleAfterSec;
    public final boolean live;

    private HomeCard(JsonObject view) {
        this.view = view;
        this.bot = Util.str(view, "bot");
        this.slug = Util.str(view, "slug");
        this.id = bot + "." + slug;
        String t = Util.str(view, "title");
        this.title = t != null && !t.trim().isEmpty() ? t.trim() : slug;
        this.template = Util.str(view, "template");
        String ch = Util.str(view, "channel_id");
        this.channelId = ch != null && !ch.isEmpty() ? ch : null;
        this.link = HubLink.fromJson(view.get("link"));
        this.createdAt = Util.num(view, "created_at", 0);
        this.updatedAt = Util.num(view, "updated_at", createdAt);
        this.checkedAt = Util.num(view, "checked_at", 0);
        this.dataRev = Util.num(view, "data_rev", 0);
        this.expiresAt = Util.num(view, "expires_at", 0);
        JsonElement liveBinding = view.get("live");
        this.live = liveBinding != null && liveBinding.isJsonObject();
        long stale = Util.num(view, "stale_after", 0);
        if (stale <= 0 && live) {
            long every = Util.num(liveBinding.getAsJsonObject(), "every", 0);
            if (every > 0) stale = every * 2;
        }
        this.staleAfterSec = Math.max(0, stale);
    }

    /** A view as a card; null without its bot or slug. */
    public static HomeCard fromView(JsonElement e) {
        if (e == null || !e.isJsonObject()) return null;
        JsonObject v = e.getAsJsonObject();
        String bot = Util.str(v, "bot");
        String slug = Util.str(v, "slug");
        if (bot == null || bot.isEmpty() || slug == null || slug.isEmpty()) return null;
        return new HomeCard(v.deepCopy());
    }

    /** The view (a copy), as the store persists it. */
    public JsonObject toJson() {
        return view.deepCopy();
    }

    /** The fields (a copy), or null. */
    public JsonObject fields() {
        JsonElement f = view.get("fields");
        return f != null && f.isJsonObject() ? f.getAsJsonObject().deepCopy() : null;
    }

    public JsonElement visual() {
        JsonElement v = view.get("visual");
        return v != null ? v.deepCopy() : null;
    }

    /** The card with other fields (the scoreboard's overlay, an action's answer, an event's inline fields). */
    public HomeCard withFields(JsonObject fields, long dataRev, long updatedAt) {
        JsonObject v = view.deepCopy();
        if (fields != null) v.add("fields", fields.deepCopy());
        if (dataRev > 0) v.addProperty("data_rev", dataRev);
        if (updatedAt > 0) v.addProperty("updated_at", updatedAt);
        return new HomeCard(v);
    }

    /** The bot's name for people: its display name, else its username, else its id. */
    public String botName() {
        String d = Util.str(view, "bot_display_name");
        if (d != null && !d.trim().isEmpty()) return d.trim();
        String u = Util.str(view, "bot_username");
        if (u != null && !u.trim().isEmpty()) return u.trim();
        return bot;
    }

    /** When the data was last true (the stamp): a live card's check when newer, else the update. */
    public long dataTime() {
        return checkedAt > updatedAt ? checkedAt : updatedAt;
    }

    public boolean expired(long nowMs) {
        return expiresAt > 0 && expiresAt <= nowMs;
    }

    public HomeContent content() {
        return HomeContent.make(title, template, fields(), view.get("visual"));
    }

    public boolean isScoreboard() {
        return "scoreboard".equals(template);
    }

    /** {@code bot.slug} split: the bot id never has a dot, the slug may. Null when it is not one. */
    public static String[] splitId(String id) {
        int dot = id != null ? id.indexOf('.') : -1;
        if (dot <= 0 || dot == id.length() - 1) return null;
        return new String[]{id.substring(0, dot), id.substring(dot + 1)};
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof HomeCard && Util.toJson(Util.sorted(view)).equals(Util.toJson(Util.sorted(((HomeCard) o).view)));
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }
}
