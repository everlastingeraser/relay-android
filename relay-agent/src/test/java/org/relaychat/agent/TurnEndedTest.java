package org.relaychat.agent;

import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * rc-1 QA BROW-041: after the bot answered, the pill kept «Работаю…» for the 20 s drive window and then «Думаю над…»
 * until the keep-awake gap. The bridge says when the bot's turn ended (its answer, or its finished progress post):
 * the task's pill goes idle at once; another bot's turn changes nothing.
 */
public class TurnEndedTest {
    private final List<Fakes.Device> devices = new ArrayList<Fakes.Device>();

    @After
    public void tearDown() {
        for (Fakes.Device d : devices) d.session.stop();
    }

    @Test
    public void theBotsAnswerEndsTheWorkingPill() {
        FakePlugin plugin = new FakePlugin();
        final Fakes.Device a = new Fakes.Device("turn-0", plugin);
        a.session.setOffscreen(true);
        devices.add(a);
        final FakePlugin.Record r = plugin.send("00000001-turn-4cc-8ddd-000000000001", "open", Fakes.args("{\"url\":\"https://github.example/login\"}"), 6_000);
        assertTrue("open answered", Fakes.await(new Fakes.Condition() {
            @Override
            public boolean holds() {
                return r.result != null;
            }
        }, 8_000));
        assertTrue("the pill shows the task at work", Fakes.await(new Fakes.Condition() {
            @Override
            public boolean holds() {
                return a.ui.presence != null && "working".equals(a.ui.presence.state);
            }
        }, 4_000));
        a.session.botTurnEnded("someone-else");
        Fakes.await(new Fakes.Condition() {
            @Override
            public boolean holds() {
                return false;
            }
        }, 300);
        assertEquals("another bot's answer changes nothing", "working", a.ui.presence.state);
        a.session.botTurnEnded(plugin.bot);
        assertTrue("the answer ends the working pill at once", Fakes.await(new Fakes.Condition() {
            @Override
            public boolean holds() {
                return a.ui.presence != null && "idle".equals(a.ui.presence.state);
            }
        }, 4_000));
        assertNotNull(a.ui.presence);
    }
}
