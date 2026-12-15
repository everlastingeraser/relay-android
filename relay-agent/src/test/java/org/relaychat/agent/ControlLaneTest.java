package org.relaychat.agent;

import com.google.gson.JsonObject;

import org.junit.After;
import org.junit.Test;
import org.relaychat.agent.session.AgentHost;
import org.relaychat.agent.wire.AgentCommand;
import org.relaychat.agent.wire.AgentResult;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Agent control's lane in the session (docs/relay-agent-control.md, decisions 1 and 2): app_control in the ack only
 * with a host, ui_* claimed only in front, answered by the host with no consent, no task page and no queue.
 */
public class ControlLaneTest {
    private final List<Fakes.Device> devices = new ArrayList<Fakes.Device>();

    @After
    public void tearDown() {
        for (Fakes.Device d : devices) d.session.stop();
    }

    static final class Control implements AgentHost.Control {
        final AtomicInteger runs = new AtomicInteger();
        volatile String lastAction;
        volatile String lastThread;

        @Override
        public AgentResult run(AgentCommand command) {
            runs.incrementAndGet();
            lastAction = command.action;
            lastThread = Thread.currentThread().getName();
            AgentResult r = AgentResult.ok("screen");
            JsonObject screen = new JsonObject();
            screen.addProperty("kind", "chats");
            r.extra.add("screen", screen);
            return r;
        }
    }

    private Fakes.Device device(FakePlugin plugin, Control control) {
        Fakes.Device d = new Fakes.Device("ctl-" + devices.size(), plugin);
        if (control != null) d.session.setControl(control);
        devices.add(d);
        return d;
    }

    private static FakePlugin.Record send(FakePlugin plugin, String action) {
        return plugin.send(System.nanoTime() + "-" + action, action, Fakes.args("{}"), 3_000);
    }

    private static boolean answered(final FakePlugin.Record r, long ms) {
        return Fakes.await(new Fakes.Condition() {
            @Override
            public boolean holds() {
                return r.result != null;
            }
        }, ms);
    }

    @Test
    public void uiScreenRunsOnTheControlLaneWithoutConsentOrPage() {
        FakePlugin plugin = new FakePlugin();
        Control control = new Control();
        Fakes.Device d = device(plugin, control);
        FakePlugin.Record r = send(plugin, "ui_screen");
        assertTrue(answered(r, 6_000));
        JsonObject result = r.resultJson();
        assertTrue(result.toString(), result.get("ok").getAsBoolean());
        assertEquals("chats", result.getAsJsonObject("screen").get("kind").getAsString());
        assertEquals("ui_screen", control.lastAction);
        assertTrue(control.lastThread, control.lastThread.startsWith("agent-control-"));
        assertEquals("no consent asked", 0, d.ui.asked.get());
        assertNull("no page opened", d.screens.page);
        boolean listed = false;
        for (String body : plugin.ackBodies) listed |= body.contains("\"app_control\"");
        assertTrue(plugin.ackBodies.toString(), listed);
    }

    @Test
    public void notClaimedInTheBackgroundOrWithoutAHost() {
        FakePlugin plugin = new FakePlugin();
        Control control = new Control();
        Fakes.Device d = device(plugin, control);
        d.app.foreground = false;
        FakePlugin.Record r = send(plugin, "ui_settings_set");
        assertFalse("not claimed in the background", answered(r, 1_500));
        assertNull(r.claimedBy);
        assertEquals(0, control.runs.get());

        FakePlugin other = new FakePlugin();
        device(other, null);
        FakePlugin.Record r2 = send(other, "ui_screen");
        assertFalse("a device without agent control never claims ui_*", answered(r2, 1_500));
        for (String body : other.ackBodies) assertFalse(body, body.contains("app_control"));
    }
}
