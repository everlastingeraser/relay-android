package org.relaychat.agent;

import com.google.gson.JsonObject;

import org.junit.After;
import org.junit.Test;
import org.relaychat.agent.browserkit.AgentLanguage;
import org.relaychat.agent.browserkit.StartPageModel;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Relay browser v2, Phase 1 on Android (docs/relay-browser-v2.md; iOS BrowserV2Tests): the step in the conversation's
 * words on the dock, the language latched per task, the dock carrying the hand-over, a tap pausing the agent (commands
 * held, then run on «Продолжить» or refused; a cancel answers a held one), the interruption before acting, and the
 * session's answers for the start page and close ≠ stop.
 */
public class BrowserV2Test {
    private final List<Fakes.Device> devices = new ArrayList<Fakes.Device>();
    private int ids;

    private Fakes.Device device(FakePlugin plugin) {
        Fakes.Device d = new Fakes.Device("v2-" + devices.size(), plugin);
        devices.add(d);
        return d;
    }

    private String id() {
        ids++;
        return String.format("%08d-bbbb-4ccc-8ddd-%012d", ids, ids);
    }

    @After
    public void tearDown() {
        for (Fakes.Device d : devices) d.session.stop();
    }

    private static JsonObject run(FakePlugin plugin, String action, String args) {
        final FakePlugin.Record r = plugin.send(System.nanoTime() + "-" + action, action, args != null ? Fakes.args(args) : null, 6_000);
        assertTrue(action + " answered", Fakes.await(new Fakes.Condition() {
            @Override
            public boolean holds() {
                return r.result != null;
            }
        }, 8_000));
        return r.resultJson();
    }

    private static boolean answered(final FakePlugin.Record r, long ms) {
        return Fakes.await(new Fakes.Condition() {
            @Override
            public boolean holds() {
                return r.result != null;
            }
        }, ms);
    }

    private static String str(JsonObject o, String key) {
        return o.has(key) && !o.get(key).isJsonNull() && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : null;
    }

    @Test
    public void theStepIsWordedInTheConversationsLanguage() {
        FakePlugin plugin = new FakePlugin();
        final Fakes.Device a = device(plugin);
        a.openPage();
        // The plugin says the conversation is Russian (relay_progress.lang): the task latches it.
        run(plugin, "snapshot", "{\"lang\":\"ru\"}");
        JsonObject click = run(plugin, "click", "{\"index\":0}");
        assertTrue(click.toString(), click.get("ok").getAsBoolean());
        // Between commands the dock keeps the last step (no "…"), over «bot · на телефоне».
        assertTrue(a.ui.lastBar, a.ui.lastBar.startsWith("👆 Нажимаю «Buy» | Agent Browser · на телефоне | [Take over]"));
        assertEquals("ru", a.session.debugState().get("language").getAsString());
        assertEquals("the remembered conversation language (the start page's)", AgentLanguage.RU, a.session.rememberedLanguage());
        assertTrue("the ring is drawn with the step beside it", a.screens.page.runtime.calls.contains("highlight"));
    }

    @Test
    public void theAppsLanguageWinsOverTheConversations() {
        // rc-1 (the iOS rule, pipeline CHAT-001): with Telegram in Russian, an English conversation's step is Russian.
        FakePlugin plugin = new FakePlugin();
        final Fakes.Device a = device(plugin);
        a.session.appLanguage = () -> AgentLanguage.RU;
        a.openPage();
        run(plugin, "snapshot", "{\"lang\":\"en\"}");
        JsonObject click = run(plugin, "click", "{\"index\":0}");
        assertTrue(click.toString(), click.get("ok").getAsBoolean());
        assertTrue(a.ui.lastBar, a.ui.lastBar.startsWith("👆 Нажимаю «Buy»"));
        assertEquals(AgentLanguage.RU, a.session.chromeLanguage());
        a.session.appLanguage = () -> AgentLanguage.EN;
        assertEquals(AgentLanguage.EN, a.session.chromeLanguage());
    }

