package org.telegram.relay.bridge;

import org.telegram.relay.RelayConfig;
import org.telegram.relay.account.RelayAccount;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Small hooks called from Telegram's controllers in Relay mode.
 *
 * <p><b>Peer-aware message lookups.</b> Telegram keys private-chat messages by an account-wide id,
 * but Relay allocates message ids per dialog (one {@code MessageIdAllocator} space per chat, DMs
 * included; storage is keyed {@code (mid, uid)} anyway). A few client paths send ids without a peer
 * ({@code messages.getMessages} for reply previews and pinned messages). Those call sites tag the
 * request with its dialog via {@link #tagDialog}; the bridge reads the tag back with
 * {@link #taggedDialog}. Untagged requests get {@code messageEmpty}.
 */
public final class RelayHooks {
    private RelayHooks() {
    }

    private static final Map<TLObject, Long> dialogTags = Collections.synchronizedMap(new WeakHashMap<>());

    /** Remembers which dialog a peer-less request ({@code messages.getMessages}) is about. Returns the request. */
    public static <T extends TLObject> T tagDialog(T request, long dialogId) {
        if (RelayConfig.ENABLED && request != null && dialogId != 0) {
            dialogTags.put(request, dialogId);
        }
        return request;
    }

    private static final Map<TLObject, Integer> sendDates = Collections.synchronizedMap(new WeakHashMap<>());

    /**
     * Thread follow: {@code SendMessagesHelper.performSendMessageRequest} tags a send with its local message's date (when
     * the person tapped Send). A send queued offline or resent after a relaunch carries an old date and never opens the
     * bot's thread ({@code RelayWrite.agentSent}).
     */
    public static void tagSendDate(TLObject request, org.telegram.messenger.MessageObject message) {
        if (RelayConfig.ENABLED && request != null && message != null && message.messageOwner != null && message.messageOwner.date != 0) {
            sendDates.put(request, message.messageOwner.date);
        }
    }

    /** The local message's date of a send (seconds, {@code ConnectionsManager} time), or 0 when untagged. */
    static int taggedSendDate(TLObject request) {
        Integer date = sendDates.get(request);
        return date != null ? date : 0;
    }

    static long taggedDialog(TLObject request) {
        Long dialogId = dialogTags.get(request);
        return dialogId != null ? dialogId : 0;
    }

    /**
     * Private-chat deletes: Telegram's {@code updateDeleteMessages} carries bare ids (one account-wide id
     * space), Relay's ids are per dialog. The bridge notes the dialog of every DM delete it hands out by
     * its (unique) common pts; {@code MessagesController.processUpdateArray} reads it back so storage and
     * the open chat delete in that dialog only.
     */
    private static final Map<Long, Long> dmDeletes = Collections.synchronizedMap(new java.util.LinkedHashMap<Long, Long>(64, 0.75f, false) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Long> eldest) {
            return size() > 4096;
        }
    });

    static void noteDmDelete(int account, int pts, long dialogId) {
        dmDeletes.put(((long) account << 32) | (pts & 0xffffffffL), dialogId);
    }

    /** The private chat of a bridge {@code updateDeleteMessages} (by its pts), or 0 (Telegram's peer-less behaviour). */
    public static long dmDeleteDialog(int account, int pts) {
        if (!RelayConfig.ENABLED) {
            return 0;
        }
        Long dialogId = dmDeletes.get(((long) account << 32) | (pts & 0xffffffffL));
        return dialogId != null ? dialogId : 0;
    }
    /**
     * Polish 1: an own message the server answered. Telegram keeps the text it parsed locally ({@code _italic_}
     * literal) and only copies the server's entities; {@code SendMessagesHelper} now copies the server's text too
     * (Mattermost markdown rendered by {@code MarkdownToEntities}), and the open chat rebuilds the bubble from it
     * here ({@code ChatActivity} messageReceivedByServer). True when the cell must be laid out again.
     */
    public static boolean reapplySentText(org.telegram.messenger.MessageObject obj) {
        if (!RelayConfig.ENABLED || obj == null || obj.messageOwner == null || android.text.TextUtils.isEmpty(obj.messageOwner.message)) {
            return false;
        }
        if (obj.type == org.telegram.messenger.MessageObject.TYPE_TEXT && obj.messageOwner.media == null
                || obj.messageOwner.media instanceof org.telegram.tgnet.TLRPC.TL_messageMediaEmpty
                || obj.messageOwner.media instanceof org.telegram.tgnet.TLRPC.TL_messageMediaWebPage) {
            obj.applyNewText();
            return true;
        }
        if (obj.caption != null) {
            obj.caption = null;
            obj.generateCaption();
            return true;
        }
        return false;
    }

    /**
     * Polish 1: messages the bridge re-inserted after an id renumber ({@link RelayRenumber}) are old posts at new
     * ids; they must not notify. Keyed {@code account:dialog:id}, bounded.
     */
    private static final Map<String, Boolean> renumbered = Collections.synchronizedMap(new java.util.LinkedHashMap<String, Boolean>(64, 0.75f, false) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > 4096;
        }
    });

    static void noteRenumbered(int account, long dialogId, int id) {
        renumbered.put(account + ":" + dialogId + ":" + id, Boolean.TRUE);
    }

    /** True for a message the bridge re-inserted after a renumber (no notification). */
    public static boolean isRenumbered(int account, long dialogId, int id) {
        return RelayConfig.ENABLED && renumbered.containsKey(account + ":" + dialogId + ":" + id);
    }

    /** The newest mapped message id of a dialog in the bridge's id map, or 0 (polish 1, CRT read marks). */
    public static int newestMessageId(int account, long dialogId) {
        RelayAccount relayAccount = RelayAccount.get(account);
        if (!RelayConfig.ENABLED || relayAccount == null) {
            return 0;
        }
        try {
            String channelId = RelayReadPath.of(relayAccount).directory.channelIdOf(dialogId);
            if (channelId == null) {
                return 0;
            }
            for (org.telegram.relay.mattermost.ids.MessageIdEntry entry : relayAccount.messageIdStore().entriesFromLocalId(channelId, Integer.MAX_VALUE, false, 64)) {
                if (!entry.isDeleted) {
                    return entry.localId;
                }
            }
        } catch (Exception e) {
            RelayConfig.logError(RelayConfig.TAG_BRIDGE, "newest message of " + dialogId, e);
        }
        return 0;
    }

    /** Debug dump of the bridge's id map for one dialog (see {@code RelayDebugHooks}). */
    public static String dumpDialog(int account, long dialogId) {
        RelayAccount relayAccount = RelayAccount.get(account);
        if (relayAccount == null) {
            return "no session";
        }
        try {
            return RelayReadPath.of(relayAccount).dumpDialog(dialogId);
        } catch (Exception e) {
            return "dump failed: " + e;
        }
    }

    /** Debug: drops the account's WebSocket, resumed or not (a non-resumed reconnect forces a catch-up). */
    public static void debugReconnect(int account, boolean resume) {
        RelayLive live = RelayBridge.get(account).live();
        if (live != null) {
            live.debugReconnect(resume);
        }
    }

    /** Debug (polish 1): forces an id renumber in a chat and migrates it ({@link RelayRenumber#debugForce}); result on the callback. */
    public static void debugRenumber(int account, String channelId, org.telegram.messenger.Utilities.Callback<String> done) {
        RelayBridge bridge = RelayBridge.get(account);
        RelayLive live = bridge.live();
        if (live == null) {
            done.run("no live path");
            return;
        }
        bridge.post(() -> {
            String result;
            try {
                result = RelayRenumber.debugForce(live, channelId);
            } catch (Throwable t) {
                result = "failed: " + t;
            }
            done.run(result);
        });
    }

    /** Debug: the live path's state in one line. */
    public static String debugLiveState(int account) {
        RelayAccount relayAccount = RelayAccount.get(account);
        RelayLive live = RelayBridge.get(account).live();
        if (relayAccount == null || live == null) {
            return "live=none";
        }
        return "online=" + live.isOnline() + " network=" + live.networkAvailable + " catchUpNeeded=" + live.catchUpNeeded
                + " pts=" + relayAccount.db().pts(org.telegram.relay.account.RelayDatabase.BOX_COMMON)
                + " sync_at=" + relayAccount.db().kv(RelayLive.KV_SYNC_AT) + " presenceCorrections=" + live.presenceCorrections();
    }

    /** The bridge's dialog id for a Mattermost channel id (debug), or 0. */
    public static long dialogIdOfChannel(int account, String channelId) {
        RelayAccount relayAccount = RelayAccount.get(account);
        if (relayAccount == null) {
            return 0;
        }
        try {
            RelayReadPath path = RelayReadPath.of(relayAccount);
            return path.directory.dialogId(path.directory.channel(channelId));
        } catch (Exception e) {
            return 0;
        }
    }

    /** The Mattermost channel of a dialog (debug), or null. */
    public static String channelIdOfDialog(int account, long dialogId) {
        RelayAccount relayAccount = RelayAccount.get(account);
        if (relayAccount == null) {
            return null;
        }
        try {
            return RelayReadPath.of(relayAccount).directory.channelIdOf(dialogId);
        } catch (Exception e) {
            return null;
        }
    }

    // MARK: - A8 calls (org.telegram.relay.calls)

    /**
     * Delivers pts-less updates (phone calls, group calls) as one {@code TL_updates} with the users and chats they
     * reference, on the account's bridge executor. Any thread.
     */
    public static void deliverUpdates(int account, java.util.List<TLRPC.Update> updates, java.util.Collection<String> mmUserIds, java.util.Collection<TLRPC.Chat> chats) {
        RelayAccount relayAccount = RelayAccount.get(account);
        if (relayAccount == null || updates.isEmpty()) {
            return;
        }
        RelayBridge bridge = RelayBridge.get(account);
        java.util.List<TLRPC.Update> copy = new java.util.ArrayList<>(updates);
        bridge.post(() -> {
            RelayLive live = RelayLive.of(bridge, relayAccount);
            RelayUpdates.Refs refs = new RelayUpdates.Refs();
            if (mmUserIds != null) {
                refs.users(mmUserIds);
            }
            if (chats != null) {
                for (TLRPC.Chat chat : chats) {
                    refs.chat(chat);
                }
            }
            live.updates.deliver(copy, refs);
        });
    }

    /** The TL users of Mattermost user ids (fetched when unknown). Bridge or I/O thread. */
    public static java.util.List<TLRPC.User> tlUsers(int account, java.util.Collection<String> mmUserIds) {
        RelayAccount relayAccount = RelayAccount.get(account);
        if (relayAccount == null) {
            return new java.util.ArrayList<>();
        }
        try {
            return RelayReadPath.of(relayAccount).users(mmUserIds);
        } catch (Exception e) {
            RelayConfig.logError(RelayConfig.TAG_BRIDGE, "calls: users " + mmUserIds, e);
            return new java.util.ArrayList<>();
        }
    }

    /** The megagroup of a GM/channel (null for DMs or unknown channels). Bridge or I/O thread. */
    public static TLRPC.TL_channel tlChannel(int account, String channelId) {
        RelayAccount relayAccount = RelayAccount.get(account);
        if (relayAccount == null) {
            return null;
        }
        try {
            RelayReadPath path = RelayReadPath.of(relayAccount);
            org.telegram.relay.mattermost.model.Channel channel = path.directory.channel(channelId);
            return channel == null || channel.isDirect() ? null : path.directory.tlChannel(channel);
        } catch (Exception e) {
            return null;
        }
    }

    // MARK: - Agent control (docs/relay-agent-control.md)

    /**
     * The account's chats as agent control names them (a channel's display name and {@code ~name}, a DM partner's name
     * and {@code @username}, the bot when the partner is one). Blocks on the directory: never on the main thread.
     */
    public static java.util.List<org.relaychat.agent.control.AgentChats.Chat> agentChats(int account) {
        java.util.List<org.relaychat.agent.control.AgentChats.Chat> out = new java.util.ArrayList<>();
        RelayAccount relayAccount = RelayAccount.get(account);
        if (relayAccount == null) {
            return out;
        }
        try {
            RelayReadPath path = RelayReadPath.of(relayAccount);
            RelayDirectory.Snapshot snapshot = path.directory.get(60_000);
            java.util.List<String> missing = new java.util.ArrayList<>();
            for (org.telegram.relay.mattermost.model.Channel c : snapshot.channels.values()) {
                String partner = path.directory.dmUser(c);
                if (partner != null && relayAccount.cachedUser(partner) == null) missing.add(partner);
            }
            if (!missing.isEmpty()) {
                try {
                    relayAccount.ensureUsers(missing);
                } catch (Throwable ignore) {
                }
            }
            for (org.telegram.relay.mattermost.model.Channel c : snapshot.channels.values()) {
                if (c.deleteAt != 0) continue;
                String title = c.displayName != null ? c.displayName : c.name;
                String handle = "~" + c.name;
                String bot = null;
                String partner = path.directory.dmUser(c);
                if (partner != null) {
                    org.telegram.relay.mattermost.model.User user = relayAccount.cachedUser(partner);
                    if (user != null) {
                        String full = ((user.firstName != null ? user.firstName : "") + " " + (user.lastName != null ? user.lastName : "")).trim();
                        title = user.nickname != null && !user.nickname.isEmpty() ? user.nickname : !full.isEmpty() ? full : user.username;
                        handle = "@" + user.username;
                        if (user.isBot && user.deleteAt == 0 && !partner.equals(relayAccount.session.userId)) bot = user.id;
                    }
                }
                out.add(new org.relaychat.agent.control.AgentChats.Chat(c.id, path.directory.dialogId(c), title, handle, bot, c.lastPostAt));
            }
        } catch (Throwable t) {
            RelayConfig.logError(RelayConfig.TAG_BRIDGE, "agent chats", t);
        }
        return out;
    }

    /** A post the server's search found: its id, text, channel and that channel's title. */
    public static final class FoundPost {
        public String postId;
        public String text;
        public String channelId;
    }

    /** The server's post search (as chat search runs it), newest first, at most {@code limit}. Never on the main thread. */
    public static java.util.List<FoundPost> agentSearchPosts(int account, String query, int limit) {
        java.util.List<FoundPost> out = new java.util.ArrayList<>();
        RelayAccount relayAccount = RelayAccount.get(account);
        if (relayAccount == null || query == null || query.trim().isEmpty()) {
            return out;
        }
        try {
            RelayDirectory.Snapshot snapshot = RelayReadPath.of(relayAccount).directory.get(60_000);
            java.util.List<String> teams = new java.util.ArrayList<>();
            for (org.telegram.relay.mattermost.model.Team t : snapshot.teams) teams.add(t.id);
            java.util.List<org.telegram.relay.mattermost.model.Post> posts = RelaySearch.of(relayAccount).searchPosts(teams, query.trim(), false, null);
            for (org.telegram.relay.mattermost.model.Post p : posts) {
                if (out.size() >= limit) break;
                FoundPost f = new FoundPost();
                f.postId = p.id;
                f.text = p.message != null ? p.message : "";
                f.channelId = p.channelId;
                out.add(f);
            }
        } catch (Throwable t) {
            RelayConfig.logError(RelayConfig.TAG_BRIDGE, "agent search", t);
        }
        return out;
    }

    /** The Mattermost post of a message (a thread's root, a quoted message), or null. Never on the main thread. */
    public static String postIdOfMessage(int account, long dialogId, int messageId) {
        RelayAccount relayAccount = RelayAccount.get(account);
        if (relayAccount == null || messageId <= 0) {
            return null;
        }
        try {
            RelayReadPath path = RelayReadPath.of(relayAccount);
            String channelId = path.directory.channelIdOf(dialogId);
            RelayHistory.Unit unit = channelId != null ? path.history.unitAt(channelId, messageId) : null;
            return unit != null ? unit.layout.post.id : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** A user's Telegram id for a Mattermost user id or {@code @username} (fetched when unknown), or 0. Never on the main thread. */
    public static long agentUserDialogId(int account, String user) {
        RelayAccount relayAccount = RelayAccount.get(account);
        if (relayAccount == null || user == null || user.isEmpty()) {
            return 0;
        }
        try {
            org.telegram.relay.mattermost.model.User found;
            if (user.startsWith("@")) {
                found = relayAccount.client.userByUsername(user.substring(1));
            } else {
                found = relayAccount.cachedUser(user);
                if (found == null) {
                    relayAccount.ensureUsers(Collections.singletonList(user));
                    found = relayAccount.cachedUser(user);
                }
            }
            if (found == null) {
                return 0;
            }
            relayAccount.rememberUser(found);
            return relayAccount.userTlId(found.id);
        } catch (Throwable t) {
            return 0;
        }
    }
}
