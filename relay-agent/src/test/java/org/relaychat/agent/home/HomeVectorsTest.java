package org.relaychat.agent.home;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * The shared home-card vectors ({@code home/home-vectors.json}, the server's {@code infra/relay-browser/hub/home-vectors.json},
 * also run by the Go plugin and iOS's {@code VectorsTests}): every case the server accepts draws the same one-line text
 * here ({@link HomeContent#line()}).
 */
public class HomeVectorsTest {
    static JsonArray cases() throws Exception {
        try (InputStream in = HomeVectorsTest.class.getResourceAsStream("/home/home-vectors.json")) {
            assertNotNull("home/home-vectors.json (synced from the server)", in);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonArray();
        }
    }

    @Test
    public void everyAcceptedCaseDrawsItsLine() throws Exception {
        JsonArray all = cases();
        assertTrue(all.size() > 50);
        int checked = 0;
        StringBuilder failures = new StringBuilder();
        for (JsonElement e : all) {
            JsonObject c = e.getAsJsonObject();
            if (!c.get("accepted").getAsBoolean() || !c.has("line")) continue;
            JsonElement f = c.get("fields");
            HomeContent content = HomeContent.make("T", c.get("template").getAsString(), f.isJsonObject() ? f.getAsJsonObject() : null, null);
            String want = c.get("line").getAsString();
            if (!want.equals(content.line())) {
                failures.append(c.get("name").getAsString()).append(": «").append(content.line()).append("» != «").append(want).append("»\n");
            }
            checked++;
        }
        assertEquals("", failures.toString());
        assertEquals("every accepted case has a line", 47, checked);
    }

    @Test
    public void acceptedCasesAreNeverTitleOnlyUnlessTheLineIsEmpty() throws Exception {
        for (JsonElement e : cases()) {
            JsonObject c = e.getAsJsonObject();
            if (!c.get("accepted").getAsBoolean() || c.get("line").getAsString().isEmpty()) continue;
            HomeContent content = HomeContent.make("T", c.get("template").getAsString(), c.getAsJsonObject("fields"), null);
            assertTrue(c.get("name").getAsString(), content.kind != HomeContent.Kind.TITLE_ONLY);
        }
    }
}
