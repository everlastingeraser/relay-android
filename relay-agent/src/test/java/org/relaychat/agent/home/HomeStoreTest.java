package org.relaychat.agent.home;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.Before;
import org.junit.Test;
import org.relaychat.agent.apps.FileStore;
import org.relaychat.agent.apps.ManualClock;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** One account's home cards over the plugin's person routes (docs relay-home-widgets.md, review decisions 2 and 5). */
public class HomeStoreTest {
    final FakeHomePlugin plugin = new FakeHomePlugin();
    final FileStore.Memory files = new FileStore.Memory();
    final ManualClock clock = new ManualClock(1_765_800_000_000L);
    final AtomicInteger changes = new AtomicInteger();
    HomeStore store;

    @Before
    public void setUp() {
        plugin.put(FakeHomePlugin.view("b1", "parcel", "Посылка DHL", "progress",
                JsonParser.parseString("{\"steps\":[\"Отправлена\",\"Сортировка\",\"В пути\",\"Доставлена\"],\"current\":2}").getAsJsonObject(), 1000));
        plugin.put(FakeHomePlugin.view("b1", "pickleball", "Пиклбол", "scoreboard", FakeHomePlugin.score(0, 0), 2000));
        store = newStore();
    }

    HomeStore newStore() {
        return new HomeStore(plugin, files, "user-1", clock, changes::incrementAndGet);
    }

    @Test
    public void refreshReadsTheListNewestFirstAndPersistsIt() {
        assertTrue(store.refresh("test"));
        List<HomeCard> cards = store.cards();
        assertEquals(2, cards.size());
        assertEquals("b1.pickleball", cards.get(0).id);
        assertEquals("В пути · 67%", store.card("b1.parcel").content().line());
        assertEquals("Bot b1", cards.get(0).botName());
        assertTrue(store.supported());
        assertEquals(1, changes.get());
        // A cold process reads the same list from disk.
        HomeStore again = newStore();
        assertEquals(2, again.cards().size());
        assertEquals(store.rev(), again.rev());
    }

    @Test
    public void ifRevAnswers304AndChangesNothing() {
        store.refresh("first");
        int before = changes.get();
        assertTrue(store.refresh("second"));
        assertEquals("GET v1/home?if_rev=" + plugin.rev, plugin.requests.get(plugin.requests.size() - 1));
        assertEquals("unchanged", store.lastStatus());
        assertEquals(before, changes.get());
    }

    @Test
    public void aBotUpdateIsPulledAfterTheEvent() {
        store.refresh("first");
        JsonObject parcel = plugin.cards.get("b1.parcel");
        parcel.getAsJsonObject("fields").addProperty("current", 3);
        parcel.addProperty("updated_at", 5000);
        plugin.rev++;
        JsonObject event = new JsonObject();
        event.addProperty("kind", "update");
        event.addProperty("id", "b1.parcel");
        assertTrue(store.handleEvent(event));
        store.refresh("event");
        assertEquals("Доставлена · 100%", store.card("b1.parcel").content().line());
        assertEquals(5000, store.card("b1.parcel").dataTime());
    }

    @Test
    public void aRemoveEventDropsTheCardAtOnce() {
        store.refresh("first");
        JsonObject event = new JsonObject();
        event.addProperty("kind", "remove");
        event.addProperty("bot", "b1");
        event.addProperty("slug", "parcel");
        int before = changes.get();
        store.handleEvent(event);
        assertNull(store.card("b1.parcel"));
        assertEquals(before + 1, changes.get());
    }

    @Test
    public void anOlderServerHasNoHomeCards() {
        store.refresh("first");
        plugin.listStatus = 404;
        // The known list asks with if_rev; a plugin without the route answers 404 either way.
        assertFalse(store.refresh("old"));
        assertFalse(store.supported());
        assertTrue(store.unsupported());
        // A passing 404 keeps what was read (only the feature flag moves); the next good answer clears the flag.
        assertEquals(2, store.cards().size());
        plugin.listStatus = 0;
        store.refresh("back");
        assertTrue(store.supported());
    }

