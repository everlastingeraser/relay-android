package org.relaychat.agent.control;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.Test;
import org.relaychat.agent.wire.AgentCommand;
import org.relaychat.agent.wire.AgentResult;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The executor's results (docs/relay-agent-control.md, AC-SET-F1…F11, AC-NAV-F4/F7/F9; shapes as iOS RelayAgentControl):
 * set with toast and Undo, unchanged, blocked_by, needs_person, bad_value, unknown_setting, per-chat chat_required /
 * not_found / ambiguous, list in RU and EN, navigate opened / banner / bad_route / not_found.
 */
public class AgentControlTest {
    /** A setting kept in memory. */
    static final class MemEntry implements AgentControl.Entry {
        final SettingsCatalog.Setting setting;
        Object value;
        String blockedBy;
        boolean available = true;
        int applies;
        final Map<String, Object> perChat = new HashMap<String, Object>();

        MemEntry(String id, Object value) {
            this.setting = SettingsCatalog.setting(id);
            this.value = value;
        }

        @Override public SettingsCatalog.Setting setting() { return setting; }
        @Override public Object read(AgentChats.Chat chat) { return chat != null ? perChat.get(chat.channelId) : value; }
        @Override public AgentControl.Applied apply(SettingsCatalog.Input input, AgentChats.Chat chat) {
            applies++;
            if (chat != null) perChat.put(chat.channelId, input.value());
            else value = input.value();
            return AgentControl.Applied.OK;
        }
        @Override public List<SettingsCatalog.Option> options() { return null; }
        @Override public boolean available() { return available; }
        @Override public String blockedBy() { return blockedBy; }
    }

    static final class Host implements AgentControl.Host {
        String lang = "ru";
        final Map<String, MemEntry> entries = new HashMap<String, MemEntry>();
        final List<String> opened = new ArrayList<String>();
        final List<String> toasts = new ArrayList<String>();
        final List<Runnable> undos = new ArrayList<Runnable>();
        final List<String> banners = new ArrayList<String>();
        boolean lookingAtAgent;
        String busy;
        int opens;
        String lastBusyOrigin;

        Host add(MemEntry e) {
            entries.put(e.setting.id, e);
            return this;
        }

        @Override public String lang() { return lang; }
        @Override public AgentControl.Entry entry(String id) { return entries.get(id); }
        @Override public List<AgentChats.Chat> chats() { return AgentChatsAndBusyTest.ALL; }
        @Override public void openSetting(SettingsCatalog.Setting setting) { opened.add(setting.id); }
        @Override public boolean lookingAtAgent(String botUserId) { return lookingAtAgent; }
        @Override public void changeToast(AgentCommand command, String text, Runnable undo, Runnable show) {
            toasts.add(command.botDisplayName + ": " + text);
            undos.add(undo);
        }
        @Override public JsonObject screen() {
            return JsonParser.parseString("{\"screen\":{\"kind\":\"chats\"},\"tab\":\"chats\",\"typing\":false,\"in_call\":false,\"lang\":\"" + lang + "\"}").getAsJsonObject();
        }
        @Override public AgentControl.Target resolve(RelayRoute route) {
            if (route.to == RelayRoute.Destination.SETTINGS && "nope".equals(route.get("page"))) {
                return AgentControl.Target.failed("not_found", null);
            }
            if (route.to == RelayRoute.Destination.THREAD && route.get("query") != null) {
                JsonObject extra = new JsonObject();
                extra.add("candidates", AgentControl.candidates(AgentChats.match(chats(), "план")));
                return AgentControl.Target.failed("ambiguous", extra);
            }
            return AgentControl.Target.ready("Town Square", new AgentControl.Opener() {
                @Override
                public boolean open() {
                    opens++;
                    return true;
                }
            });
        }
        @Override public String busy(String originChannelId) {
            lastBusyOrigin = originChannelId;
            return busy;
        }
        @Override public void banner(AgentCommand command, String text, AgentControl.Opener open) { banners.add(text); }
        @Override public boolean open(AgentControl.Opener opener) { return opener.open(); }
        @Override public void returnToast(AgentCommand command, String target) { toasts.add("back: " + target); }
        @Override public void settle() { }
    }

    static AgentCommand cmd(String action, String args) {
        return new AgentCommand("id-" + System.nanoTime(), action, JsonParser.parseString(args).getAsJsonObject(), "bot-v", "vitalik",
                "Виталик", "d2", Long.MAX_VALUE, 2, null);
    }

    static JsonObject run(Host host, String action, String args) {
        AgentResult r = new AgentControl(host).run(cmd(action, args));
        return r.toJson();
    }

    private static String s(JsonObject o, String key) {
        return o.has(key) ? o.get(key).getAsString() : null;
    }

