package org.telegram.relay.home;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.util.SizeF;
import android.widget.RemoteViews;

import org.relaychat.agent.home.HomeCard;
import org.relaychat.agent.home.HomeWidgetRules;
import org.telegram.messenger.UserConfig;
import org.telegram.relay.account.RelaySession;
import org.telegram.relay.account.RelaySessionStore;
import org.telegram.ui.LaunchActivity;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * «Relay · Bot widget» on the Home Screen (docs/relay/HOME-WIDGETS.md; docs relay-home-widgets.md, Android map): one
 * widget kind drawing one home card in three size buckets ({@link HomeWidgetRules#size}; on API 31+ all three are
 * handed over at once through {@code RemoteViews(Map<SizeF, RemoteViews>)} and the launcher picks per size). The card
 * of each widget is in {@link RelayHomeWidgetConfig}; a widget placed without a choice takes the person's last «Add to
 * Home Screen» pick, else the newest card, and keeps it.
 *
 * <p>Taps: the widget opens the card's link in Relay ({@link RelayHomeUi#ACTION_OPEN}); ↻ and the scoreboard's ±
 * are broadcasts to this provider handled with {@code goAsync()} on the account's lane (a tap shows at once, then the
 * server is told; failures stay queued). {@link #ACTION_PINNED} is {@code requestPinAppWidget}'s success callback,
 * which carries the chosen card.
 */
public class RelayHomeWidgetProvider extends AppWidgetProvider {
    static final String TAG = "RelayHomeWidget";
    public static final String ACTION_REFRESH = "org.relaychat.home.REFRESH";
    public static final String ACTION_SCORE = "org.relaychat.home.SCORE";
    public static final String ACTION_PINNED = "org.relaychat.home.PINNED";
    static final String EXTRA_USER = "relay_home_user";
    static final String EXTRA_SERVER = "relay_home_server";
    static final String EXTRA_CARD = "relay_home_card";
    static final String EXTRA_TITLE = "relay_home_title";
    static final String EXTRA_SIDE = "relay_home_side";
    static final String EXTRA_DELTA = "relay_home_delta";
    /** Pulls when the stored list is older than this and a widget is drawn. */
    static final long STALE_LIST_MS = 10 * 60 * 1000L;

    /** What each widget showed last (debug remote): state and line. */
    private static final Map<Integer, String> shown = new ConcurrentHashMap<>();

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] appWidgetIds) {
        for (int id : appWidgetIds) render(context, manager, id);
        RelayHomeJob.schedule(context);
        pullIfOld(context);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int appWidgetId, Bundle newOptions) {
        render(context, manager, appWidgetId);
    }

    @Override
    public void onDeleted(Context context, int[] appWidgetIds) {
        RelayHomeWidgetConfig.remove(context, appWidgetIds);
        for (int id : appWidgetIds) shown.remove(id);
    }

    @Override
    public void onEnabled(Context context) {
        RelayHomeJob.schedule(context);
    }

    @Override
    public void onDisabled(Context context) {
        RelayHomeJob.cancel(context);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_SCORE.equals(action) || ACTION_REFRESH.equals(action)) {
            handleTap(context.getApplicationContext(), intent, goAsync());
            return;
        }
        if (ACTION_PINNED.equals(action)) {
            int id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
            String card = intent.getStringExtra(EXTRA_CARD);
            Log.i(TAG, "pinned " + id + " card " + card);
            if (id != AppWidgetManager.INVALID_APPWIDGET_ID && card != null) {
                RelayHomeWidgetConfig.set(context, id, intent.getStringExtra(EXTRA_USER), intent.getStringExtra(EXTRA_SERVER), card, intent.getStringExtra(EXTRA_TITLE));
                RelayHomeWidgetConfig.clearPending(context);
                render(context, AppWidgetManager.getInstance(context), id);
                RelayHomeUi.notePinned(card);
            }
            return;
        }
        super.onReceive(context, intent);
    }

    /** ± or ↻ off the main thread: the account's lane, then every widget redrawn, then the broadcast finishes (≤ 9 s). */
    private static void handleTap(final Context ctx, final Intent intent, final PendingResult result) {
        final int widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        final int account = RelayHome.accountOf(intent.getStringExtra(EXTRA_USER), intent.getStringExtra(EXTRA_SERVER));
        final RelayHome home = RelayHome.of(account);
        if (home == null) {
            result.finish();
            return;
        }
        final boolean score = ACTION_SCORE.equals(intent.getAction());
        final String card = intent.getStringExtra(EXTRA_CARD);
        final int side = intent.getIntExtra(EXTRA_SIDE, -1);
        final int delta = intent.getIntExtra(EXTRA_DELTA, 0);
        new Thread(() -> {
            try {
                if (score) {
                    // Shown at once (this widget, before the request), then sent with whatever else is queued.
                    home.runAndWait(() -> home.store.score(card, side, delta), 2000);
                    if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) render(ctx, AppWidgetManager.getInstance(ctx), widgetId);
                    home.runAndWait(home.store::drainOps, 7000);
                } else {
                    home.runAndWait(() -> home.pull("widget refresh"), 8500);
                }
                updateAll(ctx, score ? "score" : "refresh");
            } catch (Throwable t) {
                Log.w(TAG, "tap: " + t);
            } finally {
                result.finish();
            }
        }, "relay-home-tap").start();
    }

    // MARK: Drawing

    static int[] placedIds(Context ctx) {
        try {
            return AppWidgetManager.getInstance(ctx).getAppWidgetIds(new ComponentName(ctx, RelayHomeWidgetProvider.class));
        } catch (Throwable t) {
            return new int[0];
        }
    }

    static boolean anyPlaced(Context ctx) {
        return placedIds(ctx).length > 0;
    }

    /** Redraws every placed widget (a store changed, a tap, the job). */
    public static void updateAll(Context ctx, String reason) {
        int[] ids = placedIds(ctx);
        if (ids.length == 0) return;
        AppWidgetManager m = AppWidgetManager.getInstance(ctx);
        for (int id : ids) render(ctx, m, id);
        Log.i(TAG, "redrew " + ids.length + " (" + reason + ")");
    }

    /** Pulls the accounts of the placed widgets when their stored list is old (drawn by a cold process). */
    static void pullIfOld(Context ctx) {
        long now = System.currentTimeMillis();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (RelaySessionStore.get(a) == null) continue;
            RelayHome h = RelayHome.of(a);
            if (h != null && now - h.store.fetchedAt() > STALE_LIST_MS) h.pullSoon("widget drawn");
        }
    }

    static String lastShown(int id) {
        String s = shown.get(id);
        return s != null ? s : "";
    }

    static void render(Context ctx, AppWidgetManager manager, int id) {
        try {
            RelayHomeWidgetViews.Model model = model(ctx, id);
            RemoteViews views;
            if (Build.VERSION.SDK_INT >= 31) {
                Map<SizeF, RemoteViews> map = new HashMap<>();
                HomeWidgetRules.Size[] sizes = {HomeWidgetRules.Size.SMALL, HomeWidgetRules.Size.MEDIUM, HomeWidgetRules.Size.LARGE};
                for (int i = 0; i < sizes.length; i++) {
                    float[] dp = HomeWidgetRules.SIZES_DP[i];
                    map.put(new SizeF(dp[0], dp[1]), RelayHomeWidgetViews.build(ctx, model, sizes[i]));
                }
                views = new RemoteViews(map);
            } else {
                views = RelayHomeWidgetViews.build(ctx, model, sizeOf(manager, id));
            }
            manager.updateAppWidget(id, views);
            Bundle o = manager.getAppWidgetOptions(id);
            String dims = o != null ? o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) + "-" + o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH) + "x"
                    + o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT) + "-" + o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT) + "dp " + sizeOf(manager, id) : "";
            shown.put(id, model.state + (model.card != null ? " " + model.card.id + " «" + model.card.content().line() + "»" : "") + " " + dims);
        } catch (Throwable t) {
            Log.e(TAG, "render " + id, t);
        }
    }

    /** The bucket from the widget's options (portrait: the minimum width and the maximum height, as launchers report). */
    static HomeWidgetRules.Size sizeOf(AppWidgetManager manager, int id) {
        Bundle o = manager.getAppWidgetOptions(id);
        if (o == null) return HomeWidgetRules.Size.MEDIUM;
        return HomeWidgetRules.size(o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH), o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT));
    }

    /** What a widget shows now: its card (adopting a default when it has none), or a state. */
    static RelayHomeWidgetViews.Model model(Context ctx, int id) {
        RelayHomeWidgetViews.Model m = new RelayHomeWidgetViews.Model();
        m.now = System.currentTimeMillis();
        m.strings = RelayHomeStrings.current();
        RelayHomeWidgetConfig cfg = RelayHomeWidgetConfig.get(ctx, id);
        if (cfg == null) cfg = adoptDefault(ctx, id);
        int account = cfg != null ? RelayHome.accountOf(cfg.userId, cfg.serverUrl) : anySignedIn();
        RelayHome home = account >= 0 ? RelayHome.of(account) : null;
        HomeCard card = home != null && cfg != null ? home.store.card(cfg.cardId) : null;
        m.state = HomeWidgetRules.state(cfg != null ? cfg.cardId : null, home != null, home != null && home.store.unauthorized(),
                home != null && home.store.unsupported(), card);
        m.card = card;
        m.chosenTitle = cfg != null ? cfg.title : null;
        m.open = RelayHomeUi.openIntent(ctx, id, cfg, card);
        if (card != null && home != null) {
            m.refresh = broadcast(ctx, id, 1, ACTION_REFRESH, home, card, -1, 0);
            if (card.isScoreboard()) {
                int step = card.content().step;
                m.score = new PendingIntent[2][2];
                for (int side = 0; side < 2; side++) {
                    m.score[side][0] = broadcast(ctx, id, 2 + side * 2, ACTION_SCORE, home, card, side, -step);
                    m.score[side][1] = broadcast(ctx, id, 3 + side * 2, ACTION_SCORE, home, card, side, step);
                }
            }
        }
        return m;
    }

    private static int anySignedIn() {
        int selected = UserConfig.selectedAccount;
        if (selected >= 0 && selected < UserConfig.MAX_ACCOUNT_COUNT && RelaySessionStore.get(selected) != null) return selected;
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) if (RelaySessionStore.get(a) != null) return a;
        return -1;
    }

    /**
     * A widget placed without a choice (the launcher's picker skips the configuration with {@code
     * configuration_optional}, or the pin's callback is still on its way): the person's recent «Add to Home Screen»
     * pick, else the selected account's newest card. Kept for the widget, so it never follows a later default
     * (iOS P0: a default that moves changes widgets the person never edited).
     */
    private static RelayHomeWidgetConfig adoptDefault(Context ctx, int id) {
        RelayHomeWidgetConfig pick = RelayHomeWidgetConfig.pending(ctx);
        if (pick != null && RelayHome.accountOf(pick.userId, pick.serverUrl) >= 0) {
            RelayHomeWidgetConfig.set(ctx, id, pick.userId, pick.serverUrl, pick.cardId, pick.title);
            Log.i(TAG, "widget " + id + " takes the pick " + pick.cardId);
            return pick;
        }
        int account = anySignedIn();
        RelayHome home = account >= 0 ? RelayHome.of(account) : null;
        if (home == null) return null;
        List<HomeCard> cards = home.store.cards();
        if (cards.isEmpty()) return null;
        HomeCard newest = cards.get(0);
        RelaySession s = RelaySessionStore.get(account);
        RelayHomeWidgetConfig.set(ctx, id, s.userId, s.serverUrl, newest.id, newest.title);
        Log.i(TAG, "widget " + id + " takes the newest card " + newest.id);
        return RelayHomeWidgetConfig.get(ctx, id);
    }

    private static PendingIntent broadcast(Context ctx, int widgetId, int slot, String action, RelayHome home, HomeCard card, int side, int delta) {
        Intent i = new Intent(ctx, RelayHomeWidgetProvider.class);
        i.setAction(action);
        i.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId);
        i.putExtra(EXTRA_USER, home.userId);
        i.putExtra(EXTRA_SERVER, home.serverUrl);
        i.putExtra(EXTRA_CARD, card.id);
        i.putExtra(EXTRA_SIDE, side);
        i.putExtra(EXTRA_DELTA, delta);
        return PendingIntent.getBroadcast(ctx, widgetId * 16 + slot, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static Intent launchIntent(Context ctx) {
        return new Intent(ctx, LaunchActivity.class);
    }
}
