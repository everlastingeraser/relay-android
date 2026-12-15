package org.telegram.relay.ui;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.view.View;

import org.relaychat.agent.control.AgentChats;
import org.telegram.messenger.R;
import org.telegram.relay.agent.RelayAgentSheet;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;
import java.util.List;

/**
 * Settings › Agent progress › Agent (docs/relay-agent-control.md, setting {@code relay.agent.bot}): which bot the agent
 * button and «Спросить» open — the person's bot DMs, newest first; «Automatic» is the bot of the latest agent work, else
 * the newest bot DM. The same choice the agent's {@code ui_settings_set relay.agent.bot} makes.
 */
public class RelayAgentSettingsActivity extends UniversalFragment {
    private static final int ID_AUTO = 1;
    private static final int ID_BOT_BASE = 100;

    private List<AgentChats.Chat> bots = new ArrayList<AgentChats.Chat>();
    private String chosen;
    private String current;

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);
        fragmentView = super.createView(context);
        listView.setSections();
        listView.setSectionsDrawBackground(true);
        reload();
        return fragmentView;
    }

    private void reload() {
        RelayAgentSheet.loadChoice(currentAccount, (list, chosenBot, currentBot) -> {
            bots = list;
            chosen = chosenBot;
            current = currentBot;
            if (listView != null) listView.adapter.update(true);
        });
    }

    @Override
    protected RecyclerListView getListViewForSimpleGlass() {
        return listView;
    }

    @Override
    public boolean isSupportEdgeToEdge() {
        return true;
    }

    @Override
    protected CharSequence getTitle() {
        return getString(R.string.RelayAgentPage);
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asHeader(getString(R.string.RelayAgentPageHeader)));
        items.add(UItem.asRadio(ID_AUTO, getString(R.string.RelayAgentAutomatic)).setChecked(chosen == null));
        for (int i = 0; i < bots.size(); i++) {
            AgentChats.Chat bot = bots.get(i);
            items.add(UItem.asRadio(ID_BOT_BASE + i, bot.title).setChecked(bot.botUserId.equals(chosen)));
        }
        String info = getString(R.string.RelayAgentPageInfo);
        if (chosen == null && current != null) {
            for (AgentChats.Chat bot : bots) {
                if (bot.botUserId.equals(current)) info = org.telegram.messenger.LocaleController.formatString(R.string.RelayAgentPageNow, bot.title) + "\n\n" + info;
            }
        }
        items.add(UItem.asShadow(info));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id == ID_AUTO) {
            RelayAgentSheet.choose(currentAccount, null);
        } else if (item.id >= ID_BOT_BASE && item.id < ID_BOT_BASE + bots.size()) {
            RelayAgentSheet.choose(currentAccount, bots.get(item.id - ID_BOT_BASE).botUserId);
        } else {
            return;
        }
        reload();
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }
}