    @Test
    public void sixtyOfflineTapsGoInRequestsOfFiftyAtMost() {
        plugin.clock = clock;
        store.refresh("first");
        plugin.offline = true;
        for (int i = 0; i < 60; i++) store.score("b1.pickleball", 0, 1);
        assertEquals(60, store.drainOps());
        assertEquals("Мы 60 : 0 Они", store.card("b1.pickleball").content().line());
        plugin.offline = false;
        // 50 go at once; the next 10 meet the server's 50 ops / 10 s (429) and wait, none dropped.
        assertEquals(10, store.drainOps());
        assertEquals(50, scoreOnServer(0));
        assertEquals("Мы 60 : 0 Они", store.card("b1.pickleball").content().line());
        for (String body : plugin.bodies) {
            if (body.contains("op_id")) assertTrue(body.split("op_id", -1).length - 1 <= HomeStore.MAX_OPS_PER_REQUEST);
        }
        clock.advance(10_001);
        assertEquals(0, store.drainOps());
        assertEquals(60, scoreOnServer(0));
        assertEquals("Мы 60 : 0 Они", store.card("b1.pickleball").content().line());
    }

    @Test
    public void aSignedOutStoreWritesNothing() {
        store.refresh("first");
        store.score("b1.pickleball", 0, 1);
        store.close();
        files.delete(HomeStore.dirOf("user-1"));
        // A request that was on its way when the person signed out finishes after the delete.
        store.refresh("late");
        store.drainOps();
        store.score("b1.pickleball", 0, 1);
        assertFalse(files.exists(HomeStore.dirOf("user-1") + "/home.json"));
        assertFalse(files.exists(HomeStore.dirOf("user-1") + "/ops.json"));
    }

    int scoreOnServer(int side) {
        return plugin.cards.get("b1.pickleball").getAsJsonObject("fields").getAsJsonArray("sides").get(side).getAsJsonObject().get("score").getAsInt();
    }

    @Test
    public void aRefusedSessionIsSignedOutAndKeepsTheCards() {
        store.refresh("first");
        plugin.listStatus = 401;
        assertFalse(store.refresh("revoked"));
        assertTrue(store.unauthorized());
        assertEquals(2, store.cards().size());
        assertEquals(HomeWidgetRules.State.SIGNED_OUT, HomeWidgetRules.state("b1.parcel", true, store.unauthorized(), false, true, false, store.card("b1.parcel")));
        plugin.listStatus = 0;
        store.refresh("back");
        assertFalse(store.unauthorized());
    }

    @Test
    public void offlineKeepsTheLastList() {
        store.refresh("first");
        plugin.offline = true;
        assertFalse(store.refresh("offline"));
        assertEquals(2, store.cards().size());
        assertEquals("offline", store.lastStatus());
    }

    @Test
    public void personRemoveDeletesOnTheServer() {
        store.refresh("first");
        assertTrue(store.remove("b1.parcel"));
        assertTrue(plugin.requests.contains("DELETE v1/home/widgets/b1/parcel"));
        assertNull(store.card("b1.parcel"));
        assertFalse(plugin.cards.containsKey("b1.parcel"));
        // Already gone on the server: 404 is gone here too.
        assertTrue(store.remove("b1.parcel"));
    }

    @Test
    public void scoreTapsShowAtOnceThenTheServerTakesThem() {
        store.refresh("first");
        HomeCard shown = store.score("b1.pickleball", 0, 1);
        store.score("b1.pickleball", 0, 1);
        shown = store.score("b1.pickleball", 0, 1);
        assertEquals("Мы 3 : 0 Они", shown.content().line());
        assertEquals("Мы 3 : 0 Они", store.card("b1.pickleball").content().line());
        assertEquals(3, store.pendingOps());
        // One request for the card, three ops in it.
        assertEquals(0, store.drainOps());
        assertEquals(1, countRequests("POST v1/home/widgets/b1/pickleball/action"));
        assertTrue(plugin.bodies.get(plugin.bodies.size() - 1).contains("\"op_id\""));
        assertEquals(3, plugin.cards.get("b1.pickleball").getAsJsonObject("fields").getAsJsonArray("sides").get(0).getAsJsonObject().get("score").getAsInt());
        assertEquals("Мы 3 : 0 Они", store.card("b1.pickleball").content().line());
    }

