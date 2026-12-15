package org.relaychat.agent.browserkit;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The language of the agent's chrome (docs/relay-browser-v2.md, D1; iOS {@code RelayBrowserKit.AgentLanguage}): the
 * conversation's, not the system's. Android keeps its English-only app chrome; only the agent's words follow the
 * conversation, from this table, never from Android resources.
 */
public enum AgentLanguage {
    RU("ru"),
    EN("en");

    public final String code;

    AgentLanguage(String code) {
        this.code = code;
    }

    /** "ru" or "en" (any case) → the language; null for anything else. */
    public static AgentLanguage fromCode(String code) {
        if (code == null) return null;
        String c = code.trim().toLowerCase(Locale.ROOT);
        if (c.equals("ru")) return RU;
        if (c.equals("en")) return EN;
        return null;
    }

    private static final Pattern SYNTHETIC = Pattern.compile("^\\s*\\[(relay_browser|relay_widget|relay_task|relay_app|relay_hub|relay_agent)\\]");
    private static final Pattern LINKS_AND_CODE = Pattern.compile("https?://\\S+|`[^`]*`");

    /**
     * "ru" or "en" from the letters of a text, null when it has too few to tell. The Hermes plugin's
     * {@code progress.detect_lang}: brand and site names are Latin in any language, so three Cyrillic letters decide.
     */
    public static AgentLanguage detect(String text) {
        if (text == null || text.isEmpty() || SYNTHETIC.matcher(text).find()) {
            return null;
        }
        String body = LINKS_AND_CODE.matcher(text).replaceAll(" ");
        int cyrillic = 0;
        int latin = 0;
        for (int i = 0; i < body.length(); ) {
            int c = body.codePointAt(i);
            i += Character.charCount(c);
            if ((c >= 0x0410 && c <= 0x044F) || c == 0x0401 || c == 0x0451 || c == 0x0406 || c == 0x0456 || c == 0x0407 || c == 0x0457
                    || c == 0x0404 || c == 0x0454 || c == 0x0490 || c == 0x0491) {
                cyrillic++;
            } else if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')) {
                latin++;
            }
        }
        if (cyrillic >= 3) return RU;
        return latin >= 3 ? EN : null;
    }

    /**
     * A name (a task's title: "RTX 5070", "DNS · корзина") tells Russian by its Cyrillic letters, never English: brands
     * and sites are Latin in any language (iOS's real-model run latched English from "RTX 5070").
     */
    public static AgentLanguage detectName(String text) {
        return detect(text) == RU ? RU : null;
    }

    /**
     * The first that answers: the bot's own {@code relay_progress.lang}, the letters of the task's texts (the hand-over
     * message first), the person's last conversation language, the device's first preferred language.
     */
    public static AgentLanguage resolve(String progressLang, List<String> texts, AgentLanguage remembered, List<String> preferredLanguages) {
        AgentLanguage said = fromCode(progressLang);
        if (said != null) return said;
        if (texts != null) {
            for (String text : texts) {
                AgentLanguage l = detect(text);
                if (l != null) return l;
            }
        }
        if (remembered != null) return remembered;
        return device(preferredLanguages);
    }

    /** RU when the device's first preferred language is Russian ("ru", "ru-RU", "ru_BY"), else EN. */
    public static AgentLanguage device(List<String> preferredLanguages) {
        if (preferredLanguages == null || preferredLanguages.isEmpty() || preferredLanguages.get(0) == null) {
            return EN;
        }
        String first = preferredLanguages.get(0).toLowerCase(Locale.ROOT);
        return first.equals("ru") || first.startsWith("ru-") || first.startsWith("ru_") ? RU : EN;
    }
}
