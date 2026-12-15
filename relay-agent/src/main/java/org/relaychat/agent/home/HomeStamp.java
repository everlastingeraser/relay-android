package org.relaychat.agent.home;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The widget's footer (docs relay-home-widgets.md D5; iOS {@code RelayHomeStamp}): the data's own time in Telegram's
 * widget wording («Обновлено в 14:05» / «Updated at 14:05» today, «Обновлено 12.12.26» / «Updated 12.12.26» before),
 * and whether it is stale (past {@code stale_after}). Never the render time. Pure.
 */
public final class HomeStamp {
    /** How times and dates are written (Android: the system's 12/24-hour setting). */
    public interface Formats {
        String time(long ms);

        String date(long ms);
    }

    /** «14:05» and «12.12.26» in {@code tz}. */
    public static Formats simple(final TimeZone tz) {
        return new Formats() {
            @Override
            public String time(long ms) {
                SimpleDateFormat f = new SimpleDateFormat("HH:mm", Locale.US);
                f.setTimeZone(tz);
                return f.format(new Date(ms));
            }

            @Override
            public String date(long ms) {
                SimpleDateFormat f = new SimpleDateFormat("dd.MM.yy", Locale.US);
                f.setTimeZone(tz);
                return f.format(new Date(ms));
            }
        };
    }

    public final String text;
    public final boolean stale;

    HomeStamp(String text, boolean stale) {
        this.text = text;
        this.stale = stale;
    }

    /** The stamp of data from {@code dataTime} (ms; 0: never, no stamp → null), stale after {@code staleAfterSec} (0: never). */
    public static HomeStamp make(long dataTime, long staleAfterSec, long now, boolean russian, TimeZone tz, Formats formats) {
        if (dataTime <= 0) return null;
        String text;
        if (sameDay(dataTime, now, tz)) {
            String t = formats.time(dataTime);
            text = russian ? "Обновлено в " + t : "Updated at " + t;
        } else {
            String d = formats.date(dataTime);
            text = russian ? "Обновлено " + d : "Updated " + d;
        }
        boolean stale = staleAfterSec > 0 && now - dataTime > staleAfterSec * 1000L;
        return new HomeStamp(text, stale);
    }

    /** When the stamp changes on its own (the next midnight while it says «today», the stale moment), or 0. */
    public static long nextChange(long dataTime, long staleAfterSec, long now, TimeZone tz) {
        if (dataTime <= 0) return 0;
        long next = 0;
        if (sameDay(dataTime, now, tz)) {
            Calendar c = Calendar.getInstance(tz);
            c.setTimeInMillis(now);
            c.set(Calendar.HOUR_OF_DAY, 0);
            c.set(Calendar.MINUTE, 0);
            c.set(Calendar.SECOND, 0);
            c.set(Calendar.MILLISECOND, 0);
            c.add(Calendar.DAY_OF_MONTH, 1);
            next = c.getTimeInMillis();
        }
        if (staleAfterSec > 0) {
            long staleAt = dataTime + staleAfterSec * 1000L;
            if (staleAt > now && (next == 0 || staleAt < next)) next = staleAt;
        }
        return next;
    }

    static boolean sameDay(long a, long b, TimeZone tz) {
        Calendar ca = Calendar.getInstance(tz);
        ca.setTimeInMillis(a);
        Calendar cb = Calendar.getInstance(tz);
        cb.setTimeInMillis(b);
        return ca.get(Calendar.YEAR) == cb.get(Calendar.YEAR) && ca.get(Calendar.DAY_OF_YEAR) == cb.get(Calendar.DAY_OF_YEAR);
    }
}
