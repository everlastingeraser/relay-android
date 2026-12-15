package org.relaychat.agent.home;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.TimeZone;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** The templates' content beyond the line (what each size draws), the stamp, the ops, the widget's rules. */
public class HomeContentTest {
    static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    static HomeContent make(String template, String fields) {
        return HomeContent.make("Card", template, json(fields), null);
    }

    @Test
    public void titleFromFieldsWinsAndToneAndVisualAreRead() {
        HomeContent c = HomeContent.make("Card", "stat", json("{\"title\":\" Погода \",\"value\":-3,\"unit\":\"°C\",\"tone\":\"info\"}"), json("{\"icon\":\"🌤\"}"));
        assertEquals("Погода", c.title);
        assertEquals(HomeContent.Tone.INFO, c.tone);
        assertEquals("🌤", c.icon);
        assertTrue(c.tight);
        assertEquals("Погода, -3°C", c.spoken());
    }

    @Test
    public void unknownTemplateOrMissingValueIsTheTitleAlone() {
        assertEquals(HomeContent.Kind.TITLE_ONLY, make("gauge", "{\"value\":1}").kind);
        assertEquals(HomeContent.Kind.TITLE_ONLY, make("stat", "{\"value\":true}").kind);
        assertEquals(HomeContent.Kind.TITLE_ONLY, make("list", "{\"rows\":[]}").kind);
        assertEquals(HomeContent.Kind.TITLE_ONLY, make("note", "{\"text\":\"  \\n \"}").kind);
        assertEquals(HomeContent.Kind.TITLE_ONLY, make("scoreboard", "{\"sides\":[{\"name\":\"A\",\"score\":1}]}").kind);
        assertEquals(HomeContent.Kind.PICTURE, make("snapshot", "{}").kind);
        assertEquals(HomeContent.Kind.TITLE_ONLY, HomeContent.make("Card", "stat", null, null).kind);
    }

    @Test
    public void statSparkAndDeltaAndPercentFraction() {
        HomeContent c = make("stat", "{\"value\":\"54\",\"unit\":\"%\",\"delta\":-2,\"trend\":\"down\",\"spark\":[1,\"x\",2,3]}");
        assertArrayEquals(new double[]{1, 2, 3}, c.spark, 0);
        assertEquals("-2", c.delta);
        assertEquals("down", c.trend);
        assertEquals(0.54, c.fraction(), 1e-9);
        assertNull(make("stat", "{\"value\":3,\"unit\":\"бар\"}").fraction());
    }

    @Test
    public void progressSteps() {
        HomeContent c = make("progress", "{\"steps\":[\"a\",\"b\",\"c\",\"d\",\"e\",\"f\",\"g\"],\"current\":9,\"eta\":\"завтра\",\"caption\":\"DHL\"}");
        assertEquals(6, c.steps.size());
        assertEquals(Integer.valueOf(5), c.current);
        assertEquals(100.0, c.percent, 0);
        assertEquals("завтра", c.eta);
        assertEquals(1.0, c.fraction(), 0);
    }

