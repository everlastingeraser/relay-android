package org.relaychat.agent.browserkit;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The person's favourite sites (docs/relay-browser-v2.md, D6; iOS {@code RelayBrowserFavorites}): Relay's own ordered
 * list, local only (Android: {@code SharedPreferences}, as JSON). Starts empty (review 12): only sites the person chose;
 * one per host; at most {@link #LIMIT}.
 */
public final class BrowserFavorites {
    public static final int LIMIT = 24;

    public static final class Item {
        public final String url;
        public final String title;

        public Item(String url, String title) {
            this.url = url != null ? url : "";
            this.title = title != null ? title : "";
        }
    }

    private final List<Item> items = new ArrayList<Item>();

    public List<Item> items() {
        return Collections.unmodifiableList(new ArrayList<Item>(items));
    }

    public boolean contains(String url) {
        String host = AgentStepPhrase.siteOf(url);
        if (host.isEmpty()) return false;
        for (Item i : items) if (AgentStepPhrase.siteOf(i.url).equals(host)) return true;
        return false;
    }

    /** Adds a site at the end (one per host; the newest title and address win); false when it is no site or the list is full. */
    public boolean add(String url, String title) {
        String host = AgentStepPhrase.siteOf(url);
        if (!StartPageModel.isWebSite(url) || host.isEmpty()) return false;
        for (int i = 0; i < items.size(); i++) {
            if (AgentStepPhrase.siteOf(items.get(i).url).equals(host)) {
                items.set(i, new Item(url, title));
                return true;
            }
        }
        if (items.size() >= LIMIT) return false;
        items.add(new Item(url, title));
        return true;
    }

    public void remove(String url) {
        String host = AgentStepPhrase.siteOf(url);
        for (int i = items.size() - 1; i >= 0; i--) {
            if (AgentStepPhrase.siteOf(items.get(i).url).equals(host)) items.remove(i);
        }
    }

    public void clear() {
        items.clear();
    }

    public List<StartPageModel.Site> sites() {
        List<StartPageModel.Site> out = new ArrayList<StartPageModel.Site>();
        for (Item i : items) out.add(new StartPageModel.Site(i.url, i.title));
        return out;
    }

    public String toJson() {
        JsonArray a = new JsonArray();
        for (Item i : items) {
            JsonObject o = new JsonObject();
            o.addProperty("url", i.url);
            o.addProperty("title", i.title);
            a.add(o);
        }
        return a.toString();
    }

    /** The stored list; empty for nothing or anything unreadable. */
    public static BrowserFavorites fromJson(String json) {
        BrowserFavorites f = new BrowserFavorites();
        if (json == null || json.isEmpty()) return f;
        try {
            JsonElement e = JsonParser.parseString(json);
            if (!e.isJsonArray()) return f;
            for (JsonElement x : e.getAsJsonArray()) {
                if (!x.isJsonObject()) continue;
                JsonObject o = x.getAsJsonObject();
                String url = o.has("url") && o.get("url").isJsonPrimitive() ? o.get("url").getAsString() : "";
                String title = o.has("title") && o.get("title").isJsonPrimitive() ? o.get("title").getAsString() : "";
                f.add(url, title);
            }
        } catch (RuntimeException ignore) {
            // unreadable: empty
        }
        return f;
    }
}
