package org.relaychat.agent.context;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** {@link TypedAddress}: what the browser's address field loads for an address typed without a scheme. */
public class TypedAddressTest {
    @Test
    public void keepsThePathAsTyped() {
        // The campaign's scenario 5: Telegram's field loaded https://en.wikipedia.org/wiki/Moka_pot/ (a missing article).
        assertEquals("https://en.wikipedia.org/wiki/Moka_pot", TypedAddress.https("en.wikipedia.org/wiki/Moka_pot"));
        assertEquals("https://en.wikipedia.org/wiki/French_press", TypedAddress.https("  en.wikipedia.org/wiki/French_press "));
        assertEquals("https://example.com/a/b/", TypedAddress.https("example.com/a/b/"));
    }

    @Test
    public void aBareHostGetsTheRootPath() {
        assertEquals("https://wikipedia.org/", TypedAddress.https("wikipedia.org"));
        // A local address opens over http (iOS QA 2026-12-14, B7).
        assertEquals("http://127.0.0.1:8893/", TypedAddress.https("127.0.0.1:8893"));
        assertEquals("http://127.0.0.1:8893/index.html", TypedAddress.https("127.0.0.1:8893/index.html"));
    }

    @Test
    public void queryAndFragmentStayAfterTheRootPath() {
        assertEquals("https://example.com/?q=moka", TypedAddress.https("example.com?q=moka"));
        assertEquals("https://example.com/#top", TypedAddress.https("example.com#top"));
        assertEquals("https://example.com/search?q=a/b#x", TypedAddress.https("example.com/search?q=a/b#x"));
        assertEquals("https://example.com/?next=/a", TypedAddress.https("example.com?next=/a"));
    }

    @Test
    public void notForSchemesOrEmptyText() {
        assertNull(TypedAddress.https(null));
        assertNull(TypedAddress.https("   "));
        assertNull(TypedAddress.https("https://example.com/a"));
        assertNull(TypedAddress.https("/just/a/path"));
    }

    @Test
    public void localAddressesAreLocal() {
        org.junit.Assert.assertTrue(TypedAddress.isLocal("127.0.0.1:8895/dns.html"));
        org.junit.Assert.assertTrue(TypedAddress.isLocal("localhost:3000"));
        org.junit.Assert.assertTrue(TypedAddress.isLocal("192.168.1.1"));
        org.junit.Assert.assertFalse(TypedAddress.isLocal("example.com"));
        org.junit.Assert.assertFalse(TypedAddress.isLocal("300.1.1.1"));
        org.junit.Assert.assertFalse(TypedAddress.isLocal("8.8.8.8"));
        org.junit.Assert.assertTrue(TypedAddress.isLocal("printer.local"));
        org.junit.Assert.assertFalse(TypedAddress.isLocal("1.2.3"));
        org.junit.Assert.assertFalse(TypedAddress.isLocal("http://127.0.0.1"));
        org.junit.Assert.assertFalse(TypedAddress.isLocal(null));
        assertEquals("https://example.com/", TypedAddress.https("example.com"));
    }
}
