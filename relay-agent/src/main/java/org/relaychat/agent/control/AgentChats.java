package org.relaychat.agent.control;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * The chats agent control names (docs/relay-agent-control.md, "(a)": a per-chat setting's {@code chat}, a route's
 * {@code channel}; iOS {@code MattermostSync.agentChats}): a channel id, {@code ~name} (any team), {@code @username}
 * (the DM), or words of a title (every chat whose title holds all of them, case- and ё-insensitive; an exact title
 * wins). Pure: the app lists its chats ({@code RelayHooks.agentChats}).
 */
public final class AgentChats {
    private AgentChats() {
    }

    /** A chat as the app knows it. */
    public static final class Chat {
        public final String channelId;
        /** Telegram's dialog id of the chat. */
        public final long dialogId;
        /** What the chat list shows: the channel's display name, the DM partner's name. */
        public final String title;
        /** {@code ~name} for channels, {@code @username} for DMs. */
        public final String handle;
        /** The DM partner when it is a bot, else null. */
        public final String botUserId;
        /** The channel's last post (ms), for "the newest bot DM". */
        public final long lastPostAt;

        public Chat(String channelId, long dialogId, String title, String handle, String botUserId, long lastPostAt) {
            this.channelId = channelId;
            this.dialogId = dialogId;
            this.title = title != null ? title : "";
            this.handle = handle != null ? handle : "";
            this.botUserId = botUserId;
            this.lastPostAt = lastPostAt;
        }

        @Override
        public String toString() {
            return title + " (" + handle + ", " + channelId + ")";
        }
    }

    /** The chats {@code reference} names; empty when none. */
    public static List<Chat> match(List<Chat> all, String reference) {
        List<Chat> out = new ArrayList<Chat>();
        String ref = reference == null ? "" : reference.trim();
        if (ref.isEmpty() || all == null) return out;
        for (Chat c : all) {
            if (c.channelId.equals(ref)) {
                out.add(c);
                return out;
            }
        }
        if (ref.startsWith("~") || ref.startsWith("@")) {
            String lower = ref.toLowerCase(Locale.ROOT);
            for (Chat c : all) if (c.handle.toLowerCase(Locale.ROOT).equals(lower)) out.add(c);
            return out;
        }
        String folded = SettingsCatalog.fold(ref);
        for (Chat c : all) if (SettingsCatalog.fold(c.title).equals(folded)) out.add(c);
        if (!out.isEmpty()) return out;
        List<String> words = new ArrayList<String>();
        for (String w : folded.split("[^\\p{L}\\p{N}]+")) if (!w.isEmpty()) words.add(w);
        if (words.isEmpty()) return out;
        for (Chat c : all) {
            String title = SettingsCatalog.fold(c.title);
            boolean every = true;
            for (String w : words) every &= title.contains(w);
            if (every) out.add(c);
        }
        return out;
    }

    /** The person's DMs with bots, the newest conversation first. */
    public static List<Chat> bots(List<Chat> all) {
        List<Chat> out = new ArrayList<Chat>();
        if (all == null) return out;
        for (Chat c : all) if (c.botUserId != null && !c.botUserId.isEmpty()) out.add(c);
        Collections.sort(out, new Comparator<Chat>() {
            @Override
            public int compare(Chat a, Chat b) {
                return Long.compare(b.lastPostAt, a.lastPostAt);
            }
        });
        return out;
    }

    /**
     * Which agent the sheet opens (setting {@code relay.agent.bot}): the chosen bot while the person still has its DM,
     * else the bot of the latest agent work, else the newest bot DM; null without any bot DM.
     */
    public static Chat agentBot(List<Chat> all, String chosenBotUserId, String latestWorkBotUserId) {
        List<Chat> bots = bots(all);
        for (String want : new String[]{chosenBotUserId, latestWorkBotUserId}) {
            if (want == null || want.isEmpty()) continue;
            for (Chat c : bots) if (want.equals(c.botUserId)) return c;
        }
        return bots.isEmpty() ? null : bots.get(0);
    }
}
