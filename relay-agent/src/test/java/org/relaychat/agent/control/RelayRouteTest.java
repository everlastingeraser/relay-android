package org.relaychat.agent.control;

import com.google.gson.JsonObject;

import org.junit.Test;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Routes and relay://go links (docs/relay-agent-control.md, "(b)"; iOS RelayAgentControlTests.RelayRouteTests). */
public class RelayRouteTest {
    private static RelayRoute r(RelayRoute.Destination to, String... kv) {
        Map<String, String> f = new LinkedHashMap<String, String>();
        for (int i = 0; i + 1 < kv.length; i += 2) f.put(kv[i], kv[i + 1]);
        return new RelayRoute(to, f);
    }

    private static JsonObject json(String s) {
        return com.google.gson.JsonParser.parseString(s).getAsJsonObject();
    }

    @Test
    public void everyDestinationRoundTripsThroughItsLink() {
        List<RelayRoute> samples = Arrays.asList(
                r(RelayRoute.Destination.CHATS), r(RelayRoute.Destination.CHAT, "channel", "~town-square"),
                r(RelayRoute.Destination.THREAD, "post", "abcdefghijklmnopqrstuvwxyz"),
                r(RelayRoute.Destination.THREAD, "query", "релиз 2.4 & план"),
                r(RelayRoute.Destination.MESSAGE, "post", "p1"), r(RelayRoute.Destination.PROFILE, "user", "@carol"),
                r(RelayRoute.Destination.SETTINGS, "page", "notifications", "setting", "notifications.push"),
                r(RelayRoute.Destination.HUB), r(RelayRoute.Destination.APPS), r(RelayRoute.Destination.APP, "app", "weather"),
                r(RelayRoute.Destination.BROWSER, "url", "https://example.com/a?b=c&d=e+f"),
                r(RelayRoute.Destination.SEARCH, "query", "1+1=2"), r(RelayRoute.Destination.FOLDER, "folder", "Engineering"),
                r(RelayRoute.Destination.AGENT), r(RelayRoute.Destination.BACK));
        for (RelayRoute route : samples) {
            RelayRoute.Parsed parsed = RelayRoute.parseUrl(route.url());
            assertNotNull(route.url(), parsed);
            assertTrue(route.url() + " " + parsed.error, parsed.ok());
            assertEquals(route.url(), route, parsed.route);
        }
    }

    @Test
    public void linkMatchesHermesFormat() {
        // tools/hermes-relay-browser agent_control.route_link prints the same order: to first, then the fields.
        assertEquals("relay://go?to=settings&page=appearance", r(RelayRoute.Destination.SETTINGS, "page", "appearance").url());
        assertEquals("relay://go?to=search&query=1%2B1%3D2", r(RelayRoute.Destination.SEARCH, "query", "1+1=2").url());
    }

    @Test
    public void otherRelayHostsAreNotRoutes() {
        assertNull(RelayRoute.parseUrl("relay://agent?task=x"));
        assertNull(RelayRoute.parseUrl("relay://chat.example.com/team/pl/abc"));
        assertNull(RelayRoute.parseUrl("https://go/x"));
        assertNull(RelayRoute.parseUrl("relay://good?to=chats"));
        assertNotNull(RelayRoute.parseUrl("RELAY://GO?to=chats"));
    }

    @Test
    public void badRoutes() {
        RelayRoute.Parsed moon = RelayRoute.parse(json("{\"to\":\"moon\"}"));
        assertFalse(moon.ok());
        assertEquals("unknown_destination", moon.error.kind);
        assertEquals("moon", moon.error.detail);
        RelayRoute.Parsed thread = RelayRoute.parse(json("{\"to\":\"thread\"}"));
        assertEquals("missing_field", thread.error.kind);
        assertEquals("post|query", thread.error.detail);
        assertEquals("url", RelayRoute.parse(json("{\"to\":\"browser\",\"url\":\"javascript:alert(1)\"}")).error.detail);
        assertEquals(r(RelayRoute.Destination.MESSAGE, "post", "12"), RelayRoute.parse(json("{\"to\":\"Message\",\"post\":12}")).route);
        // Unknown fields are dropped, empty ones too.
        assertEquals(r(RelayRoute.Destination.HUB), RelayRoute.parse(json("{\"to\":\"hub\",\"evil\":\"x\",\"page\":\"\"}")).route);
        assertEquals("bad_url", RelayRoute.parseUrl("relay://go?to=chat&channel=%zz").error.kind);
    }
}