    @Test
    public void setNightModeShowsOneToastAndUndoRestores() {
        Host host = new Host();
        MemEntry night = new MemEntry("appearance.night_mode", false);
        host.add(night);
        JsonObject r = run(host, "ui_settings_set", "{\"id\":\"appearance.night_mode\",\"value\":\"вкл\"}");
        assertTrue(r.toString(), r.get("ok").getAsBoolean());
        assertEquals("changed", s(r, "outcome"));
        assertEquals(true, r.get("value").getAsBoolean());
        assertEquals("Вкл", s(r, "value_title"));
        assertEquals(false, r.get("previous").getAsBoolean());
        assertEquals("Выкл", s(r, "previous_title"));
        assertEquals("Ночной режим", s(r, "title"));
        assertEquals("Настройки › Настройки чатов › Ночной режим", s(r, "path"));
        assertTrue(r.get("toast").getAsBoolean());
        assertEquals("[Виталик: Ночной режим → Вкл]", host.toasts.toString());
        host.undos.get(0).run();
        assertEquals(false, night.value);
        // Again with the same value: unchanged, no toast.
        night.value = true;
        JsonObject again = run(host, "ui_settings_set", "{\"id\":\"appearance.night_mode\",\"value\":true}");
        assertTrue(again.get("unchanged").getAsBoolean());
        assertFalse(again.get("toast").getAsBoolean());
        assertEquals(1, host.toasts.size());
    }

    @Test
    public void noToastWhileTheAgentsConversationIsInFront() {
        Host host = new Host();
        host.lookingAtAgent = true;
        host.add(new MemEntry("appearance.text_size", 16));
        JsonObject r = run(host, "ui_settings_set", "{\"id\":\"appearance.text_size\",\"value\":\"larger\"}");
        assertEquals(17, r.get("value").getAsInt());
        assertEquals(16, r.get("previous").getAsInt());
        assertFalse(r.get("toast").getAsBoolean());
        assertTrue(host.toasts.isEmpty());
    }

    @Test
    public void refusals() {
        Host host = new Host();
        MemEntry night = new MemEntry("appearance.night_mode", false);
        night.blockedBy = "appearance.auto_night";
        host.add(night).add(new MemEntry("appearance.text_size", 16)).add(new MemEntry("storage.clear_cache", null))
                .add(new MemEntry("chat.mute", null)).add(new MemEntry("privacy.passcode", null));
        JsonObject blocked = run(host, "ui_settings_set", "{\"id\":\"appearance.night_mode\",\"value\":false}");
        assertEquals("blocked_by", s(blocked, "error"));
        assertEquals("appearance.auto_night", s(blocked, "blocked_by"));
        assertEquals(0, night.applies);

        assertEquals("unknown_setting", s(run(host, "ui_settings_set", "{\"id\":\"appearance.nope\",\"value\":1}"), "error"));
        JsonObject bad = run(host, "ui_settings_set", "{\"id\":\"appearance.text_size\",\"value\":\"huge\"}");
        assertEquals("bad_value", s(bad, "error"));
        assertEquals(12, bad.getAsJsonObject("range").get("min").getAsInt());

        JsonObject clear = run(host, "ui_settings_set", "{\"id\":\"storage.clear_cache\",\"value\":\"run\"}");
        assertEquals("needs_person", s(clear, "error"));
        assertEquals("Настройки › Память › Очистить кэш", s(clear, "path"));
        assertEquals("needs_person", s(run(host, "ui_settings_set", "{\"id\":\"privacy.passcode\",\"value\":true}"), "error"));
        assertEquals("[storage.clear_cache, privacy.passcode]", host.opened.toString());

        assertEquals("chat_required", s(run(host, "ui_settings_set", "{\"id\":\"chat.mute\",\"value\":\"1h\"}"), "error"));
        assertEquals("not_found", s(run(host, "ui_settings_set", "{\"id\":\"chat.mute\",\"value\":\"1h\",\"chat\":\"~no-such\"}"), "error"));
        JsonObject amb = run(host, "ui_settings_set", "{\"id\":\"chat.mute\",\"value\":\"1h\",\"chat\":\"план\"}");
        assertEquals("ambiguous", s(amb, "error"));
        assertEquals(2, amb.getAsJsonArray("candidates").size());
        assertTrue(host.toasts.isEmpty());
    }

