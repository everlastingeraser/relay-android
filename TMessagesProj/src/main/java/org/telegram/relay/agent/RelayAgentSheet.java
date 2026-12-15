package org.telegram.relay.agent;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import com.google.gson.JsonObject;

import org.relaychat.agent.control.AgentChats;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.relay.RelayConfig;
import org.telegram.relay.bridge.RelayHooks;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.INavigationLayout;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.LaunchActivity;

import java.util.List;

/**
 * The agent from any screen, option A on Android (docs/relay-agent-control.md, "(c)", "(e)"): the person's agent
 * conversation (its last topic: {@code ChatActivity}'s plain open reopens it, RelayBotTopics) as a sheet over the current
 * screen ({@link BaseFragment#showAsSheet}), with the real composer and voice. What the person writes there carries the
 * screen under the sheet ({@code props.relay_screen}, {@link #screenProps}); the context shows at open as a toast
 * «Контекст: Настройки › Уведомления · Убрать», whose action drops it (as iOS v1).
 *
 * <p>Entries: the round agent button left of the tab bar ({@code RelayAgentButton}), «Спросить Виталика» in a message's
 * menu (that message becomes the context), {@code relay://go?to=agent} and {@code ui_navigate {to: agent}}.
 *
 * <p>Not done on Android: minimizing into a persistent bar. Telegram-Android's minimized bar ({@code BottomSheetTabs})
 * holds web-app tabs only ({@code WebTabData} restores a {@code BotWebViewAttachedSheet} or an ArticleViewer), so a
 * chat cannot live there without a new tab kind; the sheet closes instead (the button and the menu bring it back on
 * the same topic, the draft kept by the chat's own draft).
 */
public final class RelayAgentSheet {
    private RelayAgentSheet() {
    }

    public static final int OPTION_ASK_AGENT = 0x52a7a10;
    private static final String PREFS = "relay_agent_control";

    /** The sheet's stack while it is up (main thread). */
    private static INavigationLayout sheetLayout;
    private static ChatActivity sheetChat;
    private static int sheetAccount = -1;
    /** The screen under the sheet and the quoted message, for the posts written there (read on the bridge thread). */
    private static volatile String contextChannel;
    private static volatile JsonObject contextScreen;

    // MARK: - Which agent

    static String chosenKey(int account) {
        return "relay.agent.bot." + account;
    }

    static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static void setChosenBot(int account, String botUserId) {
        if (TextUtils.isEmpty(botUserId)) {
            prefs().edit().remove(chosenKey(account)).apply();
        } else {
            prefs().edit().putString(chosenKey(account), botUserId).apply();
        }
        refreshMenuTitle(account);
        RelayMain.post(new Runnable() {
            @Override
            public void run() {
                org.telegram.messenger.NotificationCenter.getGlobalInstance().postNotificationName(org.telegram.messenger.NotificationCenter.relayAgentChanged);
            }
        });
    }

    /** Settings › Agent: the person's choice (null: automatic). */
    public static void choose(int account, String botUserId) {
        setChosenBot(account, botUserId);
    }

    public interface Choice {
        /** Main thread: the bot DMs (newest first), the chosen bot (null: automatic) and the agent now. */
        void loaded(List<AgentChats.Chat> bots, String chosen, String current);
    }

