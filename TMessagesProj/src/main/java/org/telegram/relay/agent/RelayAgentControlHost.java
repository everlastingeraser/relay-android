package org.telegram.relay.agent;

import android.text.TextUtils;
import android.view.View;

import com.google.gson.JsonObject;

import org.relaychat.agent.control.AgentChats;
import org.relaychat.agent.control.AgentControl;
import org.relaychat.agent.control.Interruption;
import org.relaychat.agent.control.RelayRoute;
import org.relaychat.agent.control.SettingsCatalog;
import org.relaychat.agent.session.AgentHost;
import org.relaychat.agent.wire.AgentCommand;
import org.relaychat.agent.wire.AgentResult;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.relay.RelayConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.BulletinFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * Agent control on Android (docs/relay-agent-control.md, "(e) Android parity"; iOS {@code RelayAgentControl}): the
 * session's {@code ui_*} lane ({@link AgentHost.Control}) runs {@link AgentControl} over this app — the settings registry,
 * the person's chats, the screen, the busy state, the change toast with Undo, the navigation banner and «Вернуться».
 * One per account (its agent session's). Every method but the UI ones runs on the session's control lane.
 */
public final class RelayAgentControlHost implements AgentHost.Control, AgentControl.Host {
    private static final RelayAgentControlHost[] HOSTS = new RelayAgentControlHost[org.telegram.messenger.UserConfig.MAX_ACCOUNT_COUNT];
    private static boolean linksInstalled;

    final int account;
    final RelaySettingsRegistry registry;
    final Interruption interruption = new Interruption();
    private final AgentControl control = new AgentControl(this);
    /** Debug remote: toasts and banners wait for a tap (tests never race a 5 s timer). */
    static volatile boolean holdOverlays;
    /** The last commands, for the debug state. */
    final List<String> debugLog = Collections.synchronizedList(new ArrayList<String>());

    private List<AgentChats.Chat> chatsCache;
    private long chatsAt;

    RelayAgentControlHost(int account) {
        this.account = account;
        this.registry = new RelaySettingsRegistry(account);
        synchronized (HOSTS) {
            if (account >= 0 && account < HOSTS.length) HOSTS[account] = this;
            if (!linksInstalled) {
                linksInstalled = true;
                RelayAgentNavigation.installLinks();
            }
        }
        startSampling();
    }

    public static RelayAgentControlHost of(int account) {
        synchronized (HOSTS) {
            return account >= 0 && account < HOSTS.length ? HOSTS[account] : null;
        }
    }

    // MARK: AgentHost.Control

    @Override
    public AgentResult run(AgentCommand command) {
        debugLog.add(command.action + " " + command.id.substring(0, Math.min(8, command.id.length())));
        AgentResult result = control.run(command);
        debugLog.add("→ " + (result.error != null ? result.error : result.outcome));
        while (debugLog.size() > 30) debugLog.remove(0);
        RelayConfig.log(RelayAgentNavigation.TAG, command.action + " " + command.args + " → " + (result.ok ? result.outcome : result.error));
        return result;
    }

    // MARK: Sampling the composer (typing = a change within 8 s)

    private void startSampling() {
        AndroidUtilities.runOnUIThread(new Runnable() {
            @Override
            public void run() {
                if (of(account) != RelayAgentControlHost.this) return;
                if (!org.telegram.messenger.ApplicationLoader.mainInterfacePaused) {
                    try {
                        RelayAgentNavigation.sample(interruption);
                    } catch (Throwable ignore) {
                    }
                }
                AndroidUtilities.runOnUIThread(this, 1_000);
            }
        }, 1_000);
    }

    // MARK: AgentControl.Host

    @Override
    public String lang() {
        LocaleController.LocaleInfo info = LocaleController.getInstance().getCurrentLocaleInfo();
        return info != null && info.shortName != null && info.shortName.startsWith("ru") ? "ru" : "en";
    }

    @Override
    public AgentControl.Entry entry(String id) {
        return registry.entry(id);
    }

    @Override
    public synchronized List<AgentChats.Chat> chats() {
        long now = System.currentTimeMillis();
        if (chatsCache == null || now - chatsAt > 5_000) {
            chatsCache = org.telegram.relay.bridge.RelayHooks.agentChats(account);
            chatsAt = now;
        }
        return chatsCache;
    }

    @Override
    public void openSetting(final SettingsCatalog.Setting setting) {
        RelayMain.call(new Callable<Boolean>() {
            @Override
            public Boolean call() {
                RelayAgentNavigation.openSetting(setting);
                return true;
            }
        }, false);
    }

    long botDialog(String botUserId) {
        if (TextUtils.isEmpty(botUserId)) return 0;
        for (AgentChats.Chat c : chats()) if (botUserId.equals(c.botUserId)) return c.dialogId;
        return 0;
    }

    @Override
    public boolean lookingAtAgent(String botUserId) {
        final long bot = botDialog(botUserId);
        return Boolean.TRUE.equals(RelayMain.call(new Callable<Boolean>() {
            @Override
            public Boolean call() {
                if (RelayAgentSheet.isInFront()) return true;
                BaseFragment top = RelayAgentNavigation.visible(RelayAgentNavigation.mainTop());
                return bot != 0 && top instanceof ChatActivity && ((ChatActivity) top).getDialogId() == bot;
            }
        }, false));
    }

    // MARK: The change toast (one per turn, Undo)

    private Bulletin changeToast;
    private final List<Runnable> changeUndos = new ArrayList<Runnable>();
    private int changeCount;

    private TLRPC.User botUser(long dialogId) {
        return dialogId > 0 ? MessagesController.getInstance(account).getUser(dialogId) : null;
    }

    static String changedTitle(String lang, String bot, int count) {
        if ("ru".equals(lang)) {
            // No gendered verb for a bot (rc-2 UX AGEN-008), as iOS: «Agent Browser» / «Agent Browser · изменено настроек: 2».
            return count <= 1 ? bot : bot + " · изменено настроек: " + count;
        }
        return count <= 1 ? bot + " changed" : bot + " changed " + count + " settings";
    }

    @Override
    public void changeToast(final AgentCommand command, final String text, final Runnable undo, final Runnable show) {
        final long bot = botDialog(command.botUserId);
        final String lang = lang();
        RelayMain.post(new Runnable() {
            @Override
            public void run() {
                String name = command.botName();
                if (changeToast != null && changeToast.isShowing() && changeToast.getLayout() instanceof Bulletin.UsersLayout) {
                    // A second change while it is up updates it: «Виталик изменил 2 настройки», Undo reverts all.
                    changeUndos.add(undo);
                    changeCount++;
                    Bulletin.UsersLayout layout = (Bulletin.UsersLayout) changeToast.getLayout();
                    layout.textView.setText(changedTitle(lang, name, changeCount));
                    if (layout.subtitleView != null) layout.subtitleView.setText(text);
                    return;
                }
                changeUndos.clear();
                changeUndos.add(undo);
                changeCount = 1;
                BulletinFactory.UndoObject undoObject = new BulletinFactory.UndoObject();
                undoObject.onUndo = new Runnable() {
                    @Override
                    public void run() {
                        final List<Runnable> all = new ArrayList<Runnable>(changeUndos);
                        changeUndos.clear();
                        Collections.reverse(all);
                        // Off the main thread: a server setting's Undo waits for its answer.
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                for (Runnable r : all) {
                                    try {
                                        r.run();
                                    } catch (Throwable t) {
                                        RelayConfig.log(RelayAgentNavigation.TAG, "undo: " + t.getMessage());
                                    }
                                }
                            }
                        }, "relay-agent-undo").start();
                    }
                };
                undoObject.onAction = null;
                TLRPC.User user = botUser(bot);
                List<TLRPC.User> users = new ArrayList<TLRPC.User>();
                if (user != null) users.add(user);
                Bulletin b = BulletinFactory.global().createUsersBulletin(users, changedTitle(lang, name, 1), text, undoObject);
                if (holdOverlays) b.setDuration(Bulletin.DURATION_PROLONG * 1000);
                View layout = b.getLayout();
                if (layout instanceof Bulletin.ButtonLayout && ((Bulletin.ButtonLayout) layout).getButton() instanceof Bulletin.UndoButton) {
                    // «Отменить», as Telegram's undo bulletins and iOS («Отмена», the RU Undo string here, reads as
                    // Cancel; rc-2 QA AGEN-015).
                    ((Bulletin.UndoButton) ((Bulletin.ButtonLayout) layout).getButton()).setText("ru".equals(lang) ? "Отменить" : "Undo");
                }
                if (layout != null) {
                    layout.setTag("relay-agent-toast");
                    layout.setContentDescription(changedTitle(lang, name, 1) + ": " + text);
                    layout.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            // The text opens the setting (its row flashing).
                            if (changeToast != null) changeToast.hide();
                            if (show != null) new Thread(show, "relay-agent-show").start();
                        }
                    });
                }
                changeToast = b;
                b.show();
            }
        });
    }

    // MARK: Screen and navigation

    @Override
    public JsonObject screen() {
        return RelayAgentNavigation.screen(account, lang(), interruption);
    }

    @Override
    public AgentControl.Target resolve(RelayRoute route) {
        return RelayAgentNavigation.resolve(account, route, chats(), lang());
    }

    @Override
    public String busy(String originChannelId) {
        final Long origin = RelayAgentNavigation.originDialog(account, originChannelId);
        Interruption.State state = RelayMain.call(new Callable<Interruption.State>() {
            @Override
            public Interruption.State call() {
                RelayAgentNavigation.sample(interruption);
                return RelayAgentNavigation.state(account);
            }
        }, null);
        if (state == null) return "modal";
        return interruption.busy(state, origin, System.currentTimeMillis());
    }

    @Override
    public void banner(final AgentCommand command, final String text, final AgentControl.Opener open) {
        final long bot = botDialog(command.botUserId);
        final String lang = lang();
        RelayMain.post(new Runnable() {
            @Override
            public void run() {
                // Telegram's in-app banner at the top: «Виталик: Открыть: тред», a tap goes there.
                TLRPC.User user = botUser(bot);
                List<TLRPC.User> users = new ArrayList<TLRPC.User>();
                if (user != null) users.add(user);
                BulletinFactory.UndoObject go = new BulletinFactory.UndoObject();
                go.onUndo = new Runnable() {
                    @Override
                    public void run() {
                        open.open();
                    }
                };
                Bulletin b = BulletinFactory.global().createUsersBulletin(users, command.botName(), text, go);
                if (b.getLayout() instanceof Bulletin.ButtonLayout) {
                    Bulletin.ButtonLayout layout = (Bulletin.ButtonLayout) b.getLayout();
                    if (layout.getButton() instanceof Bulletin.UndoButton) {
                        ((Bulletin.UndoButton) layout.getButton()).setText("ru".equals(lang) ? "Открыть" : "Open");
                    }
                    layout.setTag("relay-agent-nav-banner");
                    layout.setContentDescription(command.botName() + ": " + text);
                    final Bulletin shown = b;
                    layout.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            shown.hide();
                            open.open();
                        }
                    });
                }
                if (holdOverlays) b.setDuration(Bulletin.DURATION_PROLONG * 1000);
                b.show(true);
            }
        });
    }

    @Override
    public boolean open(final AgentControl.Opener opener) {
        return Boolean.TRUE.equals(RelayMain.call(new Callable<Boolean>() {
            @Override
            public Boolean call() {
                return opener.open();
            }
        }, false, 5_000));
    }

    @Override
    public void returnToast(final AgentCommand command, final String target) {
        final Long origin = RelayAgentNavigation.originDialog(account, command.channelId);
        final long bot = botDialog(command.botUserId);
        final String lang = lang();
        if (origin == null) return;
        RelayMain.post(new Runnable() {
            @Override
            public void run() {
                if (changeToast != null && changeToast.isShowing()) {
                    return; // Undo wins the slot (decision 6).
                }
                TLRPC.User user = botUser(bot);
                List<TLRPC.User> users = new ArrayList<TLRPC.User>();
                if (user != null) users.add(user);
                BulletinFactory.UndoObject back = new BulletinFactory.UndoObject();
                back.onUndo = new Runnable() {
                    @Override
                    public void run() {
                        RelayAgentNavigation.push(ChatActivity.of(origin));
                    }
                };
                String title = "ru".equals(lang) ? command.botName() : command.botName() + " opened";
                Bulletin b = BulletinFactory.global().createUsersBulletin(users, title, target, back);
                if (b.getLayout() instanceof Bulletin.ButtonLayout) {
                    Bulletin.ButtonLayout layout = (Bulletin.ButtonLayout) b.getLayout();
                    if (layout.getButton() instanceof Bulletin.UndoButton) {
                        ((Bulletin.UndoButton) layout.getButton()).setText("ru".equals(lang) ? "Вернуться" : "Go Back");
                    }
                    layout.setTag("relay-agent-back-toast");
                }
                if (holdOverlays) b.setDuration(Bulletin.DURATION_PROLONG * 1000);
                b.show();
            }
        });
    }

    @Override
    public void settle() {
        try {
            Thread.sleep(600);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // MARK: Debug remote (RelayAgentDebug op agent-control)

    JsonObject debugState() {
        JsonObject o = new JsonObject();
        synchronized (debugLog) {
            com.google.gson.JsonArray log = new com.google.gson.JsonArray();
            for (String s : debugLog) log.add(s);
            o.add("log", log);
        }
        o.addProperty("registry", registry.size());
        o.addProperty("hold", holdOverlays);
        o.addProperty("sheet", RelayMain.call(new Callable<Boolean>() {
            @Override
            public Boolean call() {
                return RelayAgentSheet.isInFront();
            }
        }, false));
        o.addProperty("minimized", RelayMain.call(new Callable<Boolean>() {
            @Override
            public Boolean call() {
                return RelayAgentSheet.isMinimized();
            }
        }, false));
        String busy = busy(null);
        o.addProperty("busy", busy != null ? busy : "");
        o.add("screen", screen());
        AgentChats.Chat bot = RelayAgentSheet.agentBot(account);
        o.addProperty("agent", bot != null ? bot.title + " (" + bot.botUserId + ")" : "");
        return o;
    }

    /** Runs a ui_* command here as if the plugin sent it, from the person's agent (setup only). */
    AgentResult debugRun(String action, JsonObject args) {
        AgentChats.Chat bot = RelayAgentSheet.agentBot(account);
        AgentCommand command = new AgentCommand("debug-" + System.nanoTime(), action, args, bot != null ? bot.botUserId : "",
                "", bot != null ? bot.title : "Agent", bot != null ? bot.channelId : "", Long.MAX_VALUE, 2, null);
        return run(command);
    }
}
