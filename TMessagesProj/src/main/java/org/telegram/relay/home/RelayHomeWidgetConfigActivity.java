package org.telegram.relay.home;

import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.relay.account.RelaySession;
import org.telegram.relay.account.RelaySessionStore;
import org.telegram.ui.ExternalActionActivity;

/**
 * The widget's configuration (the launcher's picker without {@code configuration_optional}, and «Reconfigure» on a
 * placed widget): the person's home cards in a Telegram list ({@link RelayHomeWidgetsActivity}), after Relay's
 * passcode, as {@code ChatsWidgetConfigActivity} does for Telegram's chats widget. The chosen card is kept for the
 * widget id and the widget redrawn.
 */
public class RelayHomeWidgetConfigActivity extends ExternalActionActivity {
    private int widgetId = AppWidgetManager.INVALID_APPWIDGET_ID;

    @Override
    protected boolean handleIntent(Intent intent, boolean isNew, boolean restore, boolean fromPassword, int intentAccount, int state) {
        if (!checkPasscode(intent, isNew, restore, fromPassword, intentAccount, state)) {
            return false;
        }
        Bundle extras = intent.getExtras();
        if (extras != null) {
            widgetId = extras.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        }
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish();
            return true;
        }
        // Back cancels: a new widget is not placed, a placed one keeps its card.
        Intent cancel = new Intent();
        cancel.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId);
        setResult(RESULT_CANCELED, cancel);
        RelayHomeWidgetsActivity fragment = new RelayHomeWidgetsActivity((account, card) -> {
            RelaySession session = RelaySessionStore.get(account);
            if (session != null) {
                RelayHomeWidgetConfig.set(this, widgetId, session.userId, session.serverUrl, card.id, card.title);
                RelayHomeWidgetProvider.render(this, AppWidgetManager.getInstance(this), widgetId);
            }
            Intent result = new Intent();
            result.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId);
            setResult(RESULT_OK, result);
            finish();
        });
        if (AndroidUtilities.isTablet()) {
            if (layersActionBarLayout.getFragmentStack().isEmpty()) layersActionBarLayout.addFragmentToStack(fragment);
        } else {
            if (actionBarLayout.getFragmentStack().isEmpty()) actionBarLayout.addFragmentToStack(fragment);
        }
        if (!AndroidUtilities.isTablet()) backgroundTablet.setVisibility(View.GONE);
        actionBarLayout.showLastFragment();
        if (AndroidUtilities.isTablet()) layersActionBarLayout.showLastFragment();
        intent.setAction(null);
        return true;
    }
}
