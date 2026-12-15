package org.telegram.relay.agent;

import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.relay.mattermost.agents.AgentProgressBlock;

/**
 * Settings › Agent progress (experimental; docs/relay-agent-progress.md §5 and "0.25.4"). What the renderer reads (the
 * reasoning, technical details, the steps after the answer, the live summaries) and what the Hermes plugin reads from
 * the person's posts to a bot ({@code props.relay_progress_prefs}: the live summary, its cadence, the reasoning).
 * Device-wide, as {@link RelayBotBanners}.
 */
public final class RelayAgentProgressPrefs {
    private static final String PREFS = "relay_global";
    private static final String KEY_REASONING = "relay_progress_show_reasoning";
    private static final String KEY_KEEP = "relay_progress_keep_after_answer";
    private static final String KEY_REASONING_MODE = "relay_progress_reasoning_mode";
    private static final String KEY_SUMMARY = "relay_progress_live_summary";
    private static final String KEY_CADENCE = "relay_progress_summary_cadence";
    private static final String KEY_DETAILS = "relay_progress_show_details";
    private static final String KEY_CHANGED_AT = "relay_progress_changed_at";
    /** The post props key the plugin reads. */
    public static final String PROPS_KEY = "relay_progress_prefs";

    private RelayAgentProgressPrefs() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** hidden (default), short or full. */
    public static String reasoningMode() {
        SharedPreferences prefs = prefs();
        String mode = prefs.getString(KEY_REASONING_MODE, null);
        if ("hidden".equals(mode) || "short".equals(mode) || "full".equals(mode)) {
            return mode;
        }
        return prefs.getBoolean(KEY_REASONING, false) ? "full" : "hidden";
    }

    /** off (default), rules or llm. */
    public static String liveSummary() {
        String value = prefs().getString(KEY_SUMMARY, "off");
        return "rules".equals(value) || "llm".equals(value) ? value : "off";
    }

    /** 5 or 10 (default) seconds. */
    public static int cadence() {
        return prefs().getInt(KEY_CADENCE, 10) == 5 ? 5 : 10;
    }

    public static boolean showReasoning() {
        return !"hidden".equals(reasoningMode());
    }

    public static boolean showDetails() {
        return prefs().getBoolean(KEY_DETAILS, true);
    }

    public static boolean keepAfterAnswer() {
        return prefs().getBoolean(KEY_KEEP, true);
    }

    private static SharedPreferences.Editor edit() {
        // The plugin keeps the newest change per person: another device's older choice never undoes it.
        return prefs().edit().putLong(KEY_CHANGED_AT, System.currentTimeMillis());
    }

    public static void setReasoningMode(String value) {
        edit().putString(KEY_REASONING_MODE, value).putBoolean(KEY_REASONING, !"hidden".equals(value)).apply();
    }

    public static void setLiveSummary(String value) {
        edit().putString(KEY_SUMMARY, value).apply();
    }

    public static void setCadence(int value) {
        edit().putInt(KEY_CADENCE, value == 5 ? 5 : 10).apply();
    }

    public static void setShowDetails(boolean value) {
        edit().putBoolean(KEY_DETAILS, value).apply();
    }

    public static void setKeepAfterAnswer(boolean value) {
        edit().putBoolean(KEY_KEEP, value).apply();
    }

    /** The settings the renderer takes (an unset switch follows the bot's default). */
    public static AgentProgressBlock.Settings settings() {
        SharedPreferences prefs = prefs();
        Boolean keep = prefs.contains(KEY_KEEP) ? prefs.getBoolean(KEY_KEEP, true) : null;
        return new AgentProgressBlock.Settings(showReasoning(), keep, showDetails(), !"off".equals(liveSummary()));
    }

    /** {@code props.relay_progress_prefs} for a post to a bot, or null while the person never changed an option. */
    public static com.google.gson.JsonObject propsValue() {
        long changedAt = prefs().getLong(KEY_CHANGED_AT, 0);
        if (changedAt == 0) {
            return null;
        }
        com.google.gson.JsonObject value = new com.google.gson.JsonObject();
        value.addProperty("v", 1);
        value.addProperty("summary", liveSummary());
        value.addProperty("cadence", cadence());
        value.addProperty("reasoning", reasoningMode());
        value.addProperty("at", changedAt);
        return value;
    }
}
