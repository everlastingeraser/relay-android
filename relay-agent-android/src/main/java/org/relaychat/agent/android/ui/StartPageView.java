package org.relaychat.agent.android.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.relaychat.agent.browserkit.AgentStrings;
import org.relaychat.agent.browserkit.StartPageModel;

/**
 * The browser's start page (docs/relay-browser-v2.md, 1.7; iOS {@code RelayStartPageView}), over a blank page of a
 * browser opened as the Browser tile or from the drawer, never over an agent's page: «Сейчас идёт» (live agent tasks,
 * «Открыть» shows the page), «Избранное» (letter tiles, 4 columns; touch and hold: «Убрать из избранного»), «Недавние»
 * (the person's own visits, one per site). Empty sections are hidden; with nothing at all one line says what to do.
 * No keyboard: the address bar stays at the top until the person taps it. Telegram-free: the host passes a theme.
 */
public final class StartPageView extends FrameLayout {
    public interface Listener {
        void openUrl(String url);

        /** «Открыть» on a live task: its page is shown. */
        void openTask(String id);

        void removeFavorite(String url);
    }

    /** Tile colours (the host's site hashes into them). */
    private static final int[] TILES = {0xFF7B61FF, 0xFF34C759, 0xFFFF9F0A, 0xFF0A84FF, 0xFFFF375F, 0xFF5AC8FA, 0xFFAF52DE, 0xFF8E8E93};

    private final SheetTheme theme;
    private final Listener listener;
    private final LinearLayout column;
    private String signature = "";
    private String debug = "";

