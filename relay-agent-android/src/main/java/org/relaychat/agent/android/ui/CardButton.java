package org.relaychat.agent.android.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;

/** The cards' rounded button (the code card, the question card, the request card, the stopped page). */
public final class CardButton {
    private CardButton() {
    }

    /** {@code filled}: the accent background and white bold text; else a tinted background and accent text. */
    public static TextView make(Context context, SheetTheme theme, String text, boolean filled, View.OnClickListener click) {
        TextView b = new TextView(context);
        b.setText(text);
        b.setGravity(Gravity.CENTER);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        b.setTypeface(filled ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        b.setMaxLines(2);
        int h = SheetTheme.dp(context, 12);
        b.setPadding(h, 0, h, 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(SheetTheme.dp(context, 12));
        if (filled) {
            bg.setColor(theme.accent);
            b.setTextColor(0xFFFFFFFF);
        } else {
            bg.setColor(SheetTheme.blend(theme.card, theme.primaryText, 0.06f));
            b.setTextColor(theme.accent);
        }
        b.setBackground(bg);
        b.setContentDescription(text);
        b.setClickable(true);
        b.setOnClickListener(click);
        return b;
    }
}
