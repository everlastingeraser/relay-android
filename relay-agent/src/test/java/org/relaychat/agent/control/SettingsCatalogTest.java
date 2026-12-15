package org.relaychat.agent.control;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import org.junit.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * The settings catalog (docs/relay-agent-control.md, "(a)", "(e)"; iOS RelayAgentControlTests.RelaySettingsCatalogTests):
 * coercion, the list query in both languages, paths, value titles, and the ids shared with iOS
 * ({@code control/settings_catalog.json} is the iOS vectors file, copied as is).
 */
public class SettingsCatalogTest {
    private static SettingsCatalog.Setting d(String id) {
        SettingsCatalog.Setting s = SettingsCatalog.setting(id);
        assertNotNull(id, s);
        return s;
    }

    private static JsonPrimitive p(Object o) {
        if (o instanceof Boolean) return new JsonPrimitive((Boolean) o);
        if (o instanceof Number) return new JsonPrimitive((Number) o);
        return new JsonPrimitive(String.valueOf(o));
    }

    @Test
    public void idsAreUniqueAndPagesExist() {
        Set<String> ids = new HashSet<String>();
        for (SettingsCatalog.Setting s : SettingsCatalog.ALL) {
            assertTrue("duplicate " + s.id, ids.add(s.id));
            if (!s.perChat) assertNotNull(s.id + " page " + s.page, SettingsCatalog.page(s.page));
            if (s.kind == SettingsCatalog.Kind.ENUM && !s.id.equals("relay.agent.bot")) assertFalse(s.id, s.options.isEmpty());
        }
    }

    @Test
    public void boolCoercion() {
        SettingsCatalog.Setting s = d("appearance.night_mode");
        for (Object raw : new Object[]{true, "on", "вкл", 1, "TRUE"}) {
            assertEquals(String.valueOf(raw), SettingsCatalog.Input.bool(true), s.coerce(p(raw)).input);
        }
        for (Object raw : new Object[]{false, "off", "выкл", 0}) {
            assertEquals(String.valueOf(raw), SettingsCatalog.Input.bool(false), s.coerce(p(raw)).input);
        }
        assertEquals("true or false", s.coerce(p("maybe")).badValue);
    }

    @Test
    public void enumCoercionByValueOrTitle() {
        SettingsCatalog.Setting s = d("appearance.theme");
        assertEquals(SettingsCatalog.Input.option("night"), s.coerce(p("night")).input);
        assertEquals(SettingsCatalog.Input.option("night"), s.coerce(p("Ночная")).input);
        assertEquals(SettingsCatalog.Input.option("night"), s.coerce(p("NIGHT")).input);
        assertEquals(SettingsCatalog.Input.option("arctic"), s.coerce(p("Arctic")).input);
        SettingsCatalog.Coerced huge = s.coerce(p("huge"));
        assertFalse(huge.ok());
        assertTrue(huge.badValue, huge.badValue.contains("night"));
        // Numbers name an option by its value (cadence "5").
        assertEquals(SettingsCatalog.Input.option("5"), d("relay.agent_progress.cadence").coerce(p(5)).input);
    }

    @Test
    public void intRangeActionAndPage() {
        SettingsCatalog.Setting size = d("appearance.text_size");
        assertEquals(SettingsCatalog.Input.integer(16), size.coerce(p(16)).input);
        assertEquals(SettingsCatalog.Input.integer(20), size.coerce(p("20")).input);
        assertEquals("12…30", size.coerce(p("31")).badValue);
        assertEquals("12…30", size.coerce(p("huge")).badValue);
        SettingsCatalog.Setting clear = d("storage.clear_cache");
        assertTrue(clear.destructive);
        assertEquals(SettingsCatalog.Input.run(), clear.coerce(p("run")).input);
        assertEquals("\"run\"", clear.coerce(p(false)).badValue);
        assertTrue(d("privacy.passcode").coerce(p(true)).notSettable);
        assertTrue(d("account.server").coerce(p("x")).notSettable);
    }

    @Test
    public void largerAndSmaller() {
        SettingsCatalog.Setting size = d("appearance.text_size");
        assertEquals(new JsonPrimitive(17), size.relative(p("larger"), 16));
        assertEquals(new JsonPrimitive(15), size.relative(p("меньше"), 16));
        assertEquals(new JsonPrimitive(30), size.relative(p("крупнее"), 30));
        assertEquals(new JsonPrimitive(12), size.relative(p("smaller"), 12));
        assertEquals(new JsonPrimitive("night"), d("appearance.theme").relative(p("night"), "day"));
        assertEquals(new JsonPrimitive(9), d("appearance.message_corners").relative(p("larger"), 8));
        // An enum steps through its options (off and system excluded).
        assertEquals(new JsonPrimitive("always"), d("power.mode").relative(p("larger"), "auto"));
    }

