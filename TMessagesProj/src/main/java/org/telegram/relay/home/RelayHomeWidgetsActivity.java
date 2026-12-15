package org.telegram.relay.home;

import android.content.Context;
import android.view.View;

import org.relaychat.agent.home.HomeCard;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.relay.account.RelaySession;
import org.telegram.relay.account.RelaySessionStore;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextDetailCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;
import java.util.List;

/**
 * The person's home cards as a Telegram list (docs relay-home-widgets.md, review decision 13; iOS
 * {@code RelayHomeWidgetsListController}): each card with its visual, title and bot. Two uses:
 * <ul>
 *   <li>Settings › Home Screen Widgets (the selected account): a tap opens the action sheet «Add to Home Screen» /
 *       «Delete widget» (the person's DELETE on the server, every device);</li>
 *   <li>the widget's configuration ({@link RelayHomeWidgetConfigActivity}, every signed-in account): a tap chooses
 *       the card for that widget.</li>
 * </ul>
 */
public class RelayHomeWidgetsActivity extends UniversalFragment implements RelayHome.Listener {
    public interface PickDelegate {
        void picked(int account, HomeCard card);
    }

    private static final int ID_CARD_BASE = 1000;

    private final PickDelegate pick;
    private final List<Entry> entries = new ArrayList<>();

    private static final class Entry {
        final int account;
        final HomeCard card;

        Entry(int account, HomeCard card) {
            this.account = account;
            this.card = card;
        }
    }

    /** Settings › Home Screen Widgets. */
    public RelayHomeWidgetsActivity() {
        this(null);
    }

    /** The widget's configuration: {@code pick} hears the chosen card. */
    public RelayHomeWidgetsActivity(PickDelegate pick) {
        this.pick = pick;
    }

    /** The Settings row's title. */
    public static String title() {
        return RelayHomeStrings.current().listTitle();
    }

    @Override
    public boolean onFragmentCreate() {
        RelayHome.addListener(this);
        for (int a : accounts()) {
            RelayHome h = RelayHome.of(a);
            if (h != null) h.pullSoon("list");
        }
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        RelayHome.removeListener(this);
        super.onFragmentDestroy();
    }

    @Override
    public void homeChanged(int account) {
        if (listView != null && listView.adapter != null) listView.adapter.update(true);
    }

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
        return fragmentView;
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
        RelayHomeStrings s = RelayHomeStrings.current();
        return pick != null ? s.pickTitle() : s.listTitle();
    }

    private List<Integer> accounts() {
        List<Integer> out = new ArrayList<>();
        if (pick == null) {
            out.add(currentAccount);
            return out;
        }
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (RelaySessionStore.get(a) != null) out.add(a);
        }
        return out;
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        RelayHomeStrings s = RelayHomeStrings.current();
        entries.clear();
        List<Integer> accounts = accounts();
        for (int a : accounts) {
            RelayHome h = RelayHome.of(a);
            if (h == null) continue;
            for (HomeCard c : h.store.cards()) entries.add(new Entry(a, c));
        }
        if (entries.isEmpty()) {
            items.add(UItem.asShadow(s.emptyList()));
            return;
        }
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            TextDetailCell cell = new TextDetailCell(getContext());
            cell.setBackground(Theme.getSelectorDrawable(false));
            String icon = e.card.content().icon;
            String line = e.card.content().line();
            String sub = e.card.botName() + (line.isEmpty() ? "" : " · " + line);
            if (accounts.size() > 1) {
                RelaySession session = RelaySessionStore.get(e.account);
                if (session != null) sub += " · " + org.telegram.relay.auth.RelayAuth.displayHost(session.serverUrl);
            }
            cell.setTextAndValue((icon != null ? icon + "  " : "") + e.card.title, sub, i < entries.size() - 1);
            cell.setTag("relay-home-card-" + e.card.id);
            items.add(UItem.asCustom(ID_CARD_BASE + i, cell));
        }
        items.add(UItem.asShadow(pick != null ? null : s.listFooter()));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        int index = item.id - ID_CARD_BASE;
        if (index < 0 || index >= entries.size()) return;
        Entry e = entries.get(index);
        if (pick != null) {
            pick.picked(e.account, e.card);
            return;
        }
        showSheet(e);
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }

    /** The card's action sheet: Add to Home Screen, Delete widget (red). */
    private void showSheet(final Entry e) {
        if (getParentActivity() == null) return;
        final RelayHomeStrings s = RelayHomeStrings.current();
        BottomSheet.Builder b = new BottomSheet.Builder(getParentActivity());
        b.setTitle(e.card.title);
        b.setItems(new CharSequence[]{s.addToHome(), s.deleteWidget()}, new int[]{R.drawable.msg_addbot, R.drawable.msg_delete}, (dialog, which) -> {
            if (which == 0) {
                RelayHomeUi.add(this, e.account, e.card);
            } else {
                delete(e);
            }
        });
        BottomSheet sheet = b.create();
        showDialog(sheet);
        sheet.setItemColor(1, Theme.getColor(Theme.key_text_RedRegular), Theme.getColor(Theme.key_text_RedRegular));
    }

    private void delete(final Entry e) {
        final RelayHome h = RelayHome.of(e.account);
        if (h == null) return;
        final RelayHomeStrings s = RelayHomeStrings.current();
        h.onLane(() -> {
            final boolean ok = h.store.remove(e.card.id);
            AndroidUtilities.runOnUIThread(() -> {
                if (getParentActivity() == null) return;
                BulletinFactory.of(this).createSimpleBulletin(ok ? R.raw.ic_delete : R.raw.error, ok ? s.deleted() : s.deleteFailed()).show();
            });
        });
    }
}
