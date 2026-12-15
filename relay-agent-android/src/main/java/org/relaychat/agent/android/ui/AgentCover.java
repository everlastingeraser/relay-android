package org.relaychat.agent.android.ui;

import android.annotation.SuppressLint;
import android.content.Context;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * Over the web content while a command acts on the page (iOS RelayAgentBrowserCover): transparent, it swallows the
 * person's touches so they cannot race the agent. A <b>tap</b> on it pauses the agent (docs/relay-browser-v2.md, D4:
 * the person takes the page over); a pan, a scroll or a pinch does nothing. The browser's header and the dock are not
 * under it. The agent's own native taps go to the WebView directly, never through it.
 */
public final class AgentCover extends View {
    public interface Listener {
        /** Every touch that starts on it (counted for the debug state). */
        void onTouched();

        /** A tap (the finger did not move): the person wants the page. */
        default void onTapped() {
        }
    }

    private final Listener listener;
    private final GestureDetector taps;
    private int touches;

    public AgentCover(Context context, String botName, Listener listener) {
        this(context, botName, null, listener);
    }

    /** {@code label}: what TalkBack says («Виталик работает на этой странице. Коснитесь страницы, чтобы взять управление.»). */
    public AgentCover(Context context, String botName, String label, final Listener listener) {
        super(context);
        this.listener = listener;
        setBackgroundColor(0);
        setClickable(true);
        setFocusable(false);
        setContentDescription(label != null ? label : botName + " is working on this page. Touch the page to take over.");
        taps = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onSingleTapUp(MotionEvent e) {
                if (listener != null) listener.onTapped();
                return true;
            }
        });
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            touches++;
            if (listener != null) listener.onTouched();
        }
        taps.onTouchEvent(event);
        return true;
    }

    /** TalkBack's double-tap: as a tap (the pause). */
    @Override
    public boolean performClick() {
        super.performClick();
        if (listener != null) listener.onTapped();
        return true;
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
    }

    /** Touches it swallowed (debug state). */
    public int touches() {
        return touches;
    }

    /** The test hook (the debug remote): as if the person tapped. */
    public void simulateTap() {
        if (listener != null) listener.onTapped();
    }
}
