package org.telegram.relay.agent;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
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
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheetTabs;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.INavigationLayout;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.LaunchActivity;

import java.util.ArrayList;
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
 * <p>Minimizing (rc-2): the sheet goes into Telegram-Android's minimized bar ({@code BottomSheetTabs}) as mini apps
 * do: the collapse button ({@code arrow_more}, beside ⋯, as in {@code BotWebViewSheet}), the system Back at the sheet's
 * root, and a navigation from the sheet minimize it; the chat's own back arrow closes it (iOS: ✕ closes, a swipe down
 * or a navigation minimizes). The bar's tab is a Relay kind ({@code WebTabData.relayRestore}): the bot's name, the bot
 * icon, a picture of the sheet for the tabs overview; tapping it opens the sheet again on the same topic (the draft is
 * the chat's own) with the screen under it as context. Differences from iOS, by Telegram-Android's own design: the
 * chat is closed while minimized and opened again from the tab (Telegram-Android's tabs keep only web views and
 * articles alive), and the bar does not survive the app being killed (Telegram-Android's tabs are in memory).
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

    /** A navigation goes under the sheet: the sheet steps aside first, into Telegram's minimized bar. */
    static void minimizeIfInFront() {
        if (sheetChat != null) {
            minimize();
        }
    }

    private static final int MENU_COLLAPSE = 0x52a7a11;
    /** The minimized agent's tab in Telegram's bar (one at a time; main thread). */
    private static BottomSheetTabs.WebTabData minimizedTab;
    private static String sheetTitle;

    static BottomSheetTabs tabsBar() {
        return LaunchActivity.instance != null ? LaunchActivity.instance.getBottomSheetTabs() : null;
    }

    /** Whether the agent sits in Telegram's minimized bar (the debug remote's state, ui_screen). */
    static boolean isMinimized() {
        BottomSheetTabs tabs = tabsBar();
        if (tabs == null) return false;
        for (BottomSheetTabs.WebTabData t : tabs.getTabs()) {
            if (t.relayRestore != null) return true;
        }
        return false;
    }

    /**
     * The sheet goes into Telegram's minimized bar (BottomSheetTabs), as a mini app's collapse does: a tab with the
     * bot's name that opens the sheet again on the same topic. Without the bar (no activity) it just closes.
     */
    static void minimize() {
        final ChatActivity chat = sheetChat;
        final int account = sheetAccount;
        if (chat == null) {
            return;
        }
        BottomSheetTabs tabs = tabsBar();
        if (tabs != null) {
            dropMinimized(tabs);
            final BottomSheetTabs.WebTabData tab = new BottomSheetTabs.WebTabData();
            tab.title = !TextUtils.isEmpty(sheetTitle) ? sheetTitle : LocaleController.getString(R.string.RelayAgentTab);
            tab.actionBarColor = Theme.getColor(Theme.key_actionBarDefault, chat.getResourceProvider());
            tab.backgroundColor = Theme.getColor(Theme.key_windowBackgroundWhite, chat.getResourceProvider());
            tab.relayRestore = new Runnable() {
                @Override
                public void run() {
                    if (minimizedTab == tab) {
                        minimizedTab = null;
                    }
                    open(account, null);
                }
            };
            // The tabs overview shows a picture of the sheet, as it does a mini app's (Telegram's hardware render).
            try {
                View view = sheetLayout != null ? sheetLayout.getView() : chat.getFragmentView();
                if (view != null && view.getWidth() > 0 && view.getHeight() > 0 && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    tab.viewWidth = view.getWidth();
                    tab.viewHeight = view.getHeight();
                    org.telegram.ui.ActionBar.BottomSheetTabsOverlay.renderHardwareViewToBitmap(view, 0, picture -> tab.previewBitmap = picture);
                }
            } catch (Throwable ignore) {
            }
            minimizedTab = tab;
            tabs.pushTab(tab);
            RelayConfig.log(RelayAgentNavigation.TAG, "sheet minimized: " + tab.title);
        }
        try {
            // The sheet's root fragment finishing dismisses the sheet (BaseFragment.finishFragment: its parent dialog).
            chat.finishFragment();
        } catch (Throwable ignore) {
        }
    }

    /** The agent's earlier tab leaves the bar (the sheet is up again, or a newer one replaces it). */
    private static void dropMinimized(BottomSheetTabs tabs) {
        if (minimizedTab != null && tabs != null) {
            tabs.removeTab(minimizedTab, true);
        }
        minimizedTab = null;
        if (tabs != null) {
            for (BottomSheetTabs.WebTabData t : new ArrayList<>(tabs.getTabs())) {
                if (t.relayRestore != null) {
                    tabs.removeTab(t, true);
                }
            }
        }
    }

    /** Telegram's mini-app collapse button (arrow_more) beside ⋯ in the sheet's chat. */
    private static void addCollapseButton(final ChatActivity chat) {
        try {
            if (chat.getActionBar() == null) {
                return;
            }
            ActionBarMenu menu = chat.getActionBar().createMenu();
            if (menu.getItem(MENU_COLLAPSE) != null) {
                return;
            }
            ActionBarMenuItem item = menu.addItem(MENU_COLLAPSE, R.drawable.arrow_more);
            int at = Math.max(0, menu.indexOfChild(item));
            if (menu.getChildCount() > 1 && at == menu.getChildCount() - 1) {
                // Left of ⋯, where the mini app has it.
                menu.removeView(item);
                menu.addView(item, menu.getChildCount() - 1);
            }
            item.setContentDescription(LocaleController.getString(R.string.RelayAgentMinimize));
            item.setTag("relay-agent-sheet-minimize");
            item.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (chat == sheetChat) {
                        minimize();
                    }
                }
            });
        } catch (Throwable t) {
            RelayConfig.log(RelayAgentNavigation.TAG, "sheet collapse button: " + t);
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
        dropMinimized(tabsBar());
        final ChatActivity chat = ChatActivity.of(bot.dialogId);
        BaseFragment.BottomSheetParams params = new BaseFragment.BottomSheetParams();
        params.occupyNavigationBar = false;
        params.relayOnRootBack = new Runnable() {
            @Override
            public void run() {
                // Back at the sheet's root minimizes it, as Telegram-Android's mini apps do (BotWebViewSheet.onBackPressed).
                if (chat == sheetChat) {
                    minimize();
                } else {
                    chat.finishFragment();
                }
            }
        };
        params.onOpenAnimationFinished = new Runnable() {
            @Override
            public void run() {
                addCollapseButton(chat);
            }
        };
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
        sheetTitle = bot.title;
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
