package org.telegram.relay.hub;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;

import org.telegram.messenger.R;
import org.telegram.messenger.LocaleController;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;

import java.util.ArrayList;
import java.util.List;

/**
 * The chat list's Hub hint (docs relay-nav-activity-hub.md §5.1): the title itself opens the Hub panel, and a dot after
 * it says a widget changed since the Hub was last opened (the person's {@code rev} &gt; the seen one). rc-2, the owner:
 * no bot avatars left of the title («useless there»); the title stays where Telegram puts it (no gap) and this view lies
 * over its text (and the needs-you label under it). Hidden without widgets or without the server's {@code hub} feature.
 */
@SuppressLint("ViewConstructor")
public class RelayHubHint extends View implements RelayHub.Listener {
    /** The room after the title's text for the unseen dot. */
    private static final int DOT_ROOM_DP = 14;

    private final BaseFragment fragment;
    private final ActionBar actionBar;
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int count;
    private boolean unseen;
    private List<String> shownBots = new ArrayList<>();
    /** The short label of a needs-you tile (priority 90 or more; relevance §2.6): the title's subtitle (as iOS). */
    private String label;
    private final android.text.TextPaint labelPaint = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
    private static final int LABEL_MAX_DP = 220;
    private String shownSubtitle;

    private RelayHubHint(Context context, BaseFragment fragment, ActionBar actionBar) {
        super(context);
        this.fragment = fragment;
        this.actionBar = actionBar;
        setOnClickListener(v -> RelayHub.show(fragment, "hint"));
        setVisibility(GONE);
        labelPaint.setTextSize(dp(13));
        labelPaint.setTypeface(org.telegram.messenger.AndroidUtilities.bold());
    }

    public String label() {
        return label;
    }

    /** Adds the hint to the chat list's action bar (Relay, the main chat list only). */
    public static RelayHubHint install(BaseFragment fragment, ActionBar actionBar) {
        RelayHubHint hint = new RelayHubHint(actionBar.getContext(), fragment, actionBar);
        actionBar.addView(hint, new FrameLayout.LayoutParams(dp(48), ActionBar.getCurrentActionBarHeight(), Gravity.LEFT | Gravity.BOTTOM));
        hint.update();
        return hint;
    }

    public List<String> shownBots() {
        return shownBots;
    }

    public boolean unseen() {
        return unseen;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        RelayHub.addListener(this);
        update();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        RelayHub.removeListener(this);
    }

    @Override
    public void hubChanged(int account) {
        if (account == fragment.getCurrentAccount()) update();
    }

    void update() {
        int account = fragment.getCurrentAccount();
        boolean show = RelayHub.available(account) && !actionBar.isActionModeShowed() && !actionBar.isSearchFieldVisible();
        List<String> bots = show ? RelayHub.hintBots(account) : new ArrayList<>();
        shownBots = bots;
        count = Math.min(3, bots.size());
        unseen = show && RelayHub.hasUnseen(account);
        String l = show ? RelayHub.hintLabel(account) : null;
        label = l != null && !l.isEmpty() ? android.text.TextUtils.ellipsize(l, labelPaint, dp(LABEL_MAX_DP), android.text.TextUtils.TruncateAt.END).toString() : null;
        boolean visible = show && count > 0;
        if (!visible) label = null;
        // The label goes under the title (as iOS), in the accent: the action bar's subtitle, moved right with the title.
        if (!android.text.TextUtils.equals(label, shownSubtitle)) {
            shownSubtitle = label;
            if (label != null) actionBar.setSubtitleColor(Theme.getColor(Theme.key_featuredStickers_addButton));
            actionBar.setSubtitle(label);
        }
        resize();
        setVisibility(visible ? VISIBLE : GONE);
        setContentDescription(visible ? LocaleController.getString(R.string.RelayHubTitle) + ", " + LocaleController.formatPluralString("RelayHubBots", count)
                + (unseen ? ", " + LocaleController.getString(R.string.RelayHubNewA11y) : "") + (label != null ? ", " + label : "") : null);
        requestLayout();
        invalidate();
        placeTitle();
    }

    /** The touch area: the title's text with the dot's room, and the label under it (a tap on either opens the Hub). */
    private void resize() {
        android.view.ViewGroup.LayoutParams lp = getLayoutParams();
        org.telegram.ui.ActionBar.SimpleTextView title = visibleTitle();
        if (lp == null || title == null) return;
        int textEnd = Math.round(lineWidth(title));
        if (isAttachedToWindow()) {
            // The title may sit in a container of the action bar, a little right of this view.
            int[] at = new int[2], self = new int[2];
            title.getLocationInWindow(at);
            getLocationInWindow(self);
            textEnd += Math.max(0, at[0] - self[0]);
        }
        int w = Math.max(dp(48), Math.max(textEnd + dp(DOT_ROOM_DP), label != null ? Math.round(labelPaint.measureText(label)) + dp(8) : 0));
        if (lp.width != w) {
            lp.width = w;
            setLayoutParams(lp);
        }
    }

    /** Over the title's text: the title stays where it is (no avatars move it any more). */
    private void placeTitle() {
        View title = actionBar.getTitleTextView();
        if (title == null) return;
        title.setTranslationX(0);
        View sub = actionBar.getSubtitleTextView();
        if (sub != null) sub.setTranslationX(0);
        setTranslationX(title.getLeft());
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        placeTitle();
        resize();
    }

    /** The title Telegram shows now: its action bar cross-fades a changed title ("Connecting…" → "Relay") between two views. */
    private org.telegram.ui.ActionBar.SimpleTextView visibleTitle() {
        org.telegram.ui.ActionBar.SimpleTextView t = actionBar.getTitleTextView();
        org.telegram.ui.ActionBar.SimpleTextView t2 = actionBar.getTitleTextView2();
        if (t2 != null && t2.getVisibility() == VISIBLE && (t == null || t2.getAlpha() > t.getAlpha())) return t2;
        return t;
    }

    private static float lineWidth(org.telegram.ui.ActionBar.SimpleTextView t) {
        // The text's own width (getTextWidth() also counts the title's emoji-status drawable).
        return t.getLayout() != null && t.getLayout().getLineCount() > 0 ? t.getLayout().getLineWidth(0) : t.getTextWidth();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        org.telegram.ui.ActionBar.SimpleTextView t = visibleTitle();
        if (!unseen || count <= 0 || t == null) return;
        if (t.getAlpha() < 0.99f) postInvalidateOnAnimation(); // follow the title's cross-fade to its place
        // After the title's text, on its middle line, in the unread counter's colour (window coordinates: the title
        // sits in the action bar's title container).
        int[] at = new int[2], self = new int[2];
        t.getLocationInWindow(at);
        getLocationInWindow(self);
        float x = at[0] - self[0] + lineWidth(t) + dp(7);
        float cy = at[1] - self[1] + t.getHeight() / 2f;
        dot.setColor(Theme.getColor(Theme.key_chats_unreadCounter));
        canvas.drawCircle(x, cy, dp(4), dot);
    }
}
