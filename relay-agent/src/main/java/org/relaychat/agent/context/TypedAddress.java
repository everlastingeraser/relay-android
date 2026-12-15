package org.relaychat.agent.context;

/**
 * An address the person typed into the browser's address field without a scheme ({@code en.wikipedia.org/wiki/Moka_pot}):
 * the https URL it means. Telegram's address field made the whole text the host and appended "/"
 * ({@code https://en.wikipedia.org/wiki/Moka_pot/}), so every typed address with a path opened the wrong page
 * (found by the end-to-end campaign, scenario 5: Wikipedia's "article not found" for {@code Moka_pot/}).
 */
public final class TypedAddress {
    private TypedAddress() {
    }

    /**
     * {@code https://} + the typed text, with "/" as the path when it has none ({@code example.com?q=1} →
     * {@code https://example.com/?q=1}); the path, query and fragment are kept as typed. Null for empty text or text
     * that already names a scheme ({@code ://}).
     */
    public static String https(String typed) {
        if (typed == null) return null;
        String t = typed.trim();
        if (t.isEmpty() || t.contains("://")) return null;
        int cut = t.length();
        for (char c : new char[]{'/', '?', '#'}) {
            int i = t.indexOf(c);
            if (i >= 0 && i < cut) cut = i;
        }
        String host = t.substring(0, cut);
        String rest = t.substring(cut);
        if (host.isEmpty()) return null;
        if (rest.isEmpty() || rest.charAt(0) != '/') rest = "/" + rest;
        return (isLocal(t) ? "http://" : "https://") + host + rest;
    }

    /**
     * A local address typed without a scheme: {@code localhost} or an IPv4 literal, with an optional port and path
     * ({@code 127.0.0.1:8895/dns.html}). It opens over http, as browsers open it; with https a dev server or a router
     * failed, and {@code Uri.parse} took "127.0.0.1" for the scheme so the address field loaded nothing at all (iOS QA
     * 2026-12-14, B7).
     */
    public static boolean isLocal(String typed) {
        if (typed == null) return false;
        String t = typed.trim().toLowerCase(java.util.Locale.ROOT);
        if (t.isEmpty() || t.contains("://") || t.contains(" ")) return false;
        int cut = t.length();
        for (char c : new char[]{'/', '?', '#', ':'}) {
            int i = t.indexOf(c);
            if (i >= 0 && i < cut) cut = i;
        }
        String host = t.substring(0, cut);
        if (host.equals("localhost") || (host.endsWith(".local") && host.length() > ".local".length())) return true;
        String[] parts = host.split("\\.", -1);
        if (parts.length != 4) return false;
        int[] octets = new int[4];
        for (int p = 0; p < 4; p++) {
            String part = parts[p];
            if (part.isEmpty() || part.length() > 3) return false;
            for (int i = 0; i < part.length(); i++) {
                if (part.charAt(i) < '0' || part.charAt(i) > '9') return false;
            }
            octets[p] = Integer.parseInt(part);
            if (octets[p] > 255) return false;
        }
        // Loopback, private and link-local only: a public IP keeps https.
        return octets[0] == 127 || octets[0] == 10 || (octets[0] == 192 && octets[1] == 168)
            || (octets[0] == 169 && octets[1] == 254) || (octets[0] == 172 && octets[1] >= 16 && octets[1] <= 31);
    }
}
