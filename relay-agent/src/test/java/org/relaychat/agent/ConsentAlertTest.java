package org.relaychat.agent;

import com.google.gson.JsonObject;

import org.junit.After;
import org.junit.Test;
import org.relaychat.agent.browserkit.AgentLanguage;
import org.relaychat.agent.browserkit.AgentStrings;
import org.relaychat.agent.session.AgentHost;
import org.relaychat.agent.session.ConsentAlerts;
import org.relaychat.agent.store.KeyValueStore;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The bot's permission question as Telegram's alert (docs/relay-consent-alert.md, BROW-050): its words (RU/EN, sites,
 * this phone or tablet, the cloud), one alert on screen at a time (a second bot's waits until the first has closed),
 * one question per bot whose text follows its waiters, and the deadline, the bot's cancel, Stop and an account switch
 * closing it as Cancel.
 */
public class ConsentAlertTest {
    static final String BOT2 = "bot2bot2bot2bot2bot2bot2bo";
    private final List<Fakes.Device> devices = new ArrayList<Fakes.Device>();
    private final List<Fakes.AlertPresenter> presenters = new ArrayList<Fakes.AlertPresenter>();
    private int ids;

    @After
    public void tearDown() {
        for (Fakes.Device d : devices) d.session.stop();
        for (Fakes.AlertPresenter p : presenters) p.main.shutdownNow();
    }

    // MARK: The words

    @Test
    public void russianOneSiteOnAPhone() {
        AgentStrings ru = new AgentStrings(AgentLanguage.RU);
        assertEquals("Разрешить доступ к\u00A0браузеру?", ru.consentAlertTitle());
        assertEquals("**Agent Browser** хочет открыть dns-shop.ru в браузере Relay на этом телефоне: читать страницы, нажимать и вводить текст."
                        + " То, что вы вводите в поля паролей, он не видит. Коснитесь полоски вверху экрана, чтобы смотреть или взять управление.",
                ru.consentAlertText("Agent Browser", Collections.singletonList("dns-shop.ru"), false, false));
        assertEquals(Arrays.asList("Разрешить", "Разрешить всегда", "Отмена"), Arrays.asList(ru.allow(), ru.alwaysAllow(), ru.cancel()));
    }

    @Test
    public void englishSitesOnATabletWithTheCloud() {
        AgentStrings en = new AgentStrings(AgentLanguage.EN);
        assertEquals("Allow Browser Access?", en.consentAlertTitle());
        assertEquals("**Agent Browser** wants to open a.com, b.com and c.com in Relay's browser on this tablet: read pages, tap and type."
                        + " It doesn't see what you type in password fields. Tap the bar at the top of the screen to watch or take over."
                        + " If you leave Relay, it can go on in the cloud browser.",
                en.consentAlertText("Agent Browser", Arrays.asList("a.com", "b.com", "c.com"), true, true));
        assertEquals(Arrays.asList("Allow", "Always Allow", "Cancel"), Arrays.asList(en.allow(), en.alwaysAllow(), en.cancel()));
    }

    @Test
    public void noSiteSaysWhatItDoesAndTheTabletWord() {
        String ru = new AgentStrings(AgentLanguage.RU).consentAlertText("Бот", Collections.<String>emptyList(), true, true);
        assertTrue(ru, ru.startsWith("**Бот** хочет пользоваться браузером Relay на этом планшете: открывать и читать страницы, нажимать и вводить текст."));
        assertTrue(ru, ru.endsWith("Если вы выйдете из Relay, он сможет продолжить в облачном браузере."));
        String en = new AgentStrings(AgentLanguage.EN).consentAlertText("Bot", null, false, false);
        assertTrue(en, en.startsWith("**Bot** wants to use Relay's browser on this phone: open and read pages, tap and type."));
        assertFalse(en, en.contains("cloud"));
    }

    /** A bot named with Telegram's markers cannot bold or link a part of the text. */
    @Test
    public void markersInANameAreDropped() {
        String text = new AgentStrings(AgentLanguage.EN).consentAlertText("**Evil** [x](y)", Collections.singletonList("a_b.com"), false, false);
        assertTrue(text, text.startsWith("**Evil x(y)** wants to open a_b.com "));
        assertEquals("Evil x(y) wants", AgentStrings.plain(text).substring(0, 15));
    }

    // MARK: The queue

    private Fakes.AlertPresenter presenter() {
        Fakes.AlertPresenter p = new Fakes.AlertPresenter();
        presenters.add(p);
        return p;
    }

    /** What a listener heard (null until it did). */
    static final class Heard implements AgentHost.ConsentListener {
        volatile AgentHost.ConsentAnswer answer;
        volatile int times;

        @Override
        public synchronized void onAnswer(AgentHost.ConsentAnswer a) {
            answer = a;
            times++;
        }
    }

    /** Waits until everything queued on the presenter's main thread has run (and what that queued: the next alert). */
    private static void settle(Fakes.AlertPresenter p) throws Exception {
        for (int i = 0; i < 3; i++) p.main.submit(() -> null).get(2, TimeUnit.SECONDS);
    }

    @Test
    public void oneAlertAtATimeAndTheNextComesOnceTheFirstHasGone() throws Exception {
        Fakes.AlertPresenter p = presenter();
        p.closeDelayMs = 400;
        ConsentAlerts q = new ConsentAlerts(p.main, p);
        Heard first = new Heard();
        Heard second = new Heard();
        ConsentAlerts.Alert a = q.ask(0, "Agent Browser", "shop.example", AgentLanguage.EN, first);
        ConsentAlerts.Alert b = q.ask(0, "Gepetto", "", AgentLanguage.RU, second);
        settle(p);
        assertEquals(Collections.singletonList("Agent Browser"), p.shownBots);
        assertTrue(a.shown());
        assertFalse("the second bot's question waits", b.shown());
        assertTrue(p.tap(AgentHost.ConsentAnswer.ALLOW));
        settle(p);
        assertNull("heard once the alert's window has gone", first.answer);
        assertEquals("not over the closing one", 1, p.shownBots.size());
        Thread.sleep(700);
        settle(p);
        assertEquals(AgentHost.ConsentAnswer.ALLOW, first.answer);
        assertEquals(Arrays.asList("Agent Browser", "Gepetto"), p.shownBots);
        assertTrue(b.shown());
        assertEquals(1, p.maxOnScreen.get());
        // The second in its own conversation's language.
        assertTrue(p.lastText(), p.lastText().startsWith("**Gepetto** хочет пользоваться браузером Relay на этом телефоне"));
        assertTrue(p.tap(AgentHost.ConsentAnswer.ALWAYS));
        Thread.sleep(700);
        settle(p);
        assertEquals(AgentHost.ConsentAnswer.ALWAYS, second.answer);
        assertEquals(1, first.times);
        assertEquals(1, second.times);
        assertNull(q.shown());
        assertTrue(q.pending().isEmpty());
    }

    @Test
    public void aWaitersSiteUpdatesTheShownAlert() throws Exception {
        Fakes.AlertPresenter p = presenter();
        ConsentAlerts q = new ConsentAlerts(p.main, p);
        ConsentAlerts.Alert a = q.ask(0, "Agent Browser", "github.com", AgentLanguage.EN, new Heard());
        settle(p);
        a.addHost("en.wikipedia.org");
        a.addHost("github.com");
        a.addHost("");
        settle(p);
        assertEquals("one update: the new site", 2, p.texts.size());
        assertTrue(p.lastText(), p.lastText().startsWith("**Agent Browser** wants to open github.com and en.wikipedia.org in Relay's browser on this phone"));
        assertEquals("Allow Browser Access? | Agent Browser wants to open github.com and en.wikipedia.org in Relay's browser on this phone: read pages, tap and type."
                + " It doesn't see what you type in password fields. Tap the bar at the top of the screen to watch or take over. | [Allow] [Always Allow] [Cancel]", a.debugText());
    }

    @Test
    public void aWaitingQuestionAnsweredFromOutsideNeverShows() throws Exception {
        Fakes.AlertPresenter p = presenter();
        ConsentAlerts q = new ConsentAlerts(p.main, p);
        Heard first = new Heard();
        Heard second = new Heard();
        ConsentAlerts.Alert a = q.ask(0, "A", "", AgentLanguage.EN, first);
        ConsentAlerts.Alert b = q.ask(0, "B", "", AgentLanguage.EN, second);
        b.answer(AgentHost.ConsentAnswer.DENY); // its deadline
        settle(p);
        assertEquals(AgentHost.ConsentAnswer.DENY, second.answer);
        a.answer(AgentHost.ConsentAnswer.DENY); // Stop
        settle(p);
        assertEquals(AgentHost.ConsentAnswer.DENY, first.answer);
        assertEquals("B never came up", Collections.singletonList("A"), p.shownBots);
        assertEquals(1, p.closes.get());
        assertFalse(a.shown());
    }

    @Test
    public void nothingPresentableWaitsForTheActivity() throws Exception {
        Fakes.AlertPresenter p = presenter();
        p.canPresent = false;
        ConsentAlerts q = new ConsentAlerts(p.main, p);
        Heard heard = new Heard();
        ConsentAlerts.Alert a = q.ask(0, "A", "", AgentLanguage.EN, heard);
        settle(p);
        assertFalse(a.shown());
        assertNull("not answered no: it waits", heard.answer);
        p.canPresent = true;
        q.retry();
        settle(p);
        assertTrue(a.shown());
    }

    @Test
    public void anAccountSwitchAnswersTheOtherAccountsNo() throws Exception {
        Fakes.AlertPresenter p = presenter();
        ConsentAlerts q = new ConsentAlerts(p.main, p);
        Heard mine = new Heard();
        Heard other = new Heard();
        Heard otherWaiting = new Heard();
        q.ask(1, "Other", "", AgentLanguage.EN, other);
        q.ask(0, "Mine", "", AgentLanguage.EN, mine);
        q.ask(1, "Other 2", "", AgentLanguage.EN, otherWaiting);
        settle(p);
        q.accountSelected(0);
        settle(p);
        assertEquals(AgentHost.ConsentAnswer.DENY, other.answer);
        assertEquals(AgentHost.ConsentAnswer.DENY, otherWaiting.answer);
        assertNull(mine.answer);
        assertEquals(Arrays.asList("Other", "Mine"), p.shownBots);
    }

    // MARK: Through the session

    private Fakes.Device device(FakePlugin plugin) {
        Fakes.Device d = new Fakes.Device("alert-" + devices.size(), plugin, new KeyValueStore.Memory(), new KeyValueStore.Memory(),
                Fakes.fastTiming(), null);
        d.session.setOffscreen(true);
        presenters.add(d.ui.useAlerts());
        devices.add(d);
        return d;
    }

    private FakePlugin.Record send(FakePlugin plugin, String bot, String task, String action, String args, long timeoutMs) {
        ids++;
        return plugin.sendTask(String.format("%08d-alrt-4ccc-8ddd-%012d", ids, ids), bot, task, task != null ? "T " + task : null,
                action, args != null ? Fakes.args(args) : null, timeoutMs);
    }

    private static JsonObject result(final FakePlugin.Record r, long timeoutMs) {
        assertTrue("answered: " + r.id, Fakes.await(() -> r.result != null, timeoutMs));
        return r.resultJson();
    }

    @Test
    public void twoBotsAskOneAlertAtATime() throws Exception {
        FakePlugin plugin = new FakePlugin();
        final Fakes.Device d = device(plugin);
        final Fakes.AlertPresenter p = d.ui.presenter;
        p.closeDelayMs = 200;
        FakePlugin.Record first = send(plugin, FakePlugin.BOT, "a", "open", "{\"url\":\"https://shop.example/a\"}", 20_000);
        assertTrue(Fakes.await(() -> p.onScreen != null, 4_000));
        FakePlugin.Record second = send(plugin, BOT2, "b", "open", "{\"url\":\"https://wiki.example/b\"}", 20_000);
        assertTrue(Fakes.await(() -> d.ui.asked.get() == 2, 4_000));
        Thread.sleep(300);
        assertEquals("one alert on screen", 1, p.shownBots.size());
        JsonObject s = d.session.debugState();
        assertTrue(s.get("consentAlertShown").getAsBoolean());
        assertTrue(s.get("consentPrompt").getAsString(), s.get("consentPrompt").getAsString().contains("shop.example"));
        assertTrue(p.tap(AgentHost.ConsentAnswer.ALLOW));
        JsonObject r1 = result(first, 6_000);
        assertTrue(r1.toString(), r1.get("ok").getAsBoolean());
        assertTrue("the second bot's alert came up once the first had gone", Fakes.await(() -> p.shownBots.size() == 2, 4_000));
        assertTrue(p.lastText(), p.lastText().contains("wiki.example"));
        // Cancel: the bot is told the person did not allow it.
        assertTrue(p.tap(AgentHost.ConsentAnswer.DENY));
        JsonObject r2 = result(second, 6_000);
        assertEquals(r2.toString(), "denied", r2.get("error").getAsString());
        assertEquals(1, p.maxOnScreen.get());
    }

    @Test
    public void aSecondCommandOfTheBotJoinsTheAlertAndItsSiteIsNamed() throws Exception {
        FakePlugin plugin = new FakePlugin();
        final Fakes.Device d = device(plugin);
        final Fakes.AlertPresenter p = d.ui.presenter;
        FakePlugin.Record a = send(plugin, FakePlugin.BOT, "a", "open", "{\"url\":\"https://shop.example/a\"}", 20_000);
        assertTrue(Fakes.await(() -> p.onScreen != null, 4_000));
        FakePlugin.Record b = send(plugin, FakePlugin.BOT, "b", "open", "{\"url\":\"https://wiki.example/b\"}", 20_000);
        assertTrue(Fakes.await(() -> p.lastText().contains("shop.example and wiki.example"), 4_000));
        assertEquals("one question for the bot", 1, d.ui.asked.get());
        assertEquals(1, p.shownBots.size());
        assertTrue(p.tap(AgentHost.ConsentAnswer.ALLOW));
        assertTrue(result(a, 6_000).get("ok").getAsBoolean());
        assertTrue(result(b, 6_000).get("ok").getAsBoolean());
        assertEquals(1, p.closes.get());
    }

    @Test
    public void theDeadlineClosesTheAlertAsCancel() throws Exception {
        FakePlugin plugin = new FakePlugin();
        final Fakes.Device d = device(plugin);
        final Fakes.AlertPresenter p = d.ui.presenter;
        FakePlugin.Record r = send(plugin, FakePlugin.BOT, "a", "open", "{\"url\":\"https://shop.example/a\"}", 2_500);
        assertTrue(Fakes.await(() -> p.onScreen != null, 4_000));
        // The bot's deadline passes: the alert goes by itself (the plugin no longer takes a result then).
        assertTrue(Fakes.await(() -> p.onScreen == null && p.closes.get() == 1, 8_000));
        assertFalse(d.session.debugState().get("consentVisible").getAsBoolean());
        assertNull("nothing ran", r.result);
        Thread.sleep(300);
        assertEquals("no alert comes back", 1, p.shownBots.size());
    }

    @Test
    public void stopAllClosesTheAlertAndTheWaitingOne() throws Exception {
        FakePlugin plugin = new FakePlugin();
        final Fakes.Device d = device(plugin);
        final Fakes.AlertPresenter p = d.ui.presenter;
        FakePlugin.Record a = send(plugin, FakePlugin.BOT, "a", "open", "{\"url\":\"https://shop.example/a\"}", 20_000);
        assertTrue(Fakes.await(() -> p.onScreen != null, 4_000));
        FakePlugin.Record b = send(plugin, BOT2, "b", "open", "{\"url\":\"https://wiki.example/b\"}", 20_000);
        assertTrue(Fakes.await(() -> d.ui.asked.get() == 2, 4_000));
        d.session.stopAgent(false);
        assertFalse(result(a, 6_000).get("ok").getAsBoolean());
        assertFalse(result(b, 6_000).get("ok").getAsBoolean());
        assertTrue(Fakes.await(() -> p.onScreen == null, 2_000));
        Thread.sleep(300);
        assertEquals("the waiting one never came up", 1, p.shownBots.size());
    }

    @Test
    public void theBotsCancelClosesTheAlert() throws Exception {
        FakePlugin plugin = new FakePlugin();
        final Fakes.Device d = device(plugin);
        final Fakes.AlertPresenter p = d.ui.presenter;
        FakePlugin.Record a = send(plugin, FakePlugin.BOT, "a", "open", "{\"url\":\"https://shop.example/a\"}", 20_000);
        assertTrue(Fakes.await(() -> p.onScreen != null, 4_000));
        plugin.cancel(a.id);
        assertEquals("cancelled", result(a, 6_000).get("error").getAsString());
        assertTrue(Fakes.await(() -> p.onScreen == null && p.closes.get() == 1, 2_000));
    }
}