    public StartPageView(Context context, SheetTheme theme, Listener listener) {
        super(context);
        this.theme = theme;
        this.listener = listener;
        setBackgroundColor(theme.card);
        setClickable(true);
        setContentDescription("relay-browser-start-page");
        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        column.setPadding(pad, dp(12), pad, dp(24));
        scroll.addView(column, new ScrollView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    private int dp(float v) {
        return SheetTheme.dp(getContext(), v);
    }

    /** Rebuilds the sections when the model (or the language) changed; true when it did. */
    public boolean update(StartPageModel model, AgentStrings strings) {
        String sig = strings.language.code + "\n" + model.signature();
        if (sig.equals(signature)) return false;
        signature = sig;
        column.removeAllViews();
        StringBuilder d = new StringBuilder();
        if (!model.live.isEmpty()) {
            header(strings.happeningNow());
            d.append(strings.happeningNow()).append(':');
            HorizontalScrollView strip = new HorizontalScrollView(getContext());
            strip.setHorizontalScrollBarEnabled(false);
            LinearLayout row = new LinearLayout(getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (StartPageModel.LiveTask t : model.live) {
                row.addView(taskCard(t, strings));
                d.append(" [").append(t.bot).append(t.title.isEmpty() ? "" : " · " + t.title).append(" · ").append(stateText(t.state, strings)).append(']');
            }
            strip.addView(row);
            column.addView(strip, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            d.append('\n');
        }
        if (!model.favorites.isEmpty()) {
            header(strings.favorites());
            d.append(strings.favorites()).append(':');
            LinearLayout grid = new LinearLayout(getContext());
            grid.setOrientation(LinearLayout.VERTICAL);
            LinearLayout line = null;
            for (int i = 0; i < model.favorites.size(); i++) {
                if (i % 4 == 0) {
                    line = new LinearLayout(getContext());
                    line.setOrientation(LinearLayout.HORIZONTAL);
                    grid.addView(line, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
                }
                StartPageModel.Site site = model.favorites.get(i);
                line.addView(tile(site, strings), new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
                d.append(" [").append(site.shortName()).append(']');
            }
            if (line != null) {
                for (int i = model.favorites.size() % 4; i > 0 && i < 4; i++) {
                    line.addView(new View(getContext()), new LinearLayout.LayoutParams(0, 1, 1f));
                }
            }
            column.addView(grid, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            d.append('\n');
        }
        if (!model.recent.isEmpty()) {
            header(strings.recent());
            d.append(strings.recent()).append(':');
            for (StartPageModel.Site site : model.recent) {
                column.addView(recentRow(site));
                d.append(" [").append(site.host).append(']');
            }
            d.append('\n');
        }
        if (model.isEmpty()) {
            TextView empty = new TextView(getContext());
            empty.setText(strings.startEmpty());
            empty.setTextColor(theme.secondaryText);
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(12), dp(48), dp(12), dp(12));
            column.addView(empty, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            d.append(strings.startEmpty());
        }
        debug = d.toString().trim();
        return true;
    }

    /** What the start page shows, as text (debug state). */
    public String debugText() {
        return debug;
    }

    private void header(String text) {
        TextView h = new TextView(getContext());
        h.setText(text);
        h.setTextColor(theme.primaryText);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        h.setPadding(0, dp(18), 0, dp(10));
        column.addView(h, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    private static String stateText(String state, AgentStrings s) {
        switch (state) {
            case StartPageModel.LiveTask.NEEDS_YOU: return s.needsYou();
            case StartPageModel.LiveTask.PERSON_HAS_PAGE: return s.stateYouHavePage();
            case StartPageModel.LiveTask.WORKING: return s.stateWorking();
            default: return s.stateWaiting();
        }
    }

    private View taskCard(final StartPageModel.LiveTask t, AgentStrings strings) {
        boolean needs = StartPageModel.LiveTask.NEEDS_YOU.equals(t.state);
        LinearLayout card = new LinearLayout(getContext());
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(SheetTheme.blend(theme.card, theme.primaryText, 0.06f));
        bg.setStroke(dp(needs ? 1.5f : 0.5f), needs ? AgentBar.ATTENTION : theme.separator);
        card.setBackground(bg);
        TextView who = line(t.bot + (t.title.isEmpty() ? "" : " · " + t.title), 15, true, theme.primaryText, 1);
        TextView state = line(stateText(t.state, strings) + (t.site.isEmpty() ? "" : " · " + t.site), 13, needs, needs ? AgentBar.ATTENTION : theme.secondaryText, 1);
        TextView what = line(t.line, 13, false, theme.secondaryText, 2);
        card.addView(who);
        card.addView(state);
        if (!t.line.isEmpty()) card.addView(what);
        TextView open = new TextView(getContext());
        open.setText(strings.open());
        open.setTextColor(0xFFFFFFFF);
        open.setTypeface(Typeface.DEFAULT_BOLD);
        open.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        open.setGravity(Gravity.CENTER);
        GradientDrawable obg = new GradientDrawable();
        obg.setCornerRadius(dp(15));
        obg.setColor(needs ? AgentBar.ATTENTION : AgentBar.ACCENT);
        open.setBackground(obg);
        open.setPadding(dp(14), 0, dp(14), 0);
        open.setClickable(true);
        open.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                listener.openTask(t.id);
            }
        });
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(30));
        olp.topMargin = dp(10);
        card.addView(open, olp);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(240), LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(10);
        card.setLayoutParams(lp);
        return card;
    }

    private TextView line(String text, float sp, boolean bold, int color, int lines) {
        TextView t = new TextView(getContext());
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setMaxLines(lines);
        if (lines == 1) t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    private TextView letter(StartPageModel.Site site, int size) {
        TextView l = new TextView(getContext());
        l.setText(site.letter());
        l.setTextColor(0xFFFFFFFF);
        l.setTypeface(Typeface.DEFAULT_BOLD);
        l.setTextSize(TypedValue.COMPLEX_UNIT_SP, size > 48 ? 22 : 16);
        l.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(size > 48 ? 16 : 10));
        bg.setColor(TILES[site.colorIndex(TILES.length)]);
        l.setBackground(bg);
        return l;
    }

    private View tile(final StartPageModel.Site site, final AgentStrings strings) {
        LinearLayout box = new LinearLayout(getContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(0, dp(4), 0, dp(10));
        box.addView(letter(site, 56), new LinearLayout.LayoutParams(dp(56), dp(56)));
        TextView name = line(site.shortName(), 12, false, theme.primaryText, 1);
        name.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        nlp.topMargin = dp(6);
        box.addView(name, nlp);
        box.setClickable(true);
        box.setContentDescription(site.shortName());
        box.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                listener.openUrl(site.url);
            }
        });
        box.setOnLongClickListener(new OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                HoldMenu.show(v, theme, strings.removeFromFavorites(), true, new Runnable() {
                    @Override
                    public void run() {
                        listener.removeFavorite(site.url);
                    }
                });
                return true;
            }
        });
        return box;
    }

    private View recentRow(final StartPageModel.Site site) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, dp(8));
        row.addView(letter(site, 36), new LinearLayout.LayoutParams(dp(36), dp(36)));
        LinearLayout texts = new LinearLayout(getContext());
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(line(site.title.isEmpty() ? site.host : site.title, 15, false, theme.primaryText, 1));
        texts.addView(line(site.host, 13, false, theme.secondaryText, 1));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(12);
        row.addView(texts, tlp);
        row.setClickable(true);
        row.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                listener.openUrl(site.url);
            }
        });
        return row;
    }
}
