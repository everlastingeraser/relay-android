package org.relaychat.agent.session;

import org.relaychat.agent.browserkit.AgentLanguage;
import org.relaychat.agent.browserkit.AgentStrings;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * The bots' permission questions as the host's alert (docs/relay-consent-alert.md, BROW-050; iOS
 * {@code AgentBrowserSessionOffscreen.showNextConsent}): one alert on screen at a time, the oldest question first. The
 * session asks once per bot ({@link AgentSession}'s consent group, with its waiters); a waiter that opens another site
 * updates the alert's text; an answer (the person's button, Back or a tap outside, the debug remote, the deadline, the
 * bot's cancel, Stop, an account switch) closes it, its listener hears the answer once the alert's window has gone, and
 * then the next question comes up.
 *
 * <p>Every change runs on {@code main} (the host's UI thread), and so do the {@link Presenter}'s calls. The prompts it
 * returns may be answered from any thread. Telegram-free: the host's presenter draws Telegram's {@code AlertDialog}.
 */
public final class ConsentAlerts {
    /** The host's side: draws the alert. Main thread. */
    public interface Presenter {
        /** Shows {@code alert}; false when nothing can be presented now (it waits for {@link #retry()}). */
        boolean present(Alert alert);

        /** The shown alert's text changed ({@link Alert#text()}). */
        void update(Alert alert);

        /** Takes the shown alert away (when it is still up); runs {@code closed} on main once its window has gone. */
        void close(Alert alert, Runnable closed);

        /** This device is a tablet (the text's «на этом планшете»). */
        boolean tablet();

        /** The cloud browser may continue: on for {@code account}, and none of {@code sites} is kept on the phone. */
        boolean cloudContinues(int account, List<String> sites);
    }

    private final Executor main;
    private final Presenter presenter;
    /** Asked, not on screen yet (oldest first). Main thread. */
    private final ArrayList<Alert> waiting = new ArrayList<Alert>();
    private Alert shown;
    /** An answered alert's window is still going: the next one waits for it. */
    private Alert closing;

    public ConsentAlerts(Executor main, Presenter presenter) {
        this.main = main;
        this.presenter = presenter;
    }

    /** One bot's question. {@code site}: the first command's site, or "". Any thread. */
    public Alert ask(int account, String botName, String site, AgentLanguage language, AgentHost.ConsentListener listener) {
        final Alert alert = new Alert(account, botName, new AgentStrings(language), listener);
        if (site != null && !site.isEmpty()) alert.sites.add(site);
        alert.debug = alert.debugOf(alert.strings.consentAlertText(botName, alert.siteList(), false, false));
        main.execute(new Runnable() {
            @Override
            public void run() {
                if (alert.answered) return;
                alert.refreshText();
                waiting.add(alert);
                showNext();
            }
        });
        return alert;
    }

    /** Something may be presentable now (the activity came back). Any thread. */
    public void retry() {
        main.execute(new Runnable() {
            @Override
            public void run() {
                showNext();
            }
        });
    }

    /** The person switched to {@code account}: the other accounts' questions are answered no. Any thread. */
    public void accountSelected(final int account) {
        main.execute(new Runnable() {
            @Override
            public void run() {
                List<Alert> all = new ArrayList<Alert>(waiting);
                if (shown != null) all.add(0, shown);
                for (Alert a : all) if (a.account != account) finish(a, AgentHost.ConsentAnswer.DENY);
            }
        });
    }

    /** The alert on screen, or null. Main thread. */
    public Alert shown() {
        return shown;
    }

    /** The questions not answered yet (on screen first, then waiting). Main thread. */
    public List<Alert> pending() {
        List<Alert> all = new ArrayList<Alert>(waiting);
        if (shown != null) all.add(0, shown);
        return all;
    }

    private void showNext() {
        if (shown != null || closing != null || waiting.isEmpty()) return;
        Alert next = waiting.get(0);
        next.refreshText();
        if (!presenter.present(next)) return;
        waiting.remove(0);
        shown = next;
        next.onScreen = true;
    }

    /** Main thread. */
    private void finish(final Alert a, final AgentHost.ConsentAnswer answer) {
        if (a.answered) return;
        a.answered = true;
        if (shown == a) {
            shown = null;
            a.onScreen = false;
            closing = a;
            presenter.close(a, new Runnable() {
                boolean ran;

                @Override
                public void run() {
                    if (ran) return;
                    ran = true;
                    if (closing == a) closing = null;
                    a.listener.onAnswer(answer);
                    // The next question after this turn: a Stop all answers every question in one go, so none comes
                    // up between (iOS showNextConsentSoon).
                    main.execute(new Runnable() {
                        @Override
                        public void run() {
                            showNext();
                        }
                    });
                }
            });
        } else {
            waiting.remove(a);
            a.listener.onAnswer(answer);
        }
    }

    /** One bot's question: its words, its sites, and the answer it is waiting for. */
    public final class Alert implements AgentHost.ConsentPrompt {
        public final int account;
        public final String botName;
        public final AgentStrings strings;
        final AgentHost.ConsentListener listener;
        /** Main thread. */
        final LinkedHashSet<String> sites = new LinkedHashSet<String>();
        /** Main thread. */
        boolean answered;
        volatile boolean onScreen;
        volatile String debug = "";
        private String text = "";
        /** The host's view of it (its dialog). Main thread. */
        public Object view;

        Alert(int account, String botName, AgentStrings strings, AgentHost.ConsentListener listener) {
            this.account = account;
            this.botName = botName != null ? botName : "";
            this.strings = strings;
            this.listener = listener;
        }

        public String title() {
            return strings.consentAlertTitle();
        }

        /** The text with the bot in Telegram's bold markers ({@code **bot**}). Main thread. */
        public String text() {
            return text;
        }

        /** Allow (the default), Always Allow, Cancel. */
        public String[] buttons() {
            return new String[]{strings.allow(), strings.alwaysAllow(), strings.cancel()};
        }

        /** The sites its waiting commands open (the first's first). Main thread. */
        public List<String> siteList() {
            return new ArrayList<String>(sites);
        }

        /** The person's answer on the alert (a button; Back or a tap outside is Cancel). Main thread. */
        public void choose(AgentHost.ConsentAnswer answer) {
            finish(this, answer);
        }

        void refreshText() {
            List<String> list = siteList();
            text = strings.consentAlertText(botName, list, presenter.tablet(), presenter.cloudContinues(account, list));
            debug = debugOf(text);
        }

        String debugOf(String markedText) {
            String[] b = buttons();
            return title() + " | " + AgentStrings.plain(markedText) + " | [" + b[0] + "] [" + b[1] + "] [" + b[2] + "]";
        }

        @Override
        public void answer(final AgentHost.ConsentAnswer answer) {
            main.execute(new Runnable() {
                @Override
                public void run() {
                    finish(Alert.this, answer);
                }
            });
        }

        @Override
        public void addHost(final String host) {
            if (host == null || host.isEmpty()) return;
            main.execute(new Runnable() {
                @Override
                public void run() {
                    if (answered || !sites.add(host)) return;
                    refreshText();
                    if (shown == Alert.this) presenter.update(Alert.this);
                }
            });
        }

        @Override
        public String debugText() {
            return debug;
        }

        @Override
        public boolean shown() {
            return onScreen;
        }
    }
}