    @Test
    public void aLatinTitleNeverLatchesEnglishButARussianMessageLatchesRussian() {
        FakePlugin plugin = new FakePlugin();
        final Fakes.Device a = device(plugin);
        a.openPage();
        plugin.taskTitle = "RTX 5070";
        run(plugin, "snapshot", null);
        assertEquals("", a.session.debugState().getAsJsonObject().get("tasks").getAsJsonArray().get(0).getAsJsonObject().get("languageLatched").getAsString());
        final FakePlugin.Record hand = plugin.send(id(), "hand_over", Fakes.args("{\"reason\":\"code\",\"message\":\"Введи код с картинки и нажми Confirm\"}"), 6_000);
        assertTrue(answered(hand, 6_000));
        assertTrue(a.ui.lastBar, a.ui.lastBar.startsWith("✋ Ваш ход | Agent Browser · RTX 5070 · на телефоне | Введи код с картинки и нажми Confirm | [Done]"));
    }

    @Test
    public void theQuestionsAreAskedInTheConversationsLanguage() {
        FakePlugin plugin = new FakePlugin();
        final Fakes.Device a = device(plugin);
        a.openPage();
        // The permission: the task latched Russian from the plugin's lang before it asked.
        run(plugin, "snapshot", "{\"lang\":\"ru\"}");
        assertEquals(AgentLanguage.RU, a.ui.askedLanguage);
        assertTrue(a.ui.askedDetail, a.ui.askedDetail.startsWith("Он будет открывать страницы"));
        // The code sheet: the purpose's own language (English here), whatever the task's.
        JsonObject eval = new JsonObject();
        eval.addProperty("code", "return document.title;");
        eval.addProperty("purpose", "Read the title of the page");
        run(plugin, "eval", eval.toString());
        assertEquals(AgentLanguage.EN, a.ui.askedLanguage);
        // The chip's words: the task's language.
        JsonObject s = a.session.debugState();
        assertEquals("ru", s.get("language").getAsString());
    }

    @Test
    public void russianStringsForTheChipListAndSheets() {
        org.relaychat.agent.browserkit.AgentStrings ru = new org.relaychat.agent.browserkit.AgentStrings(AgentLanguage.RU);
        assertEquals("Разрешить Виталик пользоваться вашим браузером?", ru.consentTitle("Виталик"));
        assertEquals("Нужны вы: Введи код", ru.needsYou("Введи код"));
        assertEquals("Виталик спрашивает · dns-shop.ru", ru.asks("Виталик", "dns-shop.ru"));
        assertEquals("Остановить все задачи Виталик и забыть", ru.stopAllOf("Виталик"));
        org.relaychat.agent.browserkit.AgentStrings en = new org.relaychat.agent.browserkit.AgentStrings(AgentLanguage.EN);
        assertEquals("Let Gepetto use your browser?", en.consentTitle("Gepetto"));
        assertEquals("Always Allow Gepetto", en.alwaysAllow("Gepetto"));
    }

    @Test
    public void aTapPausesBetweenCommandsAndTheHeldCommandRunsOnResume() {
        FakePlugin plugin = new FakePlugin();
        final Fakes.Device a = device(plugin);
        a.openPage();
        run(plugin, "snapshot", null);
        assertTrue("a tap on a live task's page pauses it", a.session.pauseByTouch(null));
        assertTrue(a.session.debugState().get("pausedByTouch").getAsBoolean());
        assertTrue(a.ui.lastBar, a.ui.lastBar.startsWith("✋ You have the page | Agent Browser waits until you resume | [Give back]"));
        assertFalse("a second tap does nothing", a.session.pauseByTouch(null));
        final FakePlugin.Record held = plugin.send(id(), "click", Fakes.args("{\"index\":0}"), 20_000);
        assertFalse("held, not refused at once", answered(held, 1_000));
        assertEquals(1, a.session.debugState().get("held").getAsInt());
        assertTrue(a.session.giveBackPage());
        assertTrue(answered(held, 6_000));
        JsonObject r = held.resultJson();
        assertTrue(r.toString(), r.get("ok").getAsBoolean());
        assertTrue(str(r, "outcome"), str(r, "outcome").contains("gave it back"));
        assertFalse(a.session.debugState().get("pausedByTouch").getAsBoolean());
    }

