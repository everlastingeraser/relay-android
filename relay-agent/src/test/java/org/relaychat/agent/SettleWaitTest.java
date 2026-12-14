package org.relaychat.agent;

import org.junit.Test;
import org.relaychat.agent.page.AgentPage;
import org.relaychat.agent.session.Clock;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * docs/relay-browser-speed.md: the settle wait sleeps until the page's quiet window closes (extras settleLeft), at most
 * 120 ms a look and at least 15 ms, instead of a fixed 120 ms beat; the rule (loaded, quiet for quietMs) is unchanged.
 */
public class SettleWaitTest {
    /** A clock whose sleeps only advance its time, and are recorded. */
    static final class StepClock implements Clock {
        long now;
        final List<Long> sleeps = new ArrayList<Long>();

        @Override
        public long elapsedMs() {
            return now;
        }

        @Override
        public long wallMs() {
            return now;
        }

        @Override
        public void sleep(long ms) {
            sleeps.add(ms);
            now += ms;
        }
    }

    @Test
    public void sleepsUntilTheQuietWindowClosesAndNoLonger() {
        Fakes.Runtime runtime = new Fakes.Runtime();
        runtime.settleLeft.addAll(Arrays.asList(300, 40, 5, 0));
        StepClock clock = new StepClock();
        assertTrue(new AgentPage(runtime, clock).waitForSettle(350, 8000));
        // The first look after 80 ms; then 120 (300 capped), 40, 15 (5 floored); the fourth answer is 0: settled.
        assertEquals(Arrays.asList(80L, 120L, 40L, 15L), clock.sleeps);
    }

    @Test
    public void aQuietPageSettlesAtTheFirstLook() {
        Fakes.Runtime runtime = new Fakes.Runtime();
        StepClock clock = new StepClock();
        assertTrue(new AgentPage(runtime, clock).waitForSettle(350, 8000));
        assertEquals(Arrays.asList(80L), clock.sleeps);
    }

    @Test
    public void aDocumentThatIsNotReadyIsLookedAtEvery120msUntilTheTimeout() {
        Fakes.Runtime runtime = new Fakes.Runtime();
        for (int i = 0; i < 100; i++) runtime.settleLeft.add(-1);
        StepClock clock = new StepClock();
        assertFalse(new AgentPage(runtime, clock).waitForSettle(350, 500));
        assertEquals(Arrays.asList(80L, 120L, 120L, 120L, 120L), clock.sleeps);
    }

    // A slow load (docs/relay-browser-speed.md)

    @Test
    public void aSlowLoadEndsOnceItsNewDocumentIsParsedAndQuiet() {
        Fakes.Runtime runtime = new Fakes.Runtime();
        StepClock clock = new StepClock();
        runtime.clock = clock;
        runtime.loadingUntilMs = 30_000;
        // The old page answers first (the look before the load), then the new one: parsing, then quiet for a second.
        runtime.loadStates.addAll(Arrays.asList("{\"doc\":\"old\",\"parsed\":true,\"quiet\":9000}",
                "{\"doc\":\"new\",\"parsed\":false,\"quiet\":0}", "{\"doc\":\"new\",\"parsed\":true,\"quiet\":400}",
                "{\"doc\":\"new\",\"parsed\":true,\"quiet\":1200}"));
        new AgentPage(runtime, clock).load("https://slow.example/", 25_000);
        assertTrue("ended at " + clock.now, clock.now >= AgentPage.slowLoadAfterMs && clock.now < 4_000);
        assertTrue(runtime.isLoading());
    }

    @Test
    public void theDocumentBeingLeftNeverEndsTheWait() {
        Fakes.Runtime runtime = new Fakes.Runtime();
        StepClock clock = new StepClock();
        runtime.clock = clock;
        runtime.loadingUntilMs = 12_000;
        // Parsed and quiet, but the same document as before the load: the next page is still on its way.
        runtime.loadStates.add("{\"doc\":\"old\",\"parsed\":true,\"quiet\":9000}");
        new AgentPage(runtime, clock).load("https://slow.example/", 25_000);
        assertTrue("waited for the load: " + clock.now, clock.now >= 12_000);
    }

    @Test
    public void aLoadThatCannotTellItsDocumentsApartWaitsAsBefore() {
        Fakes.Runtime runtime = new Fakes.Runtime();
        StepClock clock = new StepClock();
        runtime.clock = clock;
        runtime.loadingUntilMs = 10_000;
        // No loadState (a page whose scripts do not answer): the wait is the old one.
        new AgentPage(runtime, clock).load("https://slow.example/", 25_000);
        assertTrue(clock.now >= 10_000);
    }
}

