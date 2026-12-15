package org.relaychat.agent.browserkit;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * A copy of the Hermes plugin's browser wording ({@code tools/hermes-relay-browser/relay_browser/progress.py}: {@code _W},
 * {@code _ICONS}, {@code _QUIET}, {@code phrase()} for {@code client_browser_*}; iOS {@code AgentStepPhrase}), so the dock,
 * the label beside the ring and the chip say exactly what the chat's progress line says (docs/relay-browser-v2.md, D2).
 * {@code src/test/resources/browserkit/phrase_vectors.json} is generated from the Python and checked by the Python,
 * Swift and Java suites.
 */
public final class AgentStepPhrase {
    private AgentStepPhrase() {
    }

    public static final int TEXT_CHARS = 90;

    /** One step in plain words: an icon, the text, and whether it is housekeeping (never the headline while a better step exists). */
    public static final class Step {
        public final String icon;
        public final String text;
        public final boolean quiet;

        public Step(String icon, String text, boolean quiet) {
            this.icon = icon != null ? icon : "";
            this.text = text != null ? text : "";
            this.quiet = quiet;
        }

        /** «👆 Нажимаю «В корзину»». */
        public String line() {
            return icon.isEmpty() ? text : icon + " " + text;
        }

        @Override
        public String toString() {
            return line();
        }
    }

    /**
     * What a browser command does, in the fields the wording needs. The executor fills it; the session renders it in
     * the task's language.
     */
    public static final class Activity {
        /** The wire action: open, navigate, snapshot, click, tap_at, hover, type, select, set_checked, scroll, … */
        public final String action;
        /** The element's own text (its text, else placeholder, else hint), as the agent's observation shows it. */
        public final String label;
        /** What is typed (type), chosen (select), the key (press), the address (open), the hand-over message, the eval's purpose. */
        public final String value;
        /** The page's title (snapshot, extract). */
        public final String title;

        public Activity(String action, String label, String value, String title) {
            this.action = action != null ? action : "";
            this.label = label != null ? label : "";
            this.value = value != null ? value : "";
            this.title = title != null ? title : "";
        }
    }

    private static final Map<String, String[]> WORDS = new HashMap<String, String[]>();
    private static final Map<String, String> ICONS = new HashMap<String, String>();
    private static final Set<String> QUIET = new HashSet<String>();

    static {
        w("open", "Открываю {site}", "Opening {site}");
        w("open_", "Открываю страницу", "Opening a page");
        w("look", "Смотрю на страницу", "Looking at the page");
        w("look_title", "Смотрю страницу «{title}»", "Looking at “{title}”");
        w("tap", "Нажимаю «{label}»", "Tapping “{label}”");
        w("tap_", "Нажимаю на странице", "Tapping on the page");
        w("hover", "Навожу на «{label}»", "Hovering over “{label}”");
        w("hover_", "Навожу курсор на элемент", "Hovering over an element");
        w("type", "Ввожу «{text}»", "Typing “{text}”");
        w("type_in", "Заполняю «{label}»", "Filling in “{label}”");
        w("type_", "Ввожу текст", "Typing");
        w("select", "Выбираю «{value}»", "Choosing “{value}”");
        w("select_", "Выбираю вариант", "Choosing an option");
        w("scroll", "Листаю страницу", "Scrolling the page");
        w("press", "Нажимаю {key}", "Pressing {key}");
        w("back", "Возвращаюсь назад", "Going back");
        w("read", "Читаю страницу", "Reading the page");
        w("read_title", "Читаю «{title}»", "Reading “{title}”");
        w("shot", "Смотрю на экран", "Looking at the screen");
        w("hand_over", "Передаю страницу вам: {reason}", "Handing the page to you: {reason}");
        w("hand_over_", "Передаю страницу вам", "Handing the page to you");
        w("close", "Закрываю страницу", "Closing the page");
        w("eval", "Проверяю: {purpose}", "Checking: {purpose}");
        w("eval_", "Проверяю данные страницы", "Checking the page's data");
        w("console", "Смотрю журнал приложения", "Reading the app's log");
        w("generic", "Выполняю шаг", "Working on a step");

        String[][] icons = {
                {"open", "🌐"}, {"look", "👀"}, {"tap", "👆"}, {"hover", "👆"}, {"type", "⌨️"}, {"select", "☑️"}, {"scroll", "📜"},
                {"press", "⌨️"}, {"back", "↩️"}, {"read", "📖"}, {"shot", "📸"}, {"hand_over", "🤝"}, {"close", "✖️"}, {"eval", "🧪"},
                {"console", "🧾"}, {"generic", "⚙️"},
        };
        for (String[] i : icons) ICONS.put(i[0], i[1]);
        for (String q : new String[]{"look", "look_title", "scroll", "shot", "console"}) QUIET.add(q);
    }

    private static void w(String key, String ru, String en) {
        WORDS.put(key, new String[]{ru, en});
    }