    @Test
    public void listRowsCutAtEightWithStates() {
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < 10; i++) rows.append(i > 0 ? "," : "").append("{\"label\":\"r").append(i).append("\",\"state\":\"").append(i == 0 ? "ok" : "neutral").append("\"}");
        HomeContent c = make("list", "{\"rows\":[" + rows + "]}");
        assertEquals(8, c.rows.size());
        assertEquals(HomeContent.Tone.OK, c.rows.get(0).state);
        assertNull(c.rows.get(1).state);
    }

    @Test
    public void noteLinesAndWhen() {
        HomeContent c = make("note", "{\"text\":\"\\n Повестка \\n• риски\\n\\n• сроки\\n \",\"when\":\"2026-12-15T14:30:00+03:00\",\"caption\":\"Переговорка\"}");
        assertEquals(Arrays.asList("Повестка", "• риски", "", "• сроки"), c.lines);
        assertEquals(Long.valueOf(1797334200000L), c.whenMs);
        assertEquals(Long.valueOf(1797334200000L), HomeContent.parseIso("2026-12-15T11:30:00Z"));
        assertEquals(Long.valueOf(1797334200250L), HomeContent.parseIso("2026-12-15T11:30:00.250+00:00"));
        assertNull(HomeContent.parseIso("2026-12-15T14:30:00"));
        assertEquals(Long.valueOf(1765798200000L), make("note", "{\"when\":1765798200000}").whenMs);
        assertEquals(Collections.emptyList(), make("note", "{\"when\":1765798200000}").lines);
    }

    @Test
    public void scoreboardServingAndStep() {
        HomeContent c = make("scoreboard", "{\"sides\":[{\"name\":\"Мы\",\"score\":7},{\"name\":\"Они\",\"score\":5}],\"serving\":1,\"step\":2,\"caption\":\"Сет 2\"}");
        assertEquals(Integer.valueOf(1), c.serving);
        assertEquals(2, c.step);
        assertEquals("Сет 2", c.caption);
        assertEquals(1, make("scoreboard", "{\"sides\":[{\"name\":\"A\",\"score\":0},{\"name\":\"B\",\"score\":0}]}").step);
    }

    // MARK: Stamp

    static final TimeZone MSK = TimeZone.getTimeZone("Europe/Moscow");

    @Test
    public void stampTodayAndBeforeInBothLanguages() {
        long now = HomeContent.parseIso("2026-12-15T18:00:00+03:00");
        long at = HomeContent.parseIso("2026-12-15T14:05:00+03:00");
        assertEquals("Обновлено в 14:05", HomeStamp.make(at, 0, now, true, MSK, HomeStamp.simple(MSK)).text);
        assertEquals("Updated at 14:05", HomeStamp.make(at, 0, now, false, MSK, HomeStamp.simple(MSK)).text);
        long before = HomeContent.parseIso("2026-12-12T23:59:00+03:00");
        assertEquals("Обновлено 12.12.26", HomeStamp.make(before, 0, now, true, MSK, HomeStamp.simple(MSK)).text);
        assertEquals("Updated 12.12.26", HomeStamp.make(before, 0, now, false, MSK, HomeStamp.simple(MSK)).text);
        assertNull(HomeStamp.make(0, 0, now, true, MSK, HomeStamp.simple(MSK)));
    }

    @Test
    public void stampTurnsStaleAfterStaleAfter() {
        long at = HomeContent.parseIso("2026-12-15T14:00:00+03:00");
        assertFalse(HomeStamp.make(at, 3600, at + 3600_000, false, MSK, HomeStamp.simple(MSK)).stale);
        assertTrue(HomeStamp.make(at, 3600, at + 3600_001, false, MSK, HomeStamp.simple(MSK)).stale);
        assertFalse(HomeStamp.make(at, 0, at + 30L * 86400_000, false, MSK, HomeStamp.simple(MSK)).stale);
    }

    @Test
    public void stampNextChangeIsMidnightOrTheStaleMoment() {
        long at = HomeContent.parseIso("2026-12-15T23:00:00+03:00");
        long now = at + 60_000;
        assertEquals((long) HomeContent.parseIso("2026-12-16T00:00:00+03:00"), HomeStamp.nextChange(at, 0, now, MSK));
        assertEquals(at + 1800_000, HomeStamp.nextChange(at, 1800, now, MSK));
        assertEquals(0, HomeStamp.nextChange(at, 0, at + 86400_000, MSK));
    }

    // MARK: Ops

    @Test
    public void opsApplyClampedAndLeaveOtherFields() {
        JsonObject f = json("{\"caption\":\"Сет 2\",\"sides\":[{\"name\":\"A\",\"score\":1},{\"name\":\"B\",\"score\":9998}]}");
        JsonObject out = HomeOps.apply(Arrays.asList(
                new HomeOps.Op("1", "b.s", 0, -1, 0), new HomeOps.Op("2", "b.s", 0, -1, 0), new HomeOps.Op("3", "b.s", 1, 5, 0), new HomeOps.Op("4", "b.s", 7, 1, 0)), f);
        assertEquals("A 0 : 9999 B", HomeContent.make("t", "scoreboard", out, null).line());
        assertEquals("Сет 2", out.get("caption").getAsString());
        // The input is untouched.
        assertEquals(1, f.getAsJsonArray("sides").get(0).getAsJsonObject().get("score").getAsInt());
    }

    // MARK: Widget rules

    @Test
    public void sizeBuckets() {
        assertEquals(HomeWidgetRules.Size.SMALL, HomeWidgetRules.size(140, 150));
        assertEquals(HomeWidgetRules.Size.SMALL, HomeWidgetRules.size(140, 400));
        assertEquals(HomeWidgetRules.Size.MEDIUM, HomeWidgetRules.size(300, 150));
        assertEquals("a Pixel 4x2", HomeWidgetRules.Size.MEDIUM, HomeWidgetRules.size(360, 233));
        assertEquals("a Pixel 2x2", HomeWidgetRules.Size.SMALL, HomeWidgetRules.size(172, 233));
        assertEquals("a wide-cell 2x2", HomeWidgetRules.Size.SMALL, HomeWidgetRules.size(230, 230));
        assertEquals("a Pixel 4x4", HomeWidgetRules.Size.LARGE, HomeWidgetRules.size(360, 483));
        assertEquals(HomeWidgetRules.Size.LARGE, HomeWidgetRules.size(300, 320));
        assertEquals(HomeWidgetRules.Size.MEDIUM, HomeWidgetRules.size(0, 0));
    }

    @Test
    public void widgetStates() {
        HomeCard card = HomeCard.fromView(FakeHomePlugin.view("b", "s", "T", "stat", json("{\"value\":1}"), 1));
        assertEquals(HomeWidgetRules.State.CARD, HomeWidgetRules.state("b.s", true, false, false, true, false, card));
        assertEquals(HomeWidgetRules.State.REMOVED, HomeWidgetRules.state("b.s", true, false, false, true, false, null));
        assertEquals(HomeWidgetRules.State.EMPTY, HomeWidgetRules.state(null, true, false, false, true, false, null));
        assertEquals(HomeWidgetRules.State.SIGNED_OUT, HomeWidgetRules.state("b.s", false, false, false, true, false, card));
        assertEquals(HomeWidgetRules.State.UNSUPPORTED, HomeWidgetRules.state("b.s", true, false, true, true, false, null));
        // A card kept from before an older server's 404 is still drawn.
        assertEquals(HomeWidgetRules.State.CARD, HomeWidgetRules.state("b.s", true, false, true, true, false, card));
        // The list not read yet on this device: not «removed».
        assertEquals(HomeWidgetRules.State.LOADING, HomeWidgetRules.state("b.s", true, false, false, false, false, null));
        // Relay's passcode lock hides every value; signed out still wins (nothing to unlock).
        assertEquals(HomeWidgetRules.State.LOCKED, HomeWidgetRules.state("b.s", true, false, false, true, true, card));
        assertEquals(HomeWidgetRules.State.SIGNED_OUT, HomeWidgetRules.state("b.s", false, false, false, true, true, card));
    }

    @Test
    public void addLinkRoundTrips() {
        String link = HomeWidgetRules.addLink("wkknx6834ty1bbq367n5w99btr", "parcel.dhl");
        assertEquals("relay://home/add?bot=wkknx6834ty1bbq367n5w99btr&slug=parcel.dhl", link);
        assertArrayEquals(new String[]{"wkknx6834ty1bbq367n5w99btr", "parcel.dhl"}, HomeWidgetRules.parseAdd(link));
        assertNull(HomeWidgetRules.parseAdd("relay://home?key=x"));
        assertNull(HomeWidgetRules.parseAdd("relay://home/add?bot=b"));
        assertNull(HomeWidgetRules.parseAdd("https://home/add?bot=b&slug=s"));
        assertArrayEquals(new String[]{"b", "a b"}, HomeWidgetRules.parseAdd("relay://home/add/?slug=a%20b&bot=b"));
    }

    @Test
    public void cardIdsSplitAtTheFirstDot() {
        assertArrayEquals(new String[]{"bot", "slug.with.dots"}, HomeCard.splitId("bot.slug.with.dots"));
        assertNull(HomeCard.splitId("nodot"));
        assertNull(HomeCard.splitId(".x"));
    }

    @Test
    public void liveCardsAreStaleAfterTwiceTheirEvery() {
        JsonObject v = FakeHomePlugin.view("b", "s", "T", "stat", json("{\"value\":1}"), 1000);
        v.add("live", json("{\"app\":\"a\",\"widget\":\"w\",\"every\":900}"));
        v.addProperty("checked_at", 5000);
        HomeCard c = HomeCard.fromView(v);
        assertEquals(1800, c.staleAfterSec);
        assertEquals(5000, c.dataTime());
        v.addProperty("stale_after", 60);
        assertEquals(60, HomeCard.fromView(v).staleAfterSec);
    }
}
