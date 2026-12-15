package org.relaychat.agent.home;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import org.relaychat.agent.apps.Util;
import org.relaychat.agent.hub.HubTemplate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a Home Screen widget draws for a home card, from its template and fields (docs relay-home-widgets.md D2; iOS
 * {@code RelayHomeContent}). Pure and tolerant: values of the wrong type read as absent, lists longer than the server
 * allows are cut. {@link #line()} is the one-line text the shared vectors ({@code home-vectors.json}) pin for every case
 * the server accepts. The fields are public and never changed after {@link #make}.
 *
 * <p>Templates (v1): {@code stat}, {@code progress}, {@code list} (≤ 8 rows), {@code note} (≤ 600 characters, {@code when}),
 * {@code scoreboard} (two sides); {@code snapshot} is a picture (not drawn on Android in v1); anything else is the
 * title alone.
 */
public final class HomeContent {
    public enum Tone {
        NEUTRAL, OK, WARN, BAD, INFO;

        /** The tone named exactly as the server writes it; null when absent or unknown. */
        public static Tone orNull(String s) {
            if (s == null) return null;
            switch (s) {
                case "neutral":
                    return NEUTRAL;
                case "ok":
                    return OK;
                case "warn":
                    return WARN;
                case "bad":
                    return BAD;
                case "info":
                    return INFO;
                default:
                    return null;
            }
        }

        public static Tone of(String s) {
            Tone t = orNull(s);
            return t != null ? t : NEUTRAL;
        }
    }

    public enum Kind {
        /** The title alone (unknown template, or nothing to show). */
        TITLE_ONLY,
        STAT,
        PROGRESS,
        LIST,
        NOTE,
        SCOREBOARD,
        /** {@code snapshot}: an Apps widget's picture (iOS P2b; not drawn on Android in v1). */
        PICTURE
    }

    public static final class Row {
        public final String label;
        /** Null when none. */
        public final String value;
        /** {@link Tone#OK}, {@link Tone#WARN}, {@link Tone#BAD}, {@link Tone#INFO}; null: none. */
        public final Tone state;

        Row(String label, String value, Tone state) {
            this.label = label;
            this.value = value;
            this.state = state;
        }
    }

    public static final class Side {
        public final String name;
        public final int score;

        Side(String name, int score) {
            this.name = name;
            this.score = score;
        }
    }

    public static final int MAX_STEPS = 6;
    public static final int MAX_HOME_ROWS = 8;
    public static final int MAX_SPARK = 12;
    public static final int MAX_NOTE_CHARS = 600;
    static final Set<String> TIGHT_UNITS = new HashSet<String>(Arrays.asList("%", "‰", "°", "°C", "°F", "°С"));

    public String title;
    public Tone tone = Tone.NEUTRAL;
    /** The visual's emoji ({@code visual: {icon}}), or null. */
    public String icon;
    /** The visual's chart kind ({@code visual: {chart: spark|bars|ring}}), or null. */
    public String chartVisual;
    public Kind kind = Kind.TITLE_ONLY;

    // stat
    public String value;
    public String unit;
    /** No space between the value and the unit («42%»). */
    public boolean tight;
    public String caption;
    public String delta;
    public String trend;
    public double[] spark = new double[0];

    // progress
    public List<String> steps = Collections.emptyList();
    /** The current step's index, or null. */
    public Integer current;
    /** 0…100, or null. */
    public Double percent;
    public String eta;

    // list
    public List<Row> rows = Collections.emptyList();

    // note
    public List<String> lines = Collections.emptyList();
    /** The note's moment (ms since 1970), or null. */
    public Long whenMs;

    // scoreboard
    public List<Side> sides = Collections.emptyList();
    /** 0 or 1, or null. */
    public Integer serving;
    /** What ± adds (1…100). */
    public int step = 1;

    private HomeContent() {
    }

    /** The content of a card: {@code widgetTitle} is the card's own title, {@code fields.title} wins over it. */
    public static HomeContent make(String widgetTitle, String template, JsonObject fields, JsonElement visual) {
        JsonObject o = fields != null ? fields : new JsonObject();
        HomeContent c = new HomeContent();
        String t = text(o.get("title"));
        c.title = t != null ? t : (widgetTitle != null ? widgetTitle : "");
        c.tone = Tone.of(text(o.get("tone")));
        readVisual(c, visual);
        if (template == null) {
            return c;
        }
        switch (template) {
            case "stat": {
                String value = text(o.get("value"));
                if (value == null) return c;
                c.kind = Kind.STAT;
                c.value = value;
                c.unit = text(o.get("unit"));
                c.tight = c.unit != null && TIGHT_UNITS.contains(c.unit);
                c.caption = text(o.get("caption"));
                c.delta = text(o.get("delta"));
                c.trend = text(o.get("trend"));
                c.spark = numbers(o.get("spark"), MAX_SPARK);
                return c;
            }
            case "progress": {
                List<String> steps = new ArrayList<String>();
                JsonElement raw = o.get("steps");
                if (raw != null && raw.isJsonArray()) {
                    for (JsonElement e : raw.getAsJsonArray()) {
                        String s = text(e);
                        if (s != null && steps.size() < MAX_STEPS) steps.add(s);
                    }
                }
                Integer current = null;
                Double n = number(o.get("current"));
                if (!steps.isEmpty() && n != null) {
                    current = (int) Math.min(steps.size() - 1, Math.max(0.0, Math.floor(n)));
                }
                Double percent = null;
                Double p = number(o.get("percent"));
                if (p != null) {
                    percent = Math.min(100.0, Math.max(0.0, p));
                } else if (steps.size() > 1 && current != null) {
                    percent = current * 100.0 / (steps.size() - 1);
                } else if (steps.size() == 1 && current != null) {
                    percent = 100.0; // a single step is the whole way (home-vectors.json)
                }
                String eta = text(o.get("eta"));
                if (steps.isEmpty() && percent == null && eta == null) return c;
                c.kind = Kind.PROGRESS;
                c.steps = steps;
                c.current = current;
                c.percent = percent;
                c.eta = eta;
                c.caption = text(o.get("caption"));
                return c;
            }
            case "list": {
                List<Row> rows = new ArrayList<Row>();
                JsonElement raw = o.get("rows");
                if (raw != null && raw.isJsonArray()) {
                    for (JsonElement e : raw.getAsJsonArray()) {
                        if (rows.size() >= MAX_HOME_ROWS) break;
                        if (!e.isJsonObject()) continue;
                        JsonObject r = e.getAsJsonObject();
                        String label = text(r.get("label"));
                        if (label == null) continue;
                        Tone state = Tone.orNull(text(r.get("state")));
                        rows.add(new Row(label, text(r.get("value")), state == Tone.NEUTRAL ? null : state));
                    }
                }
                if (rows.isEmpty()) return c;
                c.kind = Kind.LIST;
                c.rows = rows;
                return c;
            }
            case "note": {
                JsonElement raw = o.get("text");
                String text = raw != null && raw.isJsonPrimitive() && raw.getAsJsonPrimitive().isString() ? raw.getAsString() : "";
                String clipped = Util.prefix(text, MAX_NOTE_CHARS);
                List<String> lines = new ArrayList<String>();
                for (String line : clipped.split("\n", -1)) lines.add(trimSpaces(line));
                int start = 0;
                while (start < lines.size() && lines.get(start).isEmpty()) start++;
                int end = lines.size();
                while (end > start && lines.get(end - 1).isEmpty()) end--;
                lines = new ArrayList<String>(lines.subList(start, end));
                Long when = date(o.get("when"));
                if (lines.isEmpty() && when == null) return c;
                c.kind = Kind.NOTE;
                c.lines = lines;
                c.whenMs = when;
                c.caption = text(o.get("caption"));
                return c;
            }
            case "scoreboard": {
                List<Side> sides = new ArrayList<Side>();
                JsonElement raw = o.get("sides");
                if (raw != null && raw.isJsonArray()) {
                    JsonArray a = raw.getAsJsonArray();
                    for (int i = 0; i < a.size() && i < 2; i++) {
                        JsonElement e = a.get(i);
                        if (!e.isJsonObject()) continue;
                        JsonObject s = e.getAsJsonObject();
                        String name = text(s.get("name"));
                        Double score = number(s.get("score"));
                        sides.add(new Side(name != null ? name : "", score != null ? (int) Math.max(0.0, Math.min(9999.0, Math.floor(score))) : 0));
                    }
                }
                if (sides.size() != 2) return c;
                c.kind = Kind.SCOREBOARD;
                c.sides = sides;
                c.caption = text(o.get("caption"));
                Double serving = number(o.get("serving"));
                if (serving != null && (serving == 0.0 || serving == 1.0)) c.serving = serving.intValue();
                Double step = number(o.get("step"));
                c.step = step != null ? (int) Math.max(1.0, Math.min(100.0, Math.floor(step))) : 1;
                return c;
            }
            case "snapshot":
                c.kind = Kind.PICTURE;
                return c;
            default:
                return c;
        }
    }

    // MARK: Lines

    /**
     * The value line the way the Hub's card writes it («42%», «В пути · 67%», «Молоко +5», «Мы 7 : 5 Они»): the
     * shared vectors' {@code line}. Empty for the title alone.
     */
    public String line() {
        switch (kind) {
            case STAT:
                if (unit != null) return tight ? value + unit : value + " " + unit;
                if (caption != null) return value + " " + caption;
                return value;
            case PROGRESS: {
                StringBuilder b = new StringBuilder();
                if (current != null) b.append(steps.get(current));
                if (percent != null) {
                    if (b.length() > 0) b.append(" · ");
                    b.append(percentText());
                }
                if (b.length() == 0 && eta != null) b.append(eta);
                return b.toString();
            }
            case LIST: {
                Row first = rows.get(0);
                String line = first.value != null ? first.label + " · " + first.value : first.label;
                if (rows.size() > 1) line += " +" + (rows.size() - 1);
                return line;
            }
            case NOTE:
                for (String l : lines) {
                    if (!l.isEmpty()) return l;
                }
                return "";
            case SCOREBOARD:
                return (sides.get(0).name + " " + sides.get(0).score + " : " + sides.get(1).score + " " + sides.get(1).name).trim();
            default:
                return "";
        }
    }

    /** The percent as text («67%», rounded half up), or null. */
    public String percentText() {
        return percent != null ? Math.round(percent) + "%" : null;
    }

    /** The progress bar's or a percent stat's fraction 0…1, or null. */
    public Double fraction() {
        if (kind == Kind.PROGRESS) {
            return percent != null ? percent / 100.0 : null;
        }
        if (kind == Kind.STAT && unit != null && unit.trim().equals("%")) {
            Double n = leadingNumber(value);
            return n != null ? Math.min(100.0, Math.max(0.0, n)) / 100.0 : null;
        }
        return null;
    }

    /** One sentence for accessibility («Посылка DHL, В пути · 67%»). */
    public String spoken() {
        String line = line();
        return line.isEmpty() ? title : title + ", " + line;
    }

    // MARK: Parsing (as the Hub's: numbers in full, booleans are not numbers)

    private static void readVisual(HomeContent c, JsonElement visual) {
        if (visual == null || !visual.isJsonObject()) return;
        JsonObject v = visual.getAsJsonObject();
        String icon = Util.str(v, "icon");
        if (icon != null) {
            String t = icon.trim();
            int n = t.codePointCount(0, t.length());
            if (n > 0 && n <= 8) c.icon = t;
            return;
        }
        String chart = Util.str(v, "chart");
        if ("spark".equals(chart) || "bars".equals(chart) || "ring".equals(chart)) c.chartVisual = chart;
    }

    static Double number(JsonElement e) {
        if (e == null || !e.isJsonPrimitive()) return null;
        JsonPrimitive p = e.getAsJsonPrimitive();
        if (!p.isNumber()) return null;
        double d = p.getAsDouble();
        return Double.isNaN(d) || Double.isInfinite(d) ? null : d;
    }

    static double[] numbers(JsonElement e, int limit) {
        if (e == null || !e.isJsonArray()) return new double[0];
        List<Double> out = new ArrayList<Double>();
        for (JsonElement x : e.getAsJsonArray()) {
            Double d = number(x);
            if (d != null && out.size() < limit) out.add(d);
        }
        double[] a = new double[out.size()];
        for (int i = 0; i < a.length; i++) a[i] = out.get(i);
        return a;
    }

    /** A non-empty trimmed string, or a number in full; null otherwise. */
    static String text(JsonElement e) {
        if (e == null || !e.isJsonPrimitive()) return null;
        JsonPrimitive p = e.getAsJsonPrimitive();
        if (p.isString()) {
            String s = p.getAsString().trim();
            return s.isEmpty() ? null : s;
        }
        if (p.isNumber()) {
            Double d = number(e);
            return d != null ? numberText(d) : null;
        }
        return null;
    }

    /** A number in full, never in exponent form («1240», «2.5», «0.00001»). */
    public static String numberText(double n) {
        return HubTemplate.format(n);
    }

    private static String trimSpaces(String s) {
        int a = 0;
        int b = s.length();
        while (a < b && (s.charAt(a) == ' ' || s.charAt(a) == '\t' || s.charAt(a) == '\r')) a++;
        while (b > a && (s.charAt(b - 1) == ' ' || s.charAt(b - 1) == '\t' || s.charAt(b - 1) == '\r')) b--;
        return s.substring(a, b);
    }

    private static final Pattern ISO = Pattern.compile(
            "^(\\d{4})-(\\d{2})-(\\d{2})[Tt](\\d{2}):(\\d{2}):(\\d{2})(\\.\\d+)?([Zz]|[+-]\\d{2}:\\d{2})$");

    /** An ISO 8601 time with its offset («2026-12-15T10:00:00+01:00», with or without a fraction), or ms since 1970. */
    static Long date(JsonElement e) {
        Double ms = number(e);
        if (ms != null) {
            return ms > 0 ? (long) Math.floor(ms) : null;
        }
        String text = text(e);
        return text != null ? parseIso(text) : null;
    }

    /** ms since 1970 of an RFC 3339 time, or null. */
    public static Long parseIso(String text) {
        Matcher m = ISO.matcher(text.trim());
        if (!m.matches()) return null;
        Calendar cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        cal.clear();
        cal.setLenient(false);
        try {
            cal.set(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)) - 1, Integer.parseInt(m.group(3)),
                    Integer.parseInt(m.group(4)), Integer.parseInt(m.group(5)), Integer.parseInt(m.group(6)));
            long t = cal.getTimeInMillis();
            if (m.group(7) != null) {
                String frac = (m.group(7).substring(1) + "000").substring(0, 3);
                t += Integer.parseInt(frac);
            }
            String zone = m.group(8);
            if (!zone.equalsIgnoreCase("Z")) {
                int sign = zone.charAt(0) == '-' ? -1 : 1;
                int minutes = Integer.parseInt(zone.substring(1, 3)) * 60 + Integer.parseInt(zone.substring(4, 6));
                t -= sign * minutes * 60_000L;
            }
            return t;
        } catch (RuntimeException ex) {
            return null;
        }
    }

    /** A number at the start of a text («54%», «-3.5 kg», «2,5»), or null. */
    static Double leadingNumber(String text) {
        if (text == null) return null;
        StringBuilder digits = new StringBuilder();
        boolean seenDigit = false;
        boolean seenPoint = false;
        String s = text;
        int i = 0;
        while (i < s.length() && s.charAt(i) == ' ') i++;
        for (int k = i; k < s.length(); k++) {
            char ch = s.charAt(k);
            if (ch == '-' && k == i) {
                digits.append(ch);
            } else if (ch >= '0' && ch <= '9') {
                digits.append(ch);
                seenDigit = true;
            } else if ((ch == '.' || ch == ',') && seenDigit && !seenPoint) {
                digits.append('.');
                seenPoint = true;
            } else {
                break;
            }
        }
        if (digits.length() > 0 && digits.charAt(digits.length() - 1) == '.') digits.setLength(digits.length() - 1);
        if (!seenDigit) return null;
        try {
            return Double.parseDouble(digits.toString());
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