    private static final Pattern QUOTES = Pattern.compile("[«»“”„\"]");
    /** Python's str whitespace (no UNICODE_CHARACTER_CLASS: Android's regex does not take it). */
    private static final String WS = "[\\s\\p{Z}\\u001c-\\u001f\\u0085]";
    private static final Pattern SPACES = Pattern.compile(WS + "+");
    private static final Pattern EDGES = Pattern.compile("^" + WS + "+|" + WS + "+$");
    private static final Pattern SECRET = Pattern.compile("парол|password|passcode|pin\\b|код|code|cvv|cvc|card number|номер карты|otp|token|secret",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    /** The step for a browser command, in {@code language}. Mirrors {@code progress.phrase("client_browser_<action>", …)}. */
    public static Step step(Activity activity, AgentLanguage language) {
        String label = clip(QUOTES.matcher(activity.label).replaceAll(""), 48);
        switch (activity.action) {
            case "open":
            case "navigate": {
                String site = siteOf(activity.value);
                return out(site.isEmpty() ? "open_" : "open", "open", language, "site", site);
            }
            case "snapshot":
            case "status": {
                String title = clip(activity.title, 40);
                return out(title.isEmpty() ? "look" : "look_title", "look", language, "title", title);
            }
            case "click":
            case "tap_at":
            case "set_checked":
            case "scroll_to":
                // tap_at has no index (its label stays empty); set_checked reads as a tap on the element, as the plugin
                // has no words of its own for it; scroll_to is a scroll.
                if (activity.action.equals("scroll_to")) return out("scroll", "scroll", language);
                return out(label.isEmpty() ? "tap_" : "tap", "tap", language, "label", label);
            case "hover":
                return out(label.isEmpty() ? "hover_" : "hover", "hover", language, "label", label);
            case "type": {
                String text = activity.value;
                // The typed text only into a field known by its label that is no secret (an unlabelled field may be one).
                if (!text.isEmpty() && !label.isEmpty() && !isSecret(label) && codePoints(text) <= 60) {
                    return out("type", "type", language, "text", clip(QUOTES.matcher(text).replaceAll(""), 40));
                }
                return out(label.isEmpty() ? "type_" : "type_in", "type", language, "label", label);
            }
            case "select": {
                String value = clip(activity.value, 40);
                return out(value.isEmpty() ? "select_" : "select", "select", language, "value", value);
            }
            case "scroll":
                return out("scroll", "scroll", language);
            case "press":
                return out("press", "press", language, "key", clip(activity.value.isEmpty() ? "Enter" : activity.value, 20));
            case "back":
            case "forward":
            case "reload":
                return out("back", "back", language);
            case "extract":
            case "page_text": {
                String title = clip(activity.title, 40);
                return out(title.isEmpty() ? "read" : "read_title", "read", language, "title", title);
            }
            case "screenshot":
                return out("shot", "shot", language);
            case "hand_over": {
                String reason = clip(activity.value, 70);
                return out(reason.isEmpty() ? "hand_over_" : "hand_over", "hand_over", language, "reason", reason);
            }
            case "close":
                return out("close", "close", language);
            case "eval": {
                String purpose = clip(activity.value, 70);
                return out(purpose.isEmpty() ? "eval_" : "eval", "eval", language, "purpose", purpose);
            }
            case "console":
                return out("console", "console", language);
            default:
                return out("generic", "generic", language);
        }
    }

    public static Step step(String action, String label, String value, String title, AgentLanguage language) {
        return step(new Activity(action, label, value, title), language);
    }

    private static Step out(String template, String icon, AgentLanguage language, String... fields) {
        String[] pair = WORDS.containsKey(template) ? WORDS.get(template) : WORDS.get("generic");
        String text = language == AgentLanguage.RU ? pair[0] : pair[1];
        for (int i = 0; i + 1 < fields.length; i += 2) {
            text = text.replace("{" + fields[i] + "}", fields[i + 1]);
        }
        String glyph = ICONS.get(icon);
        return new Step(glyph != null ? glyph : "⚙️", clip(text, TEXT_CHARS), QUIET.contains(template));
    }

    /** Whether a field's label names a secret (no typed text is ever shown for it). */
    public static boolean isSecret(String label) {
        return label != null && SECRET.matcher(label).find();
    }

    /** Whitespace collapsed, trimmed, capped with "…" ({@code progress._clip}; lengths in code points, as Python counts). */
    public static String clip(String text, int limit) {
        String collapsed = EDGES.matcher(SPACES.matcher(text != null ? text : "").replaceAll(" ")).replaceAll("");
        if (codePoints(collapsed) <= limit) {
            return collapsed;
        }
        String head = collapsed.substring(0, collapsed.offsetByCodePoints(0, Math.max(1, limit - 1)));
        head = EDGES.matcher(head).replaceAll("");
        return head + "…";
    }

    private static int codePoints(String s) {
        return s.codePointCount(0, s.length());
    }

    /** "dns-shop.ru" from "https://www.dns-shop.ru/catalog/…"; "" when there is no host ({@code progress.site_of}). */
    public static String siteOf(String url) {
        String raw = url != null ? url.trim() : "";
        if (raw.isEmpty()) return "";
        if (!raw.contains("://")) raw = "https://" + raw;
        // urlparse's netloc: after "//" up to the path, query or fragment; its hostname drops the user and the port.
        int start = raw.indexOf("://") + 3;
        int end = raw.length();
        for (char c : new char[]{'/', '?', '#'}) {
            int i = raw.indexOf(c, start);
            if (i >= 0 && i < end) end = i;
        }
        String netloc = raw.substring(start, end);
        int at = netloc.lastIndexOf('@');
        if (at >= 0) netloc = netloc.substring(at + 1);
        String host;
        if (netloc.startsWith("[")) {
            int close = netloc.indexOf(']');
            host = close > 0 ? netloc.substring(1, close) : "";
        } else {
            int colon = netloc.indexOf(':');
            host = colon >= 0 ? netloc.substring(0, colon) : netloc;
        }
        host = host.toLowerCase(Locale.ROOT);
        // In order, without stopping, as the Python does ("www.m.example.com" loses both).
        for (String prefix : new String[]{"www.", "m.", "mobile."}) {
            if (host.startsWith(prefix) && dots(host) > 1) host = host.substring(prefix.length());
        }
        return host;
    }

    private static int dots(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) == '.') n++;
        return n;
    }
}
