package org.relaychat.agent.control;

/**
 * «Never yank» (docs/relay-agent-control.md, decision 8 and "(b) When it jumps, and when it asks"; iOS
 * {@code RelayInterruption}): whether the agent's navigation may move the person now, or must show the banner instead.
 * Pure: the app samples the composer once a second ({@link #sample}) and reports what is in front ({@link State}).
 */
public final class Interruption {
    /** Typing is a text change within this long; an old draft alone is not typing. */
    public static final long TYPING_WINDOW_MS = 8_000;

    private Object lastPeer;
    private String lastText = "";
    private long lastChangeMs = Long.MIN_VALUE / 2;
    private Object lastChangePeer;

    /** One sample of the composer on top ({@code peer}: its chat, null when no composer is on top). */
    public synchronized void sample(Object peer, String text, long nowMs) {
        String t = text != null ? text : "";
        if (peer != null && peer.equals(lastPeer) && !t.equals(lastText)) {
            lastChangeMs = nowMs;
            lastChangePeer = peer;
        }
        lastPeer = peer;
        lastText = t;
    }

    /** The text of a composer other than {@code excluding}'s changed within {@link #TYPING_WINDOW_MS}. */
    public synchronized boolean typingRecently(Object excluding, long nowMs) {
        if (nowMs - lastChangeMs >= TYPING_WINDOW_MS) return false;
        return excluding == null || !excluding.equals(lastChangePeer);
    }

    /** What is in front when a navigation arrives. */
    public static final class State {
        /** A call (or the debug fake call) is on. */
        public boolean inCall;
        /** A voice or video message is being recorded. */
        public boolean recording;
        /** The media viewer is in front. */
        public boolean media;
        /** An alert, a context menu, a sheet other than the agent's, the Apps drawer or the Hub panel is in front. */
        public boolean modal;
        /** The chat on top (Telegram's dialog id), or null when no chat is on top. */
        public Long topChat;
        /** The agent's sheet is in front (its conversation is the one asked from). */
        public boolean agentSheetInFront;
    }

    /**
     * Why the person must not be moved now ({@code typing}, {@code recording}, {@code call}, {@code media},
     * {@code modal}, {@code left}), or null. {@code origin}: the chat the request came from (the bot DM), never busy.
     */
    public String busy(State s, Long origin, long nowMs) {
        if (s.inCall) return "call";
        if (s.recording) return "recording";
        if (typingRecently(origin, nowMs)) return "typing";
        if (s.media) return "media";
        if (s.modal) return "modal";
        if (origin != null) {
            // The person left the conversation they asked from (another chat, tab or page on top).
            if (s.agentSheetInFront) return null;
            if (s.topChat != null && s.topChat.longValue() == origin.longValue()) return null;
            return "left";
        }
        return null;
    }
}