    private static List<String> ids(String q) {
        List<String> out = new ArrayList<String>();
        for (SettingsCatalog.Setting s : SettingsCatalog.ALL) if (s.matches(q)) out.add(s.id);
        return out;
    }

    @Test
    public void queryFindsSettingsInEitherLanguage() {
        assertTrue(ids("тёмную тему").contains("appearance.night_mode"));
        assertTrue(ids("dark mode").contains("appearance.night_mode"));
        assertTrue(ids("выключи уведомления").contains("chat.mute"));
        assertEquals("appearance.text_size", ids("размер текста").get(0));
        assertTrue(ids("прокси").isEmpty());
    }

    @Test
    public void pathsAndValueTitles() {
        SettingsCatalog.Setting s = d("appearance.night_mode");
        assertEquals("Настройки › Настройки чатов › Ночной режим", SettingsCatalog.path(s, "ru"));
        assertEquals("Settings › Chat Settings › Night Mode", SettingsCatalog.path(s, "en"));
        assertEquals("Settings › Log Out", SettingsCatalog.path(d("account.logout"), "en"));
        assertEquals("Mute", SettingsCatalog.path(d("chat.mute"), "en"));
        assertEquals("Вкл", s.valueTitle(true, "ru"));
        assertEquals("Night", d("appearance.theme").valueTitle("night", "en"));
        assertEquals("18", d("appearance.text_size").valueTitle(18, "en"));
    }

    @Test
    public void inputsReadBackForUndo() {
        assertEquals(SettingsCatalog.Input.bool(true), SettingsCatalog.Input.from(true, SettingsCatalog.Kind.BOOL));
        assertEquals(SettingsCatalog.Input.integer(16), SettingsCatalog.Input.from(16, SettingsCatalog.Kind.INT));
        assertEquals(SettingsCatalog.Input.option("day"), SettingsCatalog.Input.from("day", SettingsCatalog.Kind.ENUM));
        assertEquals(SettingsCatalog.Input.string("☕ busy"), SettingsCatalog.Input.from("☕ busy", SettingsCatalog.Kind.STRING));
    }

    private static Map<String, JsonObject> iosCatalog() {
        InputStream in = SettingsCatalogTest.class.getResourceAsStream("/control/settings_catalog.json");
        assertNotNull("control/settings_catalog.json is a test resource", in);
        Map<String, JsonObject> out = new HashMap<String, JsonObject>();
        for (JsonElement e : JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonArray()) {
            JsonObject o = e.getAsJsonObject();
            out.put(o.get("id").getAsString(), o);
        }
        return out;
    }

    @Test
    public void sharedIdsMatchTheIosCatalog() {
        Map<String, JsonObject> ios = iosCatalog();
        for (String id : SettingsCatalog.ANDROID_ONLY) {
            assertNotNull("android-only " + id + " is in the catalog", SettingsCatalog.setting(id));
            assertFalse(id + " is on iOS now: drop it from ANDROID_ONLY", ios.containsKey(id));
        }
        JsonArray android = SettingsCatalog.json();
        for (JsonElement e : android) {
            JsonObject a = e.getAsJsonObject();
            String id = a.get("id").getAsString();
            if (SettingsCatalog.ANDROID_ONLY.contains(id)) continue;
            JsonObject i = ios.get(id);
            assertNotNull(id + " is not in the iOS catalog (a new id must come from there, or be android-only)", i);
            for (String key : new String[]{"section", "ru", "en", "scope", "destructive", "per_chat", "settable"}) {
                assertEquals(id + " " + key, i.get(key), a.get(key));
            }
            if (!SettingsCatalog.ANDROID_TYPE_DIFFERS.contains(id)) {
                assertEquals(id + " type", i.get("type"), a.get("type"));
            }
            // The values both platforms have read the same.
            if (a.has("values") && i.has("values")) {
                Map<String, JsonObject> iv = new HashMap<String, JsonObject>();
                for (JsonElement v : i.getAsJsonArray("values")) iv.put(v.getAsJsonObject().get("value").getAsString(), v.getAsJsonObject());
                for (JsonElement v : a.getAsJsonArray("values")) {
                    JsonObject av = v.getAsJsonObject();
                    JsonObject match = iv.get(av.get("value").getAsString());
                    if (match != null) {
                        assertEquals(id + " " + av, match.get("ru"), av.get("ru"));
                        assertEquals(id + " " + av, match.get("en"), av.get("en"));
                    }
                }
            }
        }
    }
}