    @Test
    public void aHeldCommandIsRefusedAfterTheHoldAndACancelAnswersIt() {
        FakePlugin plugin = new FakePlugin();
        final Fakes.Device a = device(plugin);
        a.session.pauseHoldMs = 600;
        a.openPage();
        run(plugin, "snapshot", null);
        assertTrue(a.session.pauseByTouch(null));
        final FakePlugin.Record late = plugin.send(id(), "click", Fakes.args("{\"index\":0}"), 20_000);
        assertTrue(answered(late, 5_000));
        assertEquals("person_in_control", str(late.resultJson(), "error"));
        assertTrue(str(late.resultJson(), "outcome"), str(late.resultJson(), "outcome").contains("Resume"));
        a.session.pauseHoldMs = 10_000;
        String cancelId = id();
        final FakePlugin.Record cancelled = plugin.send(cancelId, "click", Fakes.args("{\"index\":0}"), 20_000);
        assertTrue(Fakes.await(new Fakes.Condition() {
            @Override
            public boolean holds() {
                return a.session.debugState().get("held").getAsInt() == 1;
            }
        }, 3_000));
        plugin.cancel(cancelId);
        assertTrue(answered(cancelled, 5_000));
        assertEquals("cancelled", str(cancelled.resultJson(), "error"));
        assertEquals(0, a.session.debugState().get("held").getAsInt());
    }

    @Test
    public void aTapOnTheCoverStopsTheActBeforeItActs() {
        FakePlugin plugin = new FakePlugin();
        final Fakes.Device a = device(plugin);
        a.openPage();
        run(plugin, "snapshot", null);
        a.screens.page.runtime.callDelayMs = 400;
        final FakePlugin.Record click = plugin.send(id(), "click", Fakes.args("{\"index\":0}"), 20_000);
        assertTrue(Fakes.await(new Fakes.Condition() {
            @Override
            public boolean holds() {
                return a.ui.cover;
            }
        }, 3_000));
        assertTrue("a tap on the cover pauses the agent", a.session.pauseByTouch(null));
        assertTrue("the cover stays up until the command returns", a.ui.cover);
        assertTrue(answered(click, 10_000));
        JsonObject r = click.resultJson();
        assertEquals(r.toString(), "person_in_control", str(r, "error"));
        assertTrue(str(r, "outcome"), str(r, "outcome").contains("nothing was done"));
        assertFalse("never tapped", a.screens.page.runtime.calls.contains("click"));
        assertTrue(Fakes.await(new Fakes.Condition() {
            @Override
            public boolean holds() {
                return !a.ui.cover;
            }
        }, 3_000));
    }

    @Test
    public void theSessionAnswersTheStartPageAndCloseQuestion() {
        FakePlugin plugin = new FakePlugin();
        final Fakes.Device a = device(plugin);
        a.openPage();
        assertNull("no task yet", a.session.liveTaskOn(a.screens.page));
        run(plugin, "snapshot", null);
        String[] live = a.session.liveTaskOn(a.screens.page);
        assertNotNull("the page has a live task: closing asks first", live);
        assertEquals("Agent Browser", live[1]);
        assertEquals("en", live[2]);
        List<StartPageModel.LiveTask> tasks = a.session.startPageTasks();
        assertEquals(1, tasks.size());
        assertEquals(StartPageModel.LiveTask.WAITING, tasks.get(0).state);
        a.session.stopAgent(false);
        assertTrue("stopped: no longer live", Fakes.await(new Fakes.Condition() {
            @Override
            public boolean holds() {
                return a.session.liveTaskOn(a.screens.page) == null;
            }
        }, 3_000));
    }
}
