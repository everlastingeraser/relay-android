package org.relaychat.agent.browserkit;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Relay browser v2's words (docs/relay-browser-v2.md, D1, D2; iOS RelayBrowserKitTests): every vector generated from the
 * Hermes plugin's {@code progress.phrase} (tools/hermes-relay-browser/tests/phrase_vectors.py, copied from the iOS
 * repository) comes out of {@link AgentStepPhrase} unchanged; the language rules; the start page and favourites.
 */
public class BrowserKitTest {
    @Test
    public void everyPhraseVector() throws Exception {
        InputStream in = BrowserKitTest.class.getResourceAsStream("/browserkit/phrase_vectors.json");
        assertTrue("phrase_vectors.json is a test resource", in != null);
        JsonElement root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        int n = 0;
        for (JsonElement e : root.getAsJsonArray()) {
            JsonObject v = e.getAsJsonObject();
            JsonObject d = v.getAsJsonObject("device");
            JsonObject x = v.getAsJsonObject("expect");
            AgentLanguage lang = AgentLanguage.fromCode(v.get("lang").getAsString());
            AgentStepPhrase.Step step = AgentStepPhrase.step(d.get("action").getAsString(), d.get("label").getAsString(),
                    d.get("value").getAsString(), d.get("title").getAsString(), lang);
            String what = v.get("tool").getAsString() + " " + v.get("lang").getAsString() + " " + d;
            assertEquals(what, x.get("text").getAsString(), step.text);
            assertEquals(what, x.get("icon").getAsString(), step.icon);
            assertEquals(what, x.get("quiet").getAsBoolean(), step.quiet);
            n++;
        }
        assertTrue("vectors: " + n, n > 40);
    }

    @Test
    public void secretFieldsNeverShowTheText() {
        AgentStepPhrase.Step step = AgentStepPhrase.step("type", "Код из SMS", "1234", "", AgentLanguage.RU);
        assertEquals("Заполняю «Код из SMS»", step.text);
        assertFalse(step.text.contains("1234"));
        assertEquals("⌨️ Заполняю «Код из SMS»", step.line());
    }

    @Test
    public void clipCountsCodePoints() {
        assertEquals("a b", AgentStepPhrase.clip("  a   b  ", 10));
        assertEquals("abc…", AgentStepPhrase.clip("abcdef", 4));
        assertEquals("ab…", AgentStepPhrase.clip("ab cdef", 4));
        // A non-breaking space is whitespace to Python too.
        assertEquals("2 985", AgentStepPhrase.clip("2 985", 10));
    }

    @Test
    public void siteOf() {
        assertEquals("dns-shop.ru", AgentStepPhrase.siteOf("https://www.dns-shop.ru/catalog/?q=1"));
        assertEquals("example.com", AgentStepPhrase.siteOf("http://user@m.example.com:8080/x"));
        assertEquals("127.0.0.1", AgentStepPhrase.siteOf("http://127.0.0.1:8895/dns.html"));
        assertEquals("", AgentStepPhrase.siteOf(""));
        assertEquals("", AgentStepPhrase.siteOf(null));
    }

    @Test
    public void detectLanguage() {
        assertEquals(AgentLanguage.RU, AgentLanguage.detect("Введи код с картинки и нажми Confirm"));
        assertEquals(AgentLanguage.EN, AgentLanguage.detect("Enter the code and tap Confirm"));
        assertNull(AgentLanguage.detect("ok"));
        assertNull(AgentLanguage.detect(null));
        // Site names are Latin in any language; links and code do not count.
        assertEquals(AgentLanguage.RU, AgentLanguage.detect("Открой https://dns-shop.ru/very/long/english/path"));
        assertNull(AgentLanguage.detect("https://example.com/path `code`"));
        // Synthetic turns say nothing about the person.
        assertNull(AgentLanguage.detect("[relay_browser] the person gave the page back"));
    }

    @Test
    public void namesOnlyTellRussian() {
        assertNull(AgentLanguage.detectName("RTX 5070"));
        assertNull(AgentLanguage.detectName("flights"));
        assertEquals(AgentLanguage.RU, AgentLanguage.detectName("DNS · корзина"));
    }

    @Test
    public void resolveOrder() {
        assertEquals(AgentLanguage.EN, AgentLanguage.resolve("en", Arrays.asList("Привет, это русский"), AgentLanguage.RU, Arrays.asList("ru-RU")));
        assertEquals(AgentLanguage.RU, AgentLanguage.resolve(null, Arrays.asList(null, "Привет, это русский"), AgentLanguage.EN, Arrays.asList("en-US")));
        assertEquals(AgentLanguage.RU, AgentLanguage.resolve("xx", Arrays.asList("ok"), AgentLanguage.RU, Arrays.asList("en-US")));
        assertEquals(AgentLanguage.RU, AgentLanguage.resolve(null, Collections.<String>emptyList(), null, Arrays.asList("ru-BY", "en")));
        assertEquals(AgentLanguage.EN, AgentLanguage.resolve(null, Collections.<String>emptyList(), null, Arrays.asList("uk-UA")));
        assertEquals(AgentLanguage.EN, AgentLanguage.resolve(null, Collections.<String>emptyList(), null, Collections.<String>emptyList()));
    }

