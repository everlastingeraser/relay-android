package org.telegram.relay.home;

import android.app.Activity;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.widget.RemoteViews;

import org.relaychat.agent.home.HomeCard;
import org.relaychat.agent.home.HomeWidgetRules;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.relay.account.RelaySession;
import org.telegram.relay.account.RelaySessionStore;
import org.telegram.relay.hub.RelayHubPanel;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.LaunchActivity;

/**
 * Relay's side of the Home Screen widgets (docs/relay/HOME-WIDGETS.md): «На экран «Домой»» / «Add to Home Screen»
 * from the chat button and from Settings ({@link #add}: {@code requestPinAppWidget} with the card in the success
 * callback, the manual steps where the launcher cannot pin), the chat button's {@code relay://home/add} link, and a
 * widget's tap ({@link #ACTION_OPEN}: after the passcode, the widget's account, then the card's link).
 */
public final class RelayHomeUi {
    static final String TAG = "RelayHomeUi";
    public static final String ACTION_OPEN = "org.relaychat.home.OPEN";
    private static final long WAIT_MS = 60_000;

    private RelayHomeUi() {
    }

    // MARK: The widget's tap

    /** The widget's tap: Relay at the card's link (no card: Relay as it was). */
    static PendingIntent openIntent(Context ctx, int widgetId, RelayHomeWidgetConfig cfg, HomeCard card) {
        Intent i = new Intent(ctx, LaunchActivity.class);
        i.setAction(ACTION_OPEN);
        i.setData(Uri.parse("relay-home://widget/" + widgetId));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (cfg != null) {
            i.putExtra(RelayHomeWidgetProvider.EXTRA_USER, cfg.userId);
            i.putExtra(RelayHomeWidgetProvider.EXTRA_SERVER, cfg.serverUrl);
            i.putExtra(RelayHomeWidgetProvider.EXTRA_CARD, cfg.cardId);
        }
        return PendingIntent.getActivity(ctx, widgetId * 16, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static int pendingAccount = -1;
    private static String pendingCard;
    private static long pendingUntil;
    private static boolean polling;
    static volatile String last = "";

    /** {@code LaunchActivity.handleIntent}: true when it was a widget's tap (handled after the passcode). */
    public static boolean onIntent(Intent intent) {
        if (intent == null || !ACTION_OPEN.equals(intent.getAction())) return false;
        String user = intent.getStringExtra(RelayHomeWidgetProvider.EXTRA_USER);
        String server = intent.getStringExtra(RelayHomeWidgetProvider.EXTRA_SERVER);
        String card = intent.getStringExtra(RelayHomeWidgetProvider.EXTRA_CARD);
        intent.setAction(null);
        int account = RelayHome.accountOf(user, server);
        last = "tap card " + card + " account " + account;
        Log.i(TAG, "widget tapped: " + card + " (account " + account + ")");
        if (account < 0 || card == null) return true; // signed out or nothing chosen: Relay opens as it is
        pendingAccount = account;
        pendingCard = card;
        pendingUntil = SystemClock.elapsedRealtime() + WAIT_MS;
        poll();
        return true;
    }

    /** Logout: a tap waiting for the passcode for that account does not open anything. */
    static void forgetAccount(int account) {
        if (pendingAccount == account) pendingAccount = -1;
    }

    /** LaunchActivity.onResume (after the passcode, too): a waiting tap goes now. */
    public static void resumed() {
        if (pendingAccount >= 0) poll();
    }

    private static boolean blocked() {
        LaunchActivity a = LaunchActivity.instance;
        return a == null || a.isFinishing() || ApplicationLoader.mainInterfacePaused || SharedConfig.isWaitingForPasscodeEnter
                || SharedConfig.appLocked || LaunchActivity.getSafeLastFragment() == null;
    }

    private static void poll() {
        if (polling) return;
        polling = true;
        AndroidUtilities.runOnUIThread(() -> {
            polling = false;
            if (pendingAccount < 0) return;
            if (SystemClock.elapsedRealtime() > pendingUntil) {
                last = "gave up (passcode or no screen)";
                pendingAccount = -1;
                return;
            }
            if (blocked()) {
                poll();
                return;
            }
            int account = pendingAccount;
            String cardId = pendingCard;
            pendingAccount = -1;
            open(account, cardId);
        }, 250);
    }

    private static void open(int account, String cardId) {
        LaunchActivity activity = LaunchActivity.instance;
        if (activity == null) return;
        if (UserConfig.selectedAccount != account) {
            activity.switchToAccount(account, true);
        }
        RelayHome home = RelayHome.of(account);
        HomeCard card = home != null ? home.store.card(cardId) : null;
        String[] parts = HomeCard.splitId(cardId);
        if (parts == null) return;
        last = "open " + cardId + " link " + (card != null ? card.link.kind : "chat (card gone)");
        // A removed card still opens its bot's chat (the bot can make it again).
        RelayHubPanel.openLink(LaunchActivity.getSafeLastFragment(), account, parts[0], card != null ? card.link : null, UserConfig.selectedAccount != account ? 400 : 120);
    }

    // MARK: Add to Home Screen

    /** The chat button ({@code relay://home/add?bot=&slug=}): true when it was one (handled, whatever happened). */
    public static boolean handleLink(BaseFragment fragment, String url) {
        String[] bs = HomeWidgetRules.parseAdd(url);
        if (bs == null) return false;
        final int account = fragment != null ? fragment.getCurrentAccount() : UserConfig.selectedAccount;
        final RelayHome home = RelayHome.of(account);
        if (home == null || fragment == null) return true;
        HomeCard card = home.card(bs[0], bs[1]);
        if (card != null) {
            add(fragment, account, card);
            return true;
        }
        // Not in the stored list yet (the post came before the pull): pull once, then decide.
        home.onLane(() -> {
            home.pull("chat button");
            final HomeCard fresh = home.card(bs[0], bs[1]);
            AndroidUtilities.runOnUIThread(() -> {
                if (fragment.getParentActivity() == null) return;
                if (fresh != null) {
                    add(fragment, account, fresh);
                } else {
                    BulletinFactory.of(fragment).createSimpleBulletin(R.raw.error, RelayHomeStrings.current().gone()).show();
                }
            });
        });
        return true;
    }

    /**
     * «Add to Home Screen» for a card: the launcher's pin dialog with the card's medium preview (API 26+, when the
     * launcher can pin), the card arriving in the success callback; else the steps to add it by hand (the widget then
     * takes this pick as its first card, {@link RelayHomeWidgetConfig#pending}).
     */
    public static void add(BaseFragment fragment, int account, HomeCard card) {
        Activity activity = fragment != null ? fragment.getParentActivity() : null;
        RelaySession session = RelaySessionStore.get(account);
        if (activity == null || session == null || card == null) return;
        Context ctx = activity.getApplicationContext();
        RelayHomeWidgetConfig.setPending(ctx, session.userId, session.serverUrl, card.id, card.title);
        RelayHomeStrings s = RelayHomeStrings.current();
        boolean pinned = false;
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                AppWidgetManager m = AppWidgetManager.getInstance(ctx);
                if (m.isRequestPinAppWidgetSupported()) {
                    Intent cb = new Intent(ctx, RelayHomeWidgetProvider.class);
                    cb.setAction(RelayHomeWidgetProvider.ACTION_PINNED);
                    cb.putExtra(RelayHomeWidgetProvider.EXTRA_USER, session.userId);
                    cb.putExtra(RelayHomeWidgetProvider.EXTRA_SERVER, session.serverUrl);
                    cb.putExtra(RelayHomeWidgetProvider.EXTRA_CARD, card.id);
                    cb.putExtra(RelayHomeWidgetProvider.EXTRA_TITLE, card.title);
                    int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                    // One callback per card: two pins asked in a row keep their own cards.
                    PendingIntent success = PendingIntent.getBroadcast(ctx, (session.userId + "|" + card.id).hashCode(), cb, flags);
                    Bundle extras = new Bundle();
                    extras.putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW, preview(ctx, card));
                    pinned = m.requestPinAppWidget(new ComponentName(ctx, RelayHomeWidgetProvider.class), extras, success);
                }
            } catch (Throwable t) {
                Log.w(TAG, "pin: " + t);
            }
        }
        Log.i(TAG, "add " + card.id + ": " + (pinned ? "pin dialog" : "manual steps"));
        last = "add " + card.id + (pinned ? " pin" : " manual");
        if (!pinned) {
            AlertDialog.Builder b = new AlertDialog.Builder(activity);
            b.setTitle(s.manualTitle());
            b.setMessage(s.manualSteps(card.title));
            b.setPositiveButton(s.ok(), null);
            fragment.showDialog(b.create());
        }
    }

    /** The pin dialog's preview: the card's medium widget. */
    private static RemoteViews preview(Context ctx, HomeCard card) {
        RelayHomeWidgetViews.Model m = new RelayHomeWidgetViews.Model();
        m.state = HomeWidgetRules.State.CARD;
        m.card = card;
        m.now = System.currentTimeMillis();
        m.strings = RelayHomeStrings.current();
        // The pin request carries the views in one binder call (~512 KB at most): no bitmap in the preview.
        m.preview = true;
        return RelayHomeWidgetViews.build(ctx, m, HomeWidgetRules.Size.MEDIUM);
    }

    /** The pin's success: a note in Relay when it is in front. */
    static void notePinned(String cardId) {
        last = "pinned " + cardId;
        AndroidUtilities.runOnUIThread(() -> {
            try {
                if (!ApplicationLoader.mainInterfacePaused) BulletinFactory.global().createSimpleBulletin(R.raw.contact_check, RelayHomeStrings.current().placed()).show();
            } catch (Throwable ignore) {
            }
        });
    }
}