    @Test
    public void perChatMuteNamesTheChat() {
        Host host = new Host();
        MemEntry mute = new MemEntry("chat.mute", null);
        mute.perChat.put("c1", "off");
        host.add(mute);
        JsonObject r = run(host, "ui_settings_set", "{\"id\":\"chat.mute\",\"value\":\"1h\",\"chat\":\"~town-square\"}");
        assertTrue(r.toString(), r.get("ok").getAsBoolean());
        assertEquals("Town Square", r.getAsJsonObject("chat").get("title").getAsString());
        assertEquals("[Виталик: Town Square → Без звука на 1 час]", host.toasts.toString());
        JsonObject get = run(host, "ui_settings_get", "{\"ids\":[\"chat.mute\",\"appearance.nope\"],\"chat\":\"c1\"}");
        assertEquals("1h", get.getAsJsonArray("settings").get(0).getAsJsonObject().get("value").getAsString());
        assertEquals("appearance.nope", get.getAsJsonArray("unknown").get(0).getAsString());
        JsonObject noChat = run(host, "ui_settings_get", "{\"ids\":[\"chat.mute\"]}");
        assertEquals("chat_required", noChat.getAsJsonArray("settings").get(0).getAsJsonObject().get("error").getAsString());
    }

    @Test
    public void listInBothLanguages() {
        Host host = new Host();
        host.add(new MemEntry("appearance.night_mode", false)).add(new MemEntry("appearance.text_size", 16));
        MemEntry gone = new MemEntry("notifications.all_accounts", true);
        gone.available = false;
        host.add(gone);
        JsonObject ru = run(host, "ui_settings_list", "{\"query\":\"тёмная\"}");
        assertEquals(1, ru.getAsJsonArray("settings").size());
        JsonObject night = ru.getAsJsonArray("settings").get(0).getAsJsonObject();
        assertEquals("appearance.night_mode", s(night, "id"));
        assertEquals("Ночной режим", s(night, "title"));
        assertEquals("bool", s(night, "type"));
        assertEquals("[\"ios\",\"android\"]", night.get("platforms").toString());
        host.lang = "en";
        JsonObject en = run(host, "ui_settings_list", "{\"query\":\"тёмная\"}");
        assertEquals("Night Mode", s(en.getAsJsonArray("settings").get(0).getAsJsonObject(), "title"));
        JsonObject all = run(host, "ui_settings_list", "{}");
        assertEquals("unavailable rows are not listed", 2, all.getAsJsonArray("settings").size());
        assertTrue(all.getAsJsonArray("pages").size() > 10);
        JsonObject size = all.getAsJsonArray("settings").get(1).getAsJsonObject();
        assertEquals("int", s(size, "type"));
        assertEquals(30, size.getAsJsonObject("range").get("max").getAsInt());
    }

    @Test
    public void navigateOpensOrShowsTheBanner() {
        Host host = new Host();
        JsonObject opened = run(host, "ui_navigate", "{\"route\":{\"to\":\"chat\",\"channel\":\"~town-square\"}}");
        assertTrue(opened.toString(), opened.get("ok").getAsBoolean());
        assertEquals("opened", s(opened, "outcome"));
        assertEquals("relay://go?to=chat&channel=~town-square", s(opened, "link"));
        assertEquals("chats", opened.getAsJsonObject("screen").get("kind").getAsString());
        assertEquals("[back: Town Square]", host.toasts.toString());
        assertEquals("d2", host.lastBusyOrigin);
        assertEquals(1, host.opens);

        host.busy = "typing";
        JsonObject banner = run(host, "ui_navigate", "{\"route\":{\"to\":\"chat\",\"channel\":\"~town-square\"}}");
        assertEquals("banner", s(banner, "outcome"));
        assertEquals("typing", s(banner, "busy"));
        assertEquals("Town Square", s(banner, "target"));
        assertEquals("[Открыть: Town Square]", host.banners.toString());
        assertEquals("nothing moved", 1, host.opens);

        assertEquals("bad_route", s(run(host, "ui_navigate", "{\"route\":{\"to\":\"moon\"}}"), "error"));
        assertEquals("bad_route", s(run(host, "ui_navigate", "{\"route\":{\"to\":\"back\"}}"), "error"));
        JsonObject nope = run(host, "ui_navigate", "{\"route\":{\"to\":\"settings\",\"page\":\"nope\"}}");
        assertEquals("not_found", s(nope, "error"));
        assertEquals("relay://go?to=settings&page=nope", s(nope, "link"));
        JsonObject amb = run(host, "ui_navigate", "{\"route\":{\"to\":\"thread\",\"query\":\"план\"}}");
        assertEquals("ambiguous", s(amb, "error"));
        assertEquals(2, amb.getAsJsonArray("candidates").size());
        assertEquals(1, host.opens);
    }

    @Test
    public void screenAndUnknownAction() {
        Host host = new Host();
        JsonObject screen = run(host, "ui_screen", "{}");
        assertTrue(screen.get("ok").getAsBoolean());
        assertEquals("chats", screen.getAsJsonObject("screen").get("kind").getAsString());
        assertNull(screen.get("error"));
        assertEquals("unknown_action", s(run(host, "ui_dance", "{}"), "error"));
    }
}