    @Test
    public void russianPlural() {
        AgentStrings ru = new AgentStrings(AgentLanguage.RU);
        assertEquals("Виталик ждёт, пока вы не продолжите", ru.botWaits("Виталик", 0));
        assertEquals("Виталик ждёт, пока вы не продолжите · спрашивал 1 раз", ru.botWaits("Виталик", 1));
        assertEquals("Виталик ждёт, пока вы не продолжите · спрашивал 3 раза", ru.botWaits("Виталик", 3));
        assertEquals("Виталик ждёт, пока вы не продолжите · спрашивал 12 раз", ru.botWaits("Виталик", 12));
        assertEquals("Vitalik waits until you resume · asked 1 time", new AgentStrings(AgentLanguage.EN).botWaits("Vitalik", 1));
        assertEquals("JAVASCRIPT · 21 СТРОКА", ru.codeLines(21));
        assertEquals("JAVASCRIPT · 3 СТРОКИ", ru.codeLines(3));
        assertEquals("JAVASCRIPT · 11 СТРОК", ru.codeLines(11));
    }

    @Test
    public void keyTerms() {
        AgentStrings ru = new AgentStrings(AgentLanguage.RU);
        assertEquals(Arrays.asList("Готово", "Не могу", "Стоп", "Взять управление", "Продолжить", "Страница у вас", "Ваш ход", "Нужны вы"),
                Arrays.asList(ru.done(), ru.cant(), ru.stop(), ru.takeOver(), ru.resume(), ru.youHaveThePage(), ru.yourTurn(), ru.needsYou()));
        AgentStrings en = new AgentStrings(AgentLanguage.EN);
        assertEquals(Arrays.asList("Done", "I can't", "Stop"), Arrays.asList(en.done(), en.cant(), en.stop()));
        assertEquals("Он хочет открыть a.ru, b.ru и c.ru.", ru.wantsToOpen(Arrays.asList("a.ru", "b.ru", "c.ru")));
    }

    @Test
    public void startPageSections() {
        List<StartPageModel.LiveTask> live = Arrays.asList(
                new StartPageModel.LiveTask("a/1", "Виталик", "DNS", "dns-shop.ru", StartPageModel.LiveTask.WORKING, "Нажимаю"),
                new StartPageModel.LiveTask("a/2", "Виталик", "МИД", "mfa.gov.by", StartPageModel.LiveTask.NEEDS_YOU, "Введи код"));
        List<StartPageModel.Site> favorites = Arrays.asList(new StartPageModel.Site("https://www.dns-shop.ru/", "DNS"), new StartPageModel.Site("relayapp://x", "App"));
        List<StartPageModel.Site> recent = Arrays.asList(
                new StartPageModel.Site("https://dns-shop.ru/cart", "Корзина"),
                new StartPageModel.Site("https://ya.ru/", "Яндекс"),
                new StartPageModel.Site("https://ya.ru/search", "Поиск"),
                new StartPageModel.Site("about:blank", ""));
        StartPageModel m = new StartPageModel(live, favorites, recent);
        assertEquals("a/2", m.live.get(0).id);
        assertEquals(1, m.favorites.size());
        assertEquals(1, m.recent.size());
        assertEquals("ya.ru", m.recent.get(0).host);
        assertFalse(m.isEmpty());
        assertTrue(new StartPageModel(null, null, null).isEmpty());
        assertEquals("dns-shop", new StartPageModel.Site("https://www.dns-shop.ru/", "").shortName());
        assertEquals("D", new StartPageModel.Site("https://www.dns-shop.ru/", "").letter());
    }

    @Test
    public void favoritesOnePerHostAndStored() {
        BrowserFavorites f = new BrowserFavorites();
        assertTrue(f.items().isEmpty());
        assertTrue(f.add("https://www.dns-shop.ru/", "DNS"));
        assertTrue(f.add("https://dns-shop.ru/cart", "Корзина"));
        assertFalse(f.add("about:blank", ""));
        assertEquals(1, f.items().size());
        assertEquals("Корзина", f.items().get(0).title);
        assertTrue(f.contains("https://m.dns-shop.ru/x"));
        BrowserFavorites back = BrowserFavorites.fromJson(f.toJson());
        assertEquals(1, back.items().size());
        back.remove("https://dns-shop.ru");
        assertFalse(back.contains("https://dns-shop.ru"));
        assertTrue(BrowserFavorites.fromJson("not json").items().isEmpty());
        for (int i = 0; i < 30; i++) f.add("https://s" + i + ".example/", "");
        assertEquals(BrowserFavorites.LIMIT, f.items().size());
    }
}
