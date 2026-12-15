package org.relaychat.agent.control;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Chat references (iOS MattermostSync.agentChats) and «never yank» (decision 8; iOS RelayInterruption): typing is a
 * change within 8 s in another composer, the asking conversation is never busy, leaving it is.
 */
public class AgentChatsAndBusyTest {
    static final AgentChats.Chat TOWN = new AgentChats.Chat("c1", -1, "Town Square", "~town-square", null, 10);
    static final AgentChats.Chat OFF = new AgentChats.Chat("c2", -2, "Off-Topic", "~off-topic", null, 20);
    static final AgentChats.Chat PLAN_A = new AgentChats.Chat("c3", -3, "План релиза", "~plan-release", null, 30);
    static final AgentChats.Chat PLAN_B = new AgentChats.Chat("c4", -4, "План отпусков", "~plan-vacation", null, 40);
    static final AgentChats.Chat CAROL = new AgentChats.Chat("d1", 5, "Carol Smith", "@carol", null, 50);
    static final AgentChats.Chat VITALIK = new AgentChats.Chat("d2", 6, "Виталик", "@vitalik", "bot-v", 60);
    static final AgentChats.Chat HELPER = new AgentChats.Chat("d3", 7, "Helper", "@helper", "bot-h", 70);
    static final List<AgentChats.Chat> ALL = Arrays.asList(TOWN, OFF, PLAN_A, PLAN_B, CAROL, VITALIK, HELPER);

    @Test
    public void referencesByIdHandleAndTitle() {
        assertEquals(Arrays.asList(OFF), AgentChats.match(ALL, "c2"));
        assertEquals(Arrays.asList(TOWN), AgentChats.match(ALL, "~Town-Square"));
        assertEquals(Arrays.asList(CAROL), AgentChats.match(ALL, "@carol"));
        assertEquals(Arrays.asList(TOWN), AgentChats.match(ALL, "town square"));
        assertEquals(Arrays.asList(PLAN_A, PLAN_B), AgentChats.match(ALL, "план"));
        assertEquals(Arrays.asList(PLAN_A), AgentChats.match(ALL, "План релиза"));
        assertTrue(AgentChats.match(ALL, "~no-such").isEmpty());
        assertTrue(AgentChats.match(ALL, " ").isEmpty());
    }

    @Test
    public void whichAgent() {
        assertEquals(HELPER, AgentChats.agentBot(ALL, null, null)); // the newest bot DM
        assertEquals(VITALIK, AgentChats.agentBot(ALL, null, "bot-v")); // the bot of the latest agent work
        assertEquals(VITALIK, AgentChats.agentBot(ALL, "bot-v", "bot-h")); // the person's choice wins
        assertEquals(HELPER, AgentChats.agentBot(ALL, "bot-gone", null)); // a chosen bot without a DM falls back
        assertNull(AgentChats.agentBot(Arrays.asList(TOWN), null, null));
    }

    private static Interruption.State state(Long topChat) {
        Interruption.State s = new Interruption.State();
        s.topChat = topChat;
        return s;
    }

    @Test
    public void typingIsAChangeWithinEightSecondsElsewhere() {
        Interruption i = new Interruption();
        long t = 1_000_000;
        i.sample(-1L, "", t);
        i.sample(-1L, "", t + 1_000);
        assertFalse("an unchanged composer is not typing", i.typingRecently(null, t + 1_000));
        i.sample(-1L, "hel", t + 2_000);
        assertTrue(i.typingRecently(null, t + 2_000));
        assertTrue(i.typingRecently(6L, t + 9_000));
        assertFalse("the asking conversation is never busy", i.typingRecently(-1L, t + 3_000));
        assertFalse("8 s later it is a draft", i.typingRecently(null, t + 10_000));
        // Switching chats with a draft in the new one is not typing.
        i.sample(-2L, "old draft", t + 20_000);
        assertFalse(i.typingRecently(null, t + 20_500));
    }

    @Test
    public void busyReasonsInOrder() {
        Interruption i = new Interruption();
        long now = 5_000_000;
        assertNull("in the DM it asked from", i.busy(state(6L), 6L, now));
        assertEquals("left", i.busy(state(-1L), 6L, now));
        assertEquals("left", i.busy(state(null), 6L, now));
        Interruption.State sheet = state(-1L);
        sheet.agentSheetInFront = true;
        assertNull("the agent's sheet is the conversation", i.busy(sheet, 6L, now));
        assertNull("no origin: nothing to leave", i.busy(state(-1L), null, now));
        Interruption.State s = state(6L);
        s.modal = true;
        assertEquals("modal", i.busy(s, 6L, now));
        s.media = true;
        assertEquals("media", i.busy(s, 6L, now));
        i.sample(-1L, "", now - 3_000);
        i.sample(-1L, "x", now - 2_000);
        assertEquals("typing", i.busy(s, 6L, now));
        s.recording = true;
        assertEquals("recording", i.busy(s, 6L, now));
        s.inCall = true;
        assertEquals("call", i.busy(s, 6L, now));
    }
}