    public static void loadChoice(final int account, final Choice choice) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<AgentChats.Chat> bots = AgentChats.bots(chats(account));
                final String chosen = prefs().getString(chosenKey(account), null);
                AgentChats.Chat now = agentBot(account);
                final String current = now != null ? now.botUserId : null;
                RelayMain.post(new Runnable() {
                    @Override
                    public void run() {
                        choice.loaded(bots, chosen, current);
                    }
                });
            }
        }, "relay-agent-choice").start();
    }

    /** The account's chats (off the main thread). */
    static List<AgentChats.Chat> chats(int account) {
        RelayAgentControlHost host = RelayAgentControlHost.of(account);
        return host != null ? host.chats() : RelayHooks.agentChats(account);
    }

    /** The bot of the latest agent work on this device: the bot whose turn the bridge saw last. */
    static String latestWorkBot(int account) {
        return prefs().getString("relay.agent.latest." + account, null);
    }

    /** RelayAgentTurns: a bot answered the person (its turn started): the default agent follows the latest work. */
    public static void noteAgentWork(int account, String botUserId) {
        if (!TextUtils.isEmpty(botUserId)) prefs().edit().putString("relay.agent.latest." + account, botUserId).apply();
    }

    /**
     * The person's agent ({@code relay.agent.bot}): the chosen bot while its DM is there, else the bot of the latest
     * agent work, else the bot DM with the newest message. Off the main thread.
     */
    public static AgentChats.Chat agentBot(int account) {
        return AgentChats.agentBot(chats(account), prefs().getString(chosenKey(account), null), latestWorkBot(account));
    }

    // MARK: - The sheet

    static boolean isInFront() {
        return sheetLayout != null && LaunchActivity.instance != null && !LaunchActivity.instance.sheetFragmentsStack.isEmpty()
                && LaunchActivity.instance.sheetFragmentsStack.get(LaunchActivity.instance.sheetFragmentsStack.size() - 1) == sheetLayout;
    }

    /** The chat shown in the sheet (its top, a thread opened from it included). */
    static ChatActivity chat() {
        if (sheetLayout != null && sheetLayout.getLastFragment() instanceof ChatActivity) {
            return (ChatActivity) sheetLayout.getLastFragment();
        }
        return sheetChat;
    }

    /** A navigation goes under the sheet: the sheet steps aside first (it closes; v1 has no minimized bar). */
    static void minimizeIfInFront() {
        if (sheetChat != null) {
            try {
                // The sheet's root fragment finishing dismisses the sheet (BaseFragment.finishFragment: its parent dialog).
                sheetChat.finishFragment();
            } catch (Throwable ignore) {
            }
        }
    }

    /**
     * Opens the agent's conversation over the current screen. {@code quoted}: a message the person asks about. Any
     * thread; the lookups run off the main thread.
     */
    public static void open(final int account, final MessageObject quoted) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final AgentChats.Chat bot = agentBot(account);
                if (bot == null) {
                    RelayMain.post(new Runnable() {
                        @Override
                        public void run() {
                            BulletinFactory.global().createSimpleBulletin(R.raw.error, LocaleController.getString(R.string.RelayAgentNoBot)).show();
                        }
                    });
                    return;
                }
                RelayAgentControlHost host = RelayAgentControlHost.of(account);
                JsonObject screen = host != null ? RelayAgentNavigation.screen(account, host.lang(), host.interruption) : new JsonObject();
                final JsonObject under = screen.has("screen") ? screen.getAsJsonObject("screen") : new JsonObject();
                if (quoted != null) {
                    JsonObject q = new JsonObject();
                    String post = RelayHooks.postIdOfMessage(account, quoted.getDialogId(), quoted.getId());
                    if (post != null) q.addProperty("post", post);
                    String text = quoted.messageText != null ? quoted.messageText.toString() : "";
                    q.addProperty("text", text.length() > 300 ? text.substring(0, 300) : text);
                    under.add("quoted", q);
                }
                under.addProperty("via", "sheet");
                final String crumb = breadcrumb(under, quoted, host != null ? host.lang() : "en");
                RelayMain.post(new Runnable() {
                    @Override
                    public void run() {
                        show(account, bot, under, crumb);
                    }
                });
            }
        }, "relay-agent-sheet").start();
    }

    private static void show(final int account, final AgentChats.Chat bot, JsonObject under, final String crumb) {
        if (isInFront()) {
            return;
        }
        BaseFragment host = RelayAgentNavigation.mainTop();
        if (host == null || host.getParentActivity() == null) {
            return;
        }
        final ChatActivity chat = ChatActivity.of(bot.dialogId);
        BaseFragment.BottomSheetParams params = new BaseFragment.BottomSheetParams();
        params.occupyNavigationBar = false;
        params.onDismiss = new Runnable() {
            @Override
            public void run() {
                if (sheetChat == chat) {
                    sheetChat = null;
                    sheetLayout = null;
                    contextChannel = null;
                    contextScreen = null;
                }
            }
        };
        contextChannel = bot.channelId;
        contextScreen = under;
        sheetChat = chat;
        sheetAccount = account;
        INavigationLayout[] layouts = host.showAsSheet(chat, params);
        sheetLayout = layouts != null ? layouts[0] : null;
        RelayConfig.log(RelayAgentNavigation.TAG, "sheet: " + bot.title + " over " + under.get("kind"));
        if (!TextUtils.isEmpty(crumb)) {
            AndroidUtilities.runOnUIThread(new Runnable() {
                @Override
                public void run() {
                    if (sheetChat != chat) return;
                    // «Контекст: Настройки › Уведомления · Убрать» (iOS v1: the info toast instead of a strip).
                    Bulletin b = BulletinFactory.of(chat).createSimpleBulletin(R.raw.info,
                            LocaleController.formatString(R.string.RelayAgentContext, crumb),
                            LocaleController.getString(R.string.RelayAgentContextRemove), new Runnable() {
                                @Override
                                public void run() {
                                    contextScreen = null;
                                }
                            });
                    if (b.getLayout() != null) b.getLayout().setTag("relay-agent-sheet-chip");
                    b.show();
                }
            }, 450);
        }
    }

    /** «Настройки › Уведомления», «Чат: Иван Петров», «“the quoted message…”». */
    static String breadcrumb(JsonObject screen, MessageObject quoted, String lang) {
        boolean ru = "ru".equals(lang);
        if (quoted != null) {
            String text = quoted.messageText != null ? quoted.messageText.toString().trim().replace('\n', ' ') : "";
            if (text.length() > 40) text = text.substring(0, 40) + "…";
            return "«" + text + "»";
        }
        String kind = screen.has("kind") ? screen.get("kind").getAsString() : "";
        String title = screen.has("title") ? screen.get("title").getAsString() : "";
        switch (kind) {
            case "settings": {
                String root = ru ? "Настройки" : "Settings";
                String page = screen.has("page") ? screen.get("page").getAsString() : "";
                return "settings".equals(page) || TextUtils.isEmpty(title) ? root : root + " › " + title;
            }
            case "chat":
                return (ru ? "Чат: " : "Chat: ") + title;
            case "thread":
                return (ru ? "Тред: " : "Thread: ") + title;
            case "profile":
                return (ru ? "Профиль: " : "Profile: ") + title;
            case "chats":
                return ru ? "Чаты" : "Chats";
            case "activity":
                return ru ? "Активность" : "Activity";
            case "apps":
                return ru ? "Приложения" : "Apps";
            case "app":
                return (ru ? "Приложение: " : "App: ") + (screen.has("app") ? screen.get("app").getAsString() : "");
            default:
                return "";
        }
    }

    /**
     * {@code props.relay_screen} for a post to {@code channelId}: the screen under the agent's sheet while the person
     * writes there, null otherwise (the bridge thread asks).
     */
    public static JsonObject screenProps(int account, String channelId) {
        JsonObject screen = contextScreen;
        String channel = contextChannel;
        if (screen == null || channel == null || !channel.equals(channelId) || account != sheetAccount) {
            return null;
        }
        return screen.deepCopy();
    }

    // MARK: - «Спросить Виталика» in a message's menu

    /** The bot whose name the menu shows, cached off the main thread (the menu is built synchronously). */
    private static volatile String cachedBotTitle;
    private static volatile int cachedBotAccount = -1;

    /** Keeps the menu's bot name fresh (called when the chat list or a chat shows). */
    public static void refreshMenuTitle(final int account) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                AgentChats.Chat bot = agentBot(account);
                cachedBotTitle = bot != null ? bot.title : null;
                cachedBotAccount = account;
            }
        }, "relay-agent-title").start();
    }

    public static void addMessageOption(ChatActivity chat, MessageObject message, List<Integer> options, List<CharSequence> items, List<Integer> icons) {
        if (!RelayConfig.ENABLED || chat == null || message == null || message.messageOwner == null || message.messageOwner.action != null || message.getId() <= 0) {
            return;
        }
        int account = chat.getCurrentAccount();
        if (cachedBotAccount != account) {
            refreshMenuTitle(account);
            return;
        }
        String title = cachedBotTitle;
        if (TextUtils.isEmpty(title) || (chat == RelayAgentSheet.chat())) {
            return;
        }
        int at = Math.min(options.size(), Math.max(0, options.indexOf(ChatActivity.OPTION_REPLY) + 1));
        options.add(at, OPTION_ASK_AGENT);
        items.add(at, LocaleController.formatString(R.string.RelayAgentAsk, title));
        icons.add(at, R.drawable.msg_bot);
    }

    public static boolean handleMessageOption(ChatActivity chat, int option, MessageObject message) {
        if (option != OPTION_ASK_AGENT) {
            return false;
        }
        if (message != null) {
            open(chat.getCurrentAccount(), message);
        }
        return true;
    }

    /** The tab bar button's bot (its avatar and name), main-thread safe after a background lookup. */
    interface BotListener {
        void bot(AgentChats.Chat bot);
    }

    static void lookupBot(final int account, final BotListener listener) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final AgentChats.Chat bot = agentBot(account);
                cachedBotTitle = bot != null ? bot.title : null;
                cachedBotAccount = account;
                RelayMain.post(new Runnable() {
                    @Override
                    public void run() {
                        listener.bot(bot);
                    }
                });
            }
        }, "relay-agent-bot").start();
    }
}
