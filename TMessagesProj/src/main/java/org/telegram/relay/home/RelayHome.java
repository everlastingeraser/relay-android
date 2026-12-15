package org.telegram.relay.home;

import android.util.Log;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import org.relaychat.agent.apps.FileStore;
import org.relaychat.agent.home.HomeCard;
import org.relaychat.agent.home.HomeStore;
import org.relaychat.agent.session.Clock;
import org.relaychat.agent.wire.PluginTransport;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.UserConfig;
import org.telegram.relay.account.RelayAccount;
import org.telegram.relay.account.RelaySession;
import org.telegram.relay.account.RelaySessionStore;
import org.telegram.relay.mattermost.MattermostClient;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * The home cards of one account (docs/relay/HOME-WIDGETS.md; docs relay-home-widgets.md, review decision 5): the core's
 * {@link HomeStore} over the plugin on its own lane ({@code home-<n>}). Unlike the Hub it does not need the account's
 * agent coordinator: a widget drawn or tapped in a cold process (the launcher's update, a ± tap, the periodic job)
 * makes the store from the stored session ({@link RelaySessionStore}) and its files. The coordinator tells it about
 * connects, foregrounds and {@code home_changed}; a logout drops it and its files.
 *
 * <p>Every change of a store redraws the placed widgets ({@link RelayHomeWidgetProvider#updateAll}, coalesced) and
 * tells the in-app listeners (Settings › Home Screen Widgets) on the main thread.
 */
public final class RelayHome {
    static final String TAG = "RelayHome";
    static final String PLUGIN = "org.relaychat.browser";

    public interface Listener {
        void homeChanged(int account);
    }

    private static final RelayHome[] instances = new RelayHome[UserConfig.MAX_ACCOUNT_COUNT];
    private static final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();

    public final int account;
    public final String userId;
    public final String serverUrl;
    public final HomeStore store;
    private final ExecutorService lane;
    private volatile boolean pullQueued;
    volatile String lastReason = "";

    private RelayHome(int account, RelaySession session, MattermostClient client) {
        this.account = account;
        this.userId = session.userId;
        this.serverUrl = session.serverUrl;
        PluginTransport transport = (method, path, body, timeoutMs) -> {
            try {
                MattermostClient.PluginResponse r = client.pluginRaw(method, PLUGIN, path, body, timeoutMs);
                return new PluginTransport.Response(r.statusCode, r.body.getBytes(StandardCharsets.UTF_8));
            } catch (Throwable t) {
                Log.w(TAG, method + " " + path + ": " + t.getMessage());
                return null;
            }
        };
        this.store = new HomeStore(transport, files(), session.userId, CLOCK, () -> changed(account));
        this.lane = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "home-" + account);
            t.setDaemon(true);
            return t;
        });
    }

    static FileStore files() {
        return new FileStore.Dir(ApplicationLoader.applicationContext.getFilesDir());
    }

    static final Clock CLOCK = new Clock() {
        @Override
        public long elapsedMs() {
            return android.os.SystemClock.elapsedRealtime();
        }

        @Override
        public long wallMs() {
            return System.currentTimeMillis();
        }

        @Override
        public void sleep(long ms) throws InterruptedException {
            if (ms > 0) Thread.sleep(ms);
        }
    };

    /** The account's home cards, made on first use from its session; null when the slot is not signed in. */
    public static RelayHome of(int account) {
        if (account < 0 || account >= instances.length) return null;
        RelaySession session = RelaySessionStore.get(account);
        synchronized (instances) {
            RelayHome h = instances[account];
            if (session == null) {
                if (h != null) {
                    instances[account] = null;
                    h.store.close();
                    h.lane.shutdownNow();
                }
                return null;
            }
            if (h != null && session.userId.equals(h.userId) && session.serverUrl.equals(h.serverUrl)) return h;
            if (h != null) {
                h.store.close();
                h.lane.shutdownNow();
            }
            RelayAccount ra = RelayAccount.get(account);
            if (ra == null) return null;
            h = new RelayHome(account, session, ra.client);
            instances[account] = h;
            return h;
        }
    }

    /** The signed-in slot of a Mattermost user on a server, or -1. */
    public static int accountOf(String userId, String serverUrl) {
        if (userId == null) return -1;
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            RelaySession s = RelaySessionStore.get(a);
            if (s != null && userId.equals(s.userId) && (serverUrl == null || sameServer(serverUrl, s.serverUrl))) return a;
        }
        return -1;
    }

    static boolean sameServer(String a, String b) {
        return trim(a).equalsIgnoreCase(trim(b));
    }

    private static String trim(String s) {
        String t = s != null ? s.trim() : "";
        while (t.endsWith("/")) t = t.substring(0, t.length() - 1);
        return t;
    }

    // MARK: Lifecycle (RelayAgentCoordinator, RelayAuth)

    /** Every connect and foreground: the list is pulled ({@code if_rev}, usually a 304). */
    public static void onConnected(int account) {
        RelayHome h = of(account);
        if (h != null) h.pullSoon("connected");
        // A force-stop cancels the periodic job; the next launch with widgets placed brings it back.
        if (RelayHomeWidgetProvider.anyPlaced(ApplicationLoader.applicationContext)) RelayHomeJob.schedule(ApplicationLoader.applicationContext);
    }

    /** {@code home_changed} (socket thread): a remove drops its card at once; any event pulls. */
    public static void onEvent(int account, final JsonObject data) {
        final RelayHome h = of(account);
        if (h == null || data == null) return;
        h.onLane(() -> {
            if (h.store.handleEvent(data)) h.pull("event " + (data.has("kind") ? data.get("kind").getAsString() : "?"));
        });
    }

    /** Logout: the account's cards and queued taps go; its placed widgets say «Sign in». */
    public static void onLoggedOut(int account, String userId) {
        RelayHome h;
        synchronized (instances) {
            h = instances[account];
            instances[account] = null;
        }
        if (h != null) {
            // A pull or a send past its network call must not write the files back after they are deleted.
            h.store.close();
            h.lane.shutdownNow();
        }
        RelayHomeUi.forgetAccount(account);
        try {
            if (userId != null) files().delete(HomeStore.dirOf(userId));
        } catch (Throwable t) {
            Log.w(TAG, "logout cleanup: " + t);
        }
        changed(account);
    }

    // MARK: The lane

    /** Runs {@code r} on the account's lane; false when the lane is shut (signed out). */
    public boolean onLane(Runnable r) {
        try {
            lane.execute(() -> {
                try {
                    r.run();
                } catch (Throwable t) {
                    Log.w(TAG, "[" + account + "] lane: " + t);
                }
            });
            return true;
        } catch (RuntimeException ignore) {
            return false; // stopped
        }
    }

    /** Pulls on the lane; a pull already queued takes this one along. */
    public void pullSoon(final String reason) {
        if (pullQueued) return;
        pullQueued = true;
        onLane(() -> {
            pullQueued = false;
            pull(reason);
        });
    }

    /** Lane only: {@code GET v1/home} (and the queued taps). */
    void pull(String reason) {
        lastReason = reason;
        store.refresh(reason);
    }

    /** Runs {@code r} on the lane and waits up to {@code timeoutMs} (a broadcast's or a job's background work). */
    boolean runAndWait(Runnable r, long timeoutMs) {
        final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        boolean queued = onLane(() -> {
            try {
                r.run();
            } finally {
                done.countDown();
            }
        });
        if (!queued) return false; // signed out: nothing to wait for
        try {
            return done.await(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            return false;
        }
    }

    // MARK: Listeners

    public static void addListener(Listener l) {
        listeners.addIfAbsent(l);
    }

    public static void removeListener(Listener l) {
        listeners.remove(l);
    }

    private static final Runnable redraw = () -> RelayHomeWidgetProvider.updateAll(ApplicationLoader.applicationContext, "store");

    static void changed(final int account) {
        AndroidUtilities.runOnUIThread(() -> {
            for (Listener l : listeners) l.homeChanged(account);
        });
        // Coalesced: a pull and its queued taps redraw once.
        AndroidUtilities.cancelRunOnUIThread(redraw);
        AndroidUtilities.runOnUIThread(redraw, 250);
    }

    /**
     * Relay's passcode lock is on now (Telegram's rule, {@code AndroidUtilities.needShowPasscode} without its
     * foreground part): a passcode is set and the app is locked, or the auto-lock time since the last pause has
     * passed. Widgets then show no values (docs relay-home-widgets.md D9, review decision 11).
     */
    public static boolean lockedNow() {
        try {
            org.telegram.messenger.SharedConfig.loadConfig();
            if (org.telegram.messenger.SharedConfig.passcodeHash.length() == 0) return false;
            if (org.telegram.messenger.SharedConfig.appLocked) return true;
            int uptime = (int) (android.os.SystemClock.elapsedRealtime() / 1000);
            int paused = org.telegram.messenger.SharedConfig.lastPauseTime;
            int autoLock = org.telegram.messenger.SharedConfig.autoLockIn;
            return paused != 0 && (autoLock != 0 && paused + autoLock <= uptime || uptime + 5 < paused);
        } catch (Throwable t) {
            return false;
        }
    }

    /** When the auto-lock will lock Relay (wall ms), or 0: not pending (no passcode, locked already, in front). */
    public static long lockAt() {
        try {
            org.telegram.messenger.SharedConfig.loadConfig();
            int paused = org.telegram.messenger.SharedConfig.lastPauseTime;
            int autoLock = org.telegram.messenger.SharedConfig.autoLockIn;
            if (org.telegram.messenger.SharedConfig.passcodeHash.length() == 0 || org.telegram.messenger.SharedConfig.appLocked || paused == 0 || autoLock == 0) return 0;
            long inMs = ((long) (paused + autoLock) - android.os.SystemClock.elapsedRealtime() / 1000) * 1000L;
            return inMs > 0 ? System.currentTimeMillis() + inMs + 1000 : 0;
        } catch (Throwable t) {
            return 0;
        }
    }

    /** Relay locked or unlocked with its passcode: the widgets hide or show their values. */
    public static void onLockChanged(String why) {
        AndroidUtilities.cancelRunOnUIThread(redraw);
        AndroidUtilities.runOnUIThread(() -> RelayHomeWidgetProvider.updateAll(ApplicationLoader.applicationContext, why), 100);
    }

    /** A card of this account by bot and slug (the chat button), or null. */
    public HomeCard card(String bot, String slug) {
        return store.card(bot + "." + slug);
    }

    // MARK: Debug

    public static JsonObject debugState() {
        JsonObject o = new JsonObject();
        JsonArray accounts = new JsonArray();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            RelaySession s = RelaySessionStore.get(a);
            if (s == null) continue;
            RelayHome h = of(a);
            JsonObject x = h != null ? h.store.debugState() : new JsonObject();
            x.addProperty("account", a);
            if (h != null) x.addProperty("lastReason", h.lastReason);
            accounts.add(x);
        }
        o.add("accounts", accounts);
        o.add("widgets", RelayHomeWidgetConfig.debugState(ApplicationLoader.applicationContext));
        o.addProperty("locked", lockedNow());
        o.addProperty("nextRedraw", RelayHomeWidgetProvider.nextRedraw);
        return o;
    }
}
