package org.relaychat.agent.control;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A place in Relay the agent ({@code ui_navigate}) or a link ({@code relay://go?...}) takes the person to
 * (docs/relay-agent-control.md, "(b) Navigation"; iOS {@code RelayBrowserKit.RelayRoute}). One model for both, so a
 * route the bot sends and the link it prints open the same screen.
 *
 * <p>Link form: {@code relay://go?to=<destination>&<field>=<value>...}, fields as in the JSON route. Pure: the executor
 * that opens it lives in the app ({@code org.telegram.relay.agent.RelayAgentNavigation}).
 */
public final class RelayRoute {
    public enum Destination {
        CHATS, CHAT, THREAD, MESSAGE, PROFILE, SETTINGS, HUB, APPS, APP, BROWSER, SEARCH, FOLDER, AGENT, BACK;

        public String raw() {
            return name().toLowerCase(Locale.ROOT);
        }

        public static Destination of(String raw) {
            if (raw == null) return null;
            String key = raw.trim().toLowerCase(Locale.ROOT);
            for (Destination d : values()) {
                if (d.raw().equals(key)) return d;
            }
            return null;
        }
    }

    /** The fields a route may carry, in the link's fixed order (Hermes's {@code route_link} prints the same order). */
    public static final List<String> FIELD_NAMES = Collections.unmodifiableList(Arrays.asList(
            "channel", "post", "user", "page", "setting", "app", "url", "query", "folder", "team"));

    public final Destination to;
    /** channel (id, ~name or @user), post, user (id or @username), page, setting, app, url, query, folder, team. */
    public final Map<String, String> fields;

    public RelayRoute(Destination to, Map<String, String> fields) {
        this.to = to;
        Map<String, String> kept = new LinkedHashMap<String, String>();
        if (fields != null) {
            for (String name : FIELD_NAMES) {
                String v = fields.get(name);
                if (v != null && !v.isEmpty()) kept.put(name, v);
            }
        }
        this.fields = Collections.unmodifiableMap(kept);
    }

    public RelayRoute(Destination to) {
        this(to, null);
    }

    public String get(String field) {
        return fields.get(field);
    }

    /** Why a route was refused. */
    public static final class ParseError {
        /** {@code unknown_destination}, {@code missing_field}, {@code bad_url}. */
        public final String kind;
        /** The destination asked for, or the fields one of which was needed ("post|query"). */
        public final String detail;

        ParseError(String kind, String detail) {
            this.kind = kind;
            this.detail = detail;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof ParseError && ((ParseError) o).kind.equals(kind) && ((ParseError) o).detail.equals(detail);
        }

        @Override
        public int hashCode() {
            return kind.hashCode() * 31 + detail.hashCode();
        }

        @Override
        public String toString() {
            return kind + "(" + detail + ")";
        }
    }

    /** A route or the reason it is not one. */
    public static final class Parsed {
        public final RelayRoute route;
        public final ParseError error;

        Parsed(RelayRoute route, ParseError error) {
            this.route = route;
            this.error = error;
        }

        public boolean ok() {
            return route != null;
        }
    }

    /** The fields one of which a destination needs. */
    public static List<String> requiredFields(Destination to) {
        switch (to) {
            case CHAT: return Arrays.asList("channel", "user", "query");
            case THREAD: return Arrays.asList("post", "query");
            case MESSAGE: return Collections.singletonList("post");
            case PROFILE: return Collections.singletonList("user");
            case APP: return Collections.singletonList("app");
            case BROWSER: return Collections.singletonList("url");
            case SEARCH: return Collections.singletonList("query");
            case FOLDER: return Collections.singletonList("folder");
            default: return Collections.emptyList();
        }
    }

    /** A route from the command's JSON ({@code {"to": "thread", "post": "..."}}); numbers and bools become strings. */
    public static Parsed parse(JsonObject json) {
        String raw = "";
        if (json != null && json.has("to") && json.get("to").isJsonPrimitive()) {
            raw = json.get("to").getAsString().trim().toLowerCase(Locale.ROOT);
        }
        Destination to = Destination.of(raw);
        if (to == null) {
            return new Parsed(null, new ParseError("unknown_destination", raw));
        }
        Map<String, String> fields = new LinkedHashMap<String, String>();
        for (String name : FIELD_NAMES) {
            JsonElement e = json.get(name);
            if (e == null || !e.isJsonPrimitive()) continue;
            JsonPrimitive p = e.getAsJsonPrimitive();
            String text = p.isNumber() ? numberText(p) : p.getAsString().trim();
            if (!text.isEmpty()) fields.put(name, text);
        }
        return validated(new RelayRoute(to, fields));
    }

    private static String numberText(JsonPrimitive p) {
        double d = p.getAsDouble();
        if (d == Math.rint(d) && Math.abs(d) < 1e15) return String.valueOf((long) d);
        return p.getAsString();
    }

    /** A route from a relay://go link; null when the URL is not one (another relay:// host is someone else's). */
    public static Parsed parseUrl(String url) {
        if (url == null) return null;
        String s = url.trim();
        int colon = s.indexOf(':');
        if (colon <= 0 || !s.substring(0, colon).equalsIgnoreCase("relay")) return null;
        String rest = s.substring(colon + 1);
        if (!rest.startsWith("//")) return null;
        rest = rest.substring(2);
        int end = rest.length();
        for (char c : new char[]{'/', '?', '#'}) {
            int i = rest.indexOf(c);
            if (i >= 0 && i < end) end = i;
        }
        String host = rest.substring(0, end);
        if (!host.equalsIgnoreCase("go")) return null;
        String tail = rest.substring(end);
        int q = tail.indexOf('?');
        JsonObject json = new JsonObject();
        if (q >= 0) {
            String query = tail.substring(q + 1);
            int hash = query.indexOf('#');
            if (hash >= 0) query = query.substring(0, hash);
            for (String pair : query.split("&")) {
                if (pair.isEmpty()) continue;
                int eq = pair.indexOf('=');
                String name = decode(eq >= 0 ? pair.substring(0, eq) : pair);
                String value = eq >= 0 ? decode(pair.substring(eq + 1)) : null;
                if (name == null || (eq >= 0 && value == null)) {
                    return new Parsed(null, new ParseError("bad_url", url));
                }
                if (value == null) continue;
                json.addProperty(name, value);
            }
        }
        return parse(json);
    }

    /** Percent-decoding only ("+" stays "+": the link's encoder escapes it). Null for a broken escape. */
    private static String decode(String s) {
        try {
            return URLDecoder.decode(s.replace("+", "%2B"), "UTF-8");
        } catch (IllegalArgumentException | UnsupportedEncodingException e) {
            return null;
        }
    }

    private static Parsed validated(RelayRoute route) {
        List<String> needs = requiredFields(route.to);
        if (!needs.isEmpty()) {
            boolean any = false;
            for (String n : needs) any |= route.fields.containsKey(n);
            if (!any) {
                StringBuilder b = new StringBuilder();
                for (String n : needs) {
                    if (b.length() > 0) b.append('|');
                    b.append(n);
                }
                return new Parsed(null, new ParseError("missing_field", b.toString()));
            }
        }
        if (route.to == Destination.BROWSER) {
            String lower = route.get("url").toLowerCase(Locale.ROOT);
            if (!(lower.startsWith("http://") || lower.startsWith("https://"))) {
                return new Parsed(null, new ParseError("missing_field", "url"));
            }
        }
        return new Parsed(route, null);
    }

    private static final String UNRESERVED = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~";

    /** Strict percent-encoding: "&", "=" and "+" inside a value must not split it. */
    static String encode(String s) {
        StringBuilder out = new StringBuilder();
        byte[] bytes = s.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        for (byte b : bytes) {
            int c = b & 0xff;
            if (c < 128 && UNRESERVED.indexOf(c) >= 0) {
                out.append((char) c);
            } else {
                out.append('%').append(Character.toUpperCase(Character.forDigit(c >> 4, 16))).append(Character.toUpperCase(Character.forDigit(c & 15, 16)));
            }
        }
        return out.toString();
    }

    /** The relay://go link for this route (fields in a fixed order). */
    public String url() {
        StringBuilder b = new StringBuilder("relay://go?to=").append(to.raw());
        for (String name : FIELD_NAMES) {
            String v = fields.get(name);
            if (v != null) b.append('&').append(name).append('=').append(encode(v));
        }
        return b.toString();
    }

    public JsonObject json() {
        JsonObject o = new JsonObject();
        o.addProperty("to", to.raw());
        for (Map.Entry<String, String> e : fields.entrySet()) o.addProperty(e.getKey(), e.getValue());
        return o;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof RelayRoute && ((RelayRoute) o).to == to && ((RelayRoute) o).fields.equals(fields);
    }

    @Override
    public int hashCode() {
        return to.hashCode() * 31 + fields.hashCode();
    }

    @Override
    public String toString() {
        return url();
    }
}
