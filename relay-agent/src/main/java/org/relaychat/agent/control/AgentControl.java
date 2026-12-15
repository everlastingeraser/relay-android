package org.relaychat.agent.control;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import org.relaychat.agent.wire.AgentCommand;
import org.relaychat.agent.wire.AgentResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Agent control's executor (docs/relay-agent-control.md; iOS {@code RelayAgentControl.run}): the plugin's
 * {@code ui_settings_list / _get / _set}, {@code ui_screen} and {@code ui_navigate}, with the result shapes iOS answers
 * (keys {@code ok}, {@code error}, {@code outcome} and each action's own). Pure: the app gives the registry's entries,
 * its chats, the screen, the busy state and the UI ({@link Host}); every host call may block (this runs on the agent
 * session's control lane, never on the main thread).
 */
public final class AgentControl {
    public static final String FEATURE = "app_control";

    /** One setting as this app reads and changes it. */
    public interface Entry {
        SettingsCatalog.Setting setting();

        /** The current value: Boolean, String or Integer; null for actions, pages or unknown. */
        Object read(AgentChats.Chat chat);

        /** Applies a checked value through the same code the Settings row runs; blocks until it applied (or failed). */
        Applied apply(SettingsCatalog.Input input, AgentChats.Chat chat);

        /** Options known only at run time (the agent bots); null: the catalog's. */
        List<SettingsCatalog.Option> options();

        /** Whether the row exists on this device now (two accounts, the cloud browser's availability). */
        boolean available();

        /** The setting that disables the row now, as Settings disables it (Night Mode under auto-night); null: enabled. */
        String blockedBy();
    }

    /** What an apply did. */
    public static final class Applied {
        public final String failure;
        public final boolean needsPerson;

        private Applied(String failure, boolean needsPerson) {
            this.failure = failure;
            this.needsPerson = needsPerson;
        }

        public static final Applied OK = new Applied(null, false);
        public static final Applied NEEDS_PERSON = new Applied(null, true);

        public static Applied failed(String reason) {
            return new Applied(reason != null ? reason : "failed", false);
        }
    }

    /** A resolved navigation: what the banner and the result call it, and how to go there. */
    public static final class Target {
        public final String title;
        /** Opens it on the main thread; true when it switched tabs. */
        public final Opener opener;
        public final String error;
        public final JsonObject extra;

        private Target(String title, Opener opener, String error, JsonObject extra) {
            this.title = title;
            this.opener = opener;
            this.error = error;
            this.extra = extra;
        }

        public static Target ready(String title, Opener opener) {
            return new Target(title, opener, null, null);
        }

        public static Target failed(String error, JsonObject extra) {
            return new Target(null, null, error, extra);
        }
    }

    public interface Opener {
        /** Main thread. True when it switched tabs (the «Вернуться» toast). */
        boolean open();
    }

    /** The app's side. */
    public interface Host {
        /** "ru" or "en": the app's language. */
        String lang();

        /** The registry's entry, or null when this app has no such setting. */
        Entry entry(String id);

        /** The person's chats (for {@code chat} references). */
        List<AgentChats.Chat> chats();

        /** Opens the setting's page with its row in view and flashing (the person's tap brings Telegram's confirm). */
        void openSetting(SettingsCatalog.Setting setting);

        /** The bot's conversation (its DM, or the agent's sheet) is in front: its changes need no toast. */
        boolean lookingAtAgent(String botUserId);

        /** «Виталик изменил: Ночной режим → Вкл · Отменить»; one toast per turn (a change while it is up updates it). */
        void changeToast(AgentCommand command, String text, Runnable undo, Runnable show);

        /** {@code ui_screen}: {@code {screen, tab, typing, in_call, lang, under?}}. */
        JsonObject screen();

        /** Resolves a route (nothing moves yet); blocking. */
        Target resolve(RelayRoute route);

        /** Why the person must not be moved now, or null; {@code originChannelId}: the DM the request came from. */
        String busy(String originChannelId);

        /** Telegram's in-app banner «Виталик: Открыть …»; a tap runs {@code open}. */
        void banner(AgentCommand command, String text, Opener open);

        /** Runs {@code opener} on the main thread; true when it switched tabs. */
        boolean open(Opener opener);

        /** «Виталик открыл: Town Square · Вернуться» after a jump that switched tabs: back opens the DM asked from. */
        void returnToast(AgentCommand command, String target);

        /** Waits for the screen to settle after a jump (the result's {@code screen}). */
        void settle();
    }

    private final Host host;

    public AgentControl(Host host) {
        this.host = host;
    }

    /** Runs one {@code ui_*} command; the result as the plugin passes it to the bot. */
    public AgentResult run(AgentCommand command) {
        JsonObject out;
        switch (command.action) {
            case "ui_settings_list":
                out = list(command.args);
                break;
            case "ui_settings_get":
                out = get(command.args);
                break;
            case "ui_settings_set":
                out = set(command);
                break;
            case "ui_screen": {
                out = host.screen();
                if (out == null) out = new JsonObject();
                out.addProperty("ok", true);
                out.addProperty("outcome", "screen");
                break;
            }
            case "ui_navigate":
                out = navigate(command);
                break;
            default:
                out = failure("unknown_action", "this client does not know " + command.action);
        }
        return toResult(out);
    }

    /** The JSON object as an {@link AgentResult}: {@code ok}, {@code error}, {@code outcome}, the rest in {@code extra}. */
    public static AgentResult toResult(JsonObject object) {
        JsonObject rest = object.deepCopy();
        boolean ok = rest.has("ok") && rest.get("ok").getAsBoolean();
        rest.remove("ok");
        String error = rest.has("error") ? rest.get("error").getAsString() : null;
        rest.remove("error");
        String outcome = rest.has("outcome") ? rest.get("outcome").getAsString() : (ok ? "done" : rest.has("detail") ? rest.get("detail").getAsString() : "failed");
        rest.remove("outcome");
        AgentResult r = new AgentResult(ok, outcome, error);
        r.extra = rest;
        return r;
    }

    static JsonObject failure(String error, String outcome) {
        JsonObject o = new JsonObject();
        o.addProperty("ok", false);
        o.addProperty("error", error);
        o.addProperty("outcome", outcome);
        return o;
    }

    private static String string(JsonObject args, String key) {
        JsonElement e = args.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString().trim() : "";
    }

    // MARK: Settings

    private List<SettingsCatalog.Option> options(Entry entry) {
        List<SettingsCatalog.Option> runtime = entry.options();
        return runtime != null ? runtime : entry.setting().options;
    }

    JsonObject describe(Entry entry, AgentChats.Chat chat, String lang) {
        SettingsCatalog.Setting d = entry.setting();
        JsonObject out = new JsonObject();
        out.addProperty("id", d.id);
        out.addProperty("section", d.section);
        out.addProperty("title", d.title(lang));
        out.addProperty("path", SettingsCatalog.path(d, lang));
        out.addProperty("type", d.kind.raw);
        out.addProperty("scope", d.scope.raw());
        out.addProperty("settable", d.settable && !d.destructive);
        out.addProperty("page", d.page);
        JsonArray platforms = new JsonArray();
        if (!SettingsCatalog.ANDROID_ONLY.contains(d.id)) platforms.add("ios");
        platforms.add("android");
        out.add("platforms", platforms);
        if (d.destructive) out.addProperty("destructive", true);
        if (d.perChat) out.addProperty("per_chat", true);
        List<SettingsCatalog.Option> opts = options(entry);
        if (!opts.isEmpty()) {
            JsonArray values = new JsonArray();
            for (SettingsCatalog.Option o : opts) {
                JsonObject v = new JsonObject();
                v.addProperty("value", o.value);
                v.addProperty("title", o.title(lang));
                values.add(v);
            }
            out.add("values", values);
        }
        if (d.min != null && d.max != null) {
            JsonObject range = new JsonObject();
            range.addProperty("min", d.min);
            range.addProperty("max", d.max);
            out.add("range", range);
        }
        String blocked = entry.blockedBy();
        if (blocked != null) {
            out.addProperty("enabled", false);
            out.addProperty("blocked_by", blocked);
        }
        if ((!d.perChat || chat != null) && d.kind != SettingsCatalog.Kind.ACTION && d.kind != SettingsCatalog.Kind.PAGE) {
            Object value = entry.read(chat);
            if (value != null) {
                out.add("value", json(value));
                out.addProperty("value_title", d.valueTitle(value, lang, opts));
            }
        }
        return out;
    }

    static JsonElement json(Object value) {
        if (value instanceof JsonElement) return (JsonElement) value;
        if (value instanceof Boolean) return new JsonPrimitive((Boolean) value);
        if (value instanceof Number) return new JsonPrimitive((Number) value);
        return new JsonPrimitive(String.valueOf(value));
    }

    JsonObject list(JsonObject args) {
        String lang = host.lang();
        String query = string(args, "query");
        String section = string(args, "section");
        JsonArray settings = new JsonArray();
        for (SettingsCatalog.Setting d : SettingsCatalog.ALL) {
            Entry entry = host.entry(d.id);
            if (entry == null || !entry.available()) continue;
            if (!section.isEmpty() && !d.section.equals(section)) continue;
            if (!query.isEmpty() && !d.matches(query)) continue;
            settings.add(describe(entry, null, lang));
        }
        JsonArray pages = new JsonArray();
        if (section.isEmpty() || section.equals("pages")) {
            String q = SettingsCatalog.fold(query);
            for (SettingsCatalog.Page p : SettingsCatalog.PAGES) {
                if (!q.isEmpty() && !SettingsCatalog.fold(p.ru + " " + p.en + " " + p.id).contains(q)) continue;
                JsonObject o = new JsonObject();
                o.addProperty("id", p.id);
                o.addProperty("title", p.title(lang));
                pages.add(o);
            }
        }
        JsonObject out = new JsonObject();
        out.addProperty("ok", true);
        out.addProperty("outcome", "listed");
        out.add("settings", settings);
        out.add("pages", pages);
        out.addProperty("lang", lang);
        return out;
    }

    /** The chat a per-chat setting names: [chat] or [null, problem]. */
    private Object[] resolveChat(JsonObject args) {
        String reference = string(args, "chat");
        if (reference.isEmpty()) return new Object[]{null, null};
        List<AgentChats.Chat> found = AgentChats.match(host.chats(), reference);
        if (found.isEmpty()) {
            return new Object[]{null, failure("not_found", "no chat «" + reference + "» here")};
        }
        if (found.size() > 1) {
            JsonObject problem = failure("ambiguous", "several chats match «" + reference + "»");
            problem.add("candidates", candidates(found));
            return new Object[]{null, problem};
        }
        return new Object[]{found.get(0), null};
    }

    static JsonArray candidates(List<AgentChats.Chat> found) {
        JsonArray a = new JsonArray();
        for (int i = 0; i < found.size() && i < 5; i++) {
            AgentChats.Chat c = found.get(i);
            JsonObject o = new JsonObject();
            o.addProperty("title", c.title);
            o.addProperty("channel", c.channelId);
            o.addProperty("handle", c.handle);
            a.add(o);
        }
        return a;
    }

    private static JsonObject chatJson(AgentChats.Chat chat) {
        JsonObject o = new JsonObject();
        o.addProperty("title", chat.title);
        o.addProperty("channel", chat.channelId);
        return o;
    }

    JsonObject get(JsonObject args) {
        String lang = host.lang();
        Object[] resolved = resolveChat(args);
        if (resolved[1] != null) return (JsonObject) resolved[1];
        AgentChats.Chat chat = (AgentChats.Chat) resolved[0];
        JsonArray values = new JsonArray();
        JsonArray unknown = new JsonArray();
        JsonElement ids = args.get("ids");
        if (ids != null && ids.isJsonArray()) {
            for (JsonElement e : ids.getAsJsonArray()) {
                if (!e.isJsonPrimitive()) continue;
                String id = e.getAsString();
                Entry entry = host.entry(id);
                if (entry == null || !entry.available()) {
                    unknown.add(id);
                    continue;
                }
                if (entry.setting().perChat && chat == null) {
                    JsonObject o = new JsonObject();
                    o.addProperty("id", id);
                    o.addProperty("error", "chat_required");
                    values.add(o);
                    continue;
                }
                values.add(describe(entry, chat, lang));
            }
        }
        JsonObject out = new JsonObject();
        out.addProperty("ok", true);
        out.addProperty("outcome", "read");
        out.add("settings", values);
        if (unknown.size() > 0) out.add("unknown", unknown);
        if (chat != null) out.add("chat", chatJson(chat));
        return out;
    }

    JsonObject set(AgentCommand command) {
        JsonObject args = command.args;
        String lang = host.lang();
        String id = string(args, "id");
        final Entry entry = host.entry(id);
        if (entry == null || !entry.available()) {
            return failure("unknown_setting", "no setting " + id + " on this device");
        }
        final SettingsCatalog.Setting d = entry.setting();
        Object[] resolved = resolveChat(args);
        if (resolved[1] != null) return (JsonObject) resolved[1];
        final AgentChats.Chat chat = (AgentChats.Chat) resolved[0];
        if (d.perChat && chat == null) {
            return failure("chat_required", id + " needs chat");
        }
        if (d.destructive || !d.settable) {
            // Irreversible, or the person's own (the passcode): open the row; their tap brings Telegram's confirm.
            host.openSetting(d);
            JsonObject out = failure("needs_person", "opened " + SettingsCatalog.path(d, lang) + " for the person");
            out.addProperty("path", SettingsCatalog.path(d, lang));
            return out;
        }
        String blocked = entry.blockedBy();
        if (blocked != null) {
            JsonObject out = failure("blocked_by", "the row is disabled while " + blocked + " holds it");
            out.addProperty("blocked_by", blocked);
            return out;
        }
        final Object previous = entry.read(chat);
        JsonElement raw = d.relative(args.get("value"), previous);
        List<SettingsCatalog.Option> opts = options(entry);
        SettingsCatalog.Coerced coerced = d.coerce(raw, entry.options());
        if (!coerced.ok()) {
            if (coerced.notSettable) return failure("needs_person", "not settable here");
            JsonObject out = failure("bad_value", "allowed: " + coerced.badValue);
            JsonArray values = new JsonArray();
            for (SettingsCatalog.Option o : opts) values.add(o.value);
            if (values.size() > 0) out.add("values", values);
            if (d.min != null && d.max != null) {
                JsonObject range = new JsonObject();
                range.addProperty("min", d.min);
                range.addProperty("max", d.max);
                out.add("range", range);
            }
            return out;
        }
        SettingsCatalog.Input input = coerced.input;
        JsonObject result = new JsonObject();
        result.addProperty("id", id);
        result.addProperty("title", d.title(lang));
        result.addProperty("path", SettingsCatalog.path(d, lang));
        result.add("value", input.json());
        result.addProperty("value_title", d.valueTitle(input.value(), lang, opts));
        if (previous != null) {
            result.add("previous", json(previous));
            result.addProperty("previous_title", d.valueTitle(previous, lang, opts));
        }
        if (chat != null) result.add("chat", chatJson(chat));
        if (previous != null && same(previous, input.value())) {
            result.addProperty("ok", true);
            result.addProperty("unchanged", true);
            result.addProperty("outcome", "unchanged");
            result.addProperty("toast", false);
            return result;
        }
        Applied applied = entry.apply(input, chat);
        if (applied.needsPerson) {
            host.openSetting(d);
            return failure("needs_person", "opened the row for the person");
        }
        if (applied.failure != null) {
            if (applied.failure.startsWith("row_disabled")) {
                JsonObject out = failure("blocked_by", applied.failure);
                out.addProperty("blocked_by", applied.failure);
                return out;
            }
            return failure("failed", applied.failure);
        }
        Object after = entry.read(chat);
        Object shown = after != null ? after : input.value();
        if (after != null) {
            result.add("value", json(after));
            result.addProperty("value_title", d.valueTitle(after, lang, opts));
        }
        boolean toast = !host.lookingAtAgent(command.botUserId);
        result.addProperty("toast", toast);
        if (toast) {
            final SettingsCatalog.Input back = previous != null ? SettingsCatalog.Input.from(previous, d.kind) : null;
            Runnable undo = new Runnable() {
                @Override
                public void run() {
                    if (back != null) entry.apply(back, chat);
                }
            };
            Runnable show = new Runnable() {
                @Override
                public void run() {
                    host.openSetting(d);
                }
            };
            String subject = chat != null ? chat.title : d.title(lang);
            host.changeToast(command, subject + " → " + d.valueTitle(shown, lang, opts), undo, show);
        }
        result.addProperty("ok", true);
        result.addProperty("outcome", "changed");
        return result;
    }

    static boolean same(Object a, Object b) {
        if (a instanceof JsonPrimitive) a = SettingsCatalog.unwrap((JsonPrimitive) a);
        if (b instanceof JsonPrimitive) b = SettingsCatalog.unwrap((JsonPrimitive) b);
        if (a instanceof Number && b instanceof Number) return ((Number) a).longValue() == ((Number) b).longValue();
        return a != null && a.equals(b);
    }

    // MARK: Navigation

    JsonObject navigate(AgentCommand command) {
        JsonElement routeJson = command.args.get("route");
        RelayRoute.Parsed parsed = RelayRoute.parse(routeJson != null && routeJson.isJsonObject() ? routeJson.getAsJsonObject() : new JsonObject());
        if (!parsed.ok()) {
            String detail = parsed.error.kind.equals("unknown_destination") ? "no destination " + parsed.error.detail
                    : parsed.error.kind.equals("missing_field") ? "needs " + parsed.error.detail : "bad route";
            return failure("bad_route", detail);
        }
        RelayRoute route = parsed.route;
        String link = route.url();
        if (route.to == RelayRoute.Destination.BACK) {
            JsonObject out = failure("bad_route", "back is not a destination");
            out.addProperty("link", link);
            return out;
        }
        // Resolve first: nothing moves for a route that leads nowhere.
        Target target = host.resolve(route);
        if (target == null || target.opener == null) {
            String error = target != null && target.error != null ? target.error : "not_found";
            JsonObject out = failure(error, error);
            out.addProperty("link", link);
            if (target != null && target.extra != null) {
                for (Map.Entry<String, JsonElement> e : target.extra.entrySet()) out.add(e.getKey(), e.getValue());
            }
            return out;
        }
        String reason = host.busy(command.channelId);
        if (reason != null) {
            String text = ("ru".equals(host.lang()) ? "Открыть: " : "Open: ") + target.title;
            host.banner(command, text, target.opener);
            JsonObject out = new JsonObject();
            out.addProperty("ok", true);
            out.addProperty("outcome", "banner");
            out.addProperty("busy", reason);
            out.addProperty("target", target.title);
            out.addProperty("link", link);
            return out;
        }
        boolean switchedTab = host.open(target.opener);
        if (switchedTab) host.returnToast(command, target.title);
        JsonObject out = new JsonObject();
        out.addProperty("ok", true);
        out.addProperty("outcome", "opened");
        out.addProperty("target", target.title);
        out.addProperty("link", link);
        host.settle();
        JsonObject screen = host.screen();
        if (screen != null && screen.has("screen")) out.add("screen", screen.get("screen"));
        return out;
    }

    /** The bad values' list as the result carries it (tests). */
    static List<String> valuesOf(JsonObject out) {
        List<String> v = new ArrayList<String>();
        if (out.has("values")) for (JsonElement e : out.getAsJsonArray("values")) v.add(e.getAsString());
        return v;
    }
}