    @Test
    public void offlineTapsWaitAndGoOnce() {
        store.refresh("first");
        store.score("b1.pickleball", 0, 1);
        plugin.offline = true;
        store.score("b1.pickleball", 1, 1);
        assertEquals(2, store.drainOps());
        assertEquals("Мы 1 : 1 Они", store.card("b1.pickleball").content().line());
        // Survives a relaunch.
        HomeStore again = newStore();
        assertEquals(2, again.pendingOps());
        assertEquals("Мы 1 : 1 Они", again.card("b1.pickleball").content().line());
        plugin.offline = false;
        assertEquals(0, again.drainOps());
        JsonObject fields = plugin.cards.get("b1.pickleball").getAsJsonObject("fields");
        assertEquals(1, fields.getAsJsonArray("sides").get(1).getAsJsonObject().get("score").getAsInt());
        // A retry of the same op ids is a duplicate on the server, never counted twice.
        assertEquals(2, plugin.seenOps.size());
    }

    @Test
    public void aServerThatAppliedButWhoseAnswerWasLostCountsOnce() {
        store.refresh("first");
        store.score("b1.pickleball", 0, 1);
        plugin.loseActionAnswer = true;
        assertEquals(1, store.drainOps());
        plugin.loseActionAnswer = false;
        // The same op id again: a duplicate on the server, the score stays 1 and the op leaves the queue.
        assertEquals(0, store.drainOps());
        assertEquals(1, plugin.seenOps.size());
        assertEquals("Мы 1 : 0 Они", store.card("b1.pickleball").content().line());
        assertEquals(1, plugin.cards.get("b1.pickleball").getAsJsonObject("fields").getAsJsonArray("sides").get(0).getAsJsonObject().get("score").getAsInt());
    }

    @Test
    public void minusAtZeroStaysZero() {
        store.refresh("first");
        HomeCard shown = store.score("b1.pickleball", 1, -1);
        assertEquals("Мы 0 : 0 Они", shown.content().line());
        store.drainOps();
        assertEquals("Мы 0 : 0 Они", store.card("b1.pickleball").content().line());
    }

    @Test
    public void aRejectedActionDropsTheOps() {
        store.refresh("first");
        store.score("b1.pickleball", 0, 1);
        plugin.actionStatus = 409;
        assertEquals(0, store.drainOps());
        assertEquals("Мы 0 : 0 Они", store.card("b1.pickleball").content().line());
    }

    @Test
    public void aRateLimitKeepsTheOps() {
        store.refresh("first");
        store.score("b1.pickleball", 0, 1);
        plugin.actionStatus = 429;
        assertEquals(1, store.drainOps());
        plugin.actionStatus = 0;
        // The next pull sends them.
        store.refresh("later");
        assertEquals(0, store.pendingOps());
    }

    @Test
    public void oldOpsAreDroppedUnsent() {
        store.refresh("first");
        store.score("b1.pickleball", 0, 1);
        plugin.offline = true;
        clock.advanceWall(HomeOps.MAX_AGE_MS + 1);
        plugin.offline = false;
        assertEquals(0, store.drainOps());
        assertEquals(0, countRequests("POST v1/home/widgets/b1/pickleball/action"));
    }

    @Test
    public void onlyScoreboardsTakeTaps() {
        store.refresh("first");
        assertNull(store.score("b1.parcel", 0, 1));
        assertNull(store.score("b1.pickleball", 2, 1));
        assertNull(store.score("b1.nothing", 0, 1));
        assertEquals(0, store.pendingOps());
    }

    @Test
    public void expiredCardsAreGone() {
        plugin.cards.get("b1.parcel").addProperty("expires_at", clock.wallMs() + 1000);
        plugin.rev++;
        store.refresh("first");
        assertNotNull(store.card("b1.parcel"));
        clock.advanceWall(2000);
        assertNull(store.card("b1.parcel"));
        assertEquals(1, store.cards().size());
    }

    int countRequests(String what) {
        int n = 0;
        for (String r : plugin.requests) if (r.equals(what)) n++;
        return n;
    }
}
