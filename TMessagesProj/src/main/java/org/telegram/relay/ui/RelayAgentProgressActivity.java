package org.telegram.relay.ui;

import android.content.Context;
import android.view.View;

import org.telegram.messenger.LocaleController;
import org.telegram.relay.agent.RelayAgentProgressPrefs;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;

/**
 * Settings › Agent progress (experimental; docs/relay-agent-progress.md §5 and "0.25.4"): an agent's progress post is
 * one line (what it is doing now; after the answer the summary «✓ 14 шагов · 2 мин») that expands into every step. For
 * a playtest the person chooses a live summary (off, rules only, rules + the model) and its cadence, the reasoning
 * (hidden, short, full), what happens after the answer and whether the expanded list shows technical details. What
 * the plugin reads rides on the person's next post to a bot; the rest applies to posts mapped or edited after it.
 */
public class RelayAgentProgressActivity extends UniversalFragment {
    private static final int ID_SUMMARY_OFF = 10;
    private static final int ID_SUMMARY_RULES = 11;
    private static final int ID_SUMMARY_LLM = 12;
    private static final int ID_CADENCE_5 = 20;
    private static final int ID_CADENCE_10 = 21;
    private static final int ID_REASONING_HIDDEN = 30;
    private static final int ID_REASONING_SHORT = 31;
    private static final int ID_REASONING_FULL = 32;
    private static final int ID_AFTER_COLLAPSE = 40;
    private static final int ID_AFTER_REMOVE = 41;
    private static final int ID_DETAILS = 50;
    private static final int ID_AGENT = 60;

    static boolean russian() {
        java.util.Locale locale = LocaleController.getInstance().getCurrentLocale();
        return locale != null && "ru".equals(locale.getLanguage());
    }

    /** The Settings row's title (the iOS row's words: the marker says the option is in beta). */
    public static String title() {
        return russian() ? "Ход работы агентов (бета)" : "Agent progress (beta)";
    }

    /** The screen's own title, without the marker: «Ход работы агентов (эксперимент)» was cut in the action bar
     *  (rc-1 QA; the iOS screen is titled the same way). */
    static String screenTitle() {
        return russian() ? "Ход работы агентов" : "Agent progress";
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
        return screenTitle();
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        boolean ru = russian();
        String summary = RelayAgentProgressPrefs.liveSummary();
        items.add(UItem.asHeader(ru ? "Краткая сводка на ходу" : "Live summary"));
        items.add(UItem.asRadio(ID_SUMMARY_OFF, ru ? "Выключена" : "Off").setChecked("off".equals(summary)));
        items.add(UItem.asRadio(ID_SUMMARY_RULES, ru ? "Только правила" : "Rules only").setChecked("rules".equals(summary)));
        items.add(UItem.asRadio(ID_SUMMARY_LLM, ru ? "Правила + модель" : "Rules + LLM fallback").setChecked("llm".equals(summary)));
        items.add(UItem.asShadow(ru
                ? "Каждые несколько секунд строка агента говорит простыми словами, что он делает сейчас. «Правила» бесплатны и мгновенны; «Правила + модель» спрашивают модель бота, когда правила не уверены. Меняется со следующего сообщения боту."
                : "Every few seconds the agent's line says in plain words what it is doing. Rules are free and instant; Rules + LLM asks the bot's model when the rules are unsure. Applies from your next message to a bot."));
        if (!"off".equals(summary)) {
            int cadence = RelayAgentProgressPrefs.cadence();
            items.add(UItem.asHeader(ru ? "Как часто" : "Summary cadence"));
            items.add(UItem.asRadio(ID_CADENCE_5, ru ? "Каждые 5 с" : "Every 5 s").setChecked(cadence == 5));
            items.add(UItem.asRadio(ID_CADENCE_10, ru ? "Каждые 10 с" : "Every 10 s").setChecked(cadence == 10));
            items.add(UItem.asShadow(null));
        }
        String reasoning = RelayAgentProgressPrefs.reasoningMode();
        items.add(UItem.asHeader(ru ? "Рассуждения" : "Reasoning"));
        items.add(UItem.asRadio(ID_REASONING_HIDDEN, ru ? "Скрыты" : "Hidden").setChecked("hidden".equals(reasoning)));
        items.add(UItem.asRadio(ID_REASONING_SHORT, ru ? "Кратко" : "Short").setChecked("short".equals(reasoning)));
        items.add(UItem.asRadio(ID_REASONING_FULL, ru ? "Полностью" : "Full").setChecked("full".equals(reasoning)));
        items.add(UItem.asShadow(ru ? "Рассуждения модели в развёрнутом списке шагов, если бот их присылает: по одной фразе или целиком."
                : "The model's reasoning in the expanded list of steps, when the bot sends it: a sentence each, or all of it."));
        boolean keep = RelayAgentProgressPrefs.keepAfterAnswer();
        items.add(UItem.asHeader(ru ? "После ответа" : "After the answer"));
        items.add(UItem.asRadio(ID_AFTER_COLLAPSE, ru ? "Свернуть в «✓ N шагов · M мин»" : "Collapse to “✓ N steps · M min”").setChecked(keep));
        items.add(UItem.asRadio(ID_AFTER_REMOVE, ru ? "Убрать" : "Remove").setChecked(!keep));
        items.add(UItem.asShadow(ru ? "Пока агент работает, в чате видна одна строка; нажмите на неё, чтобы увидеть все шаги."
                : "While an agent works, the chat shows one line; tap it to see every step."));
        items.add(UItem.asCheck(ID_DETAILS, ru ? "Технические детали" : "Technical details").setChecked(RelayAgentProgressPrefs.showDetails()));
        items.add(UItem.asShadow(ru ? "Под каждым шагом в развёрнутом списке — инструмент и его параметры."
                : "Under each step in the expanded list: the tool and its arguments."));
        // Agent control (docs/relay-agent-control.md): which bot the agent button and «Спросить» open.
        items.add(UItem.asButton(ID_AGENT, org.telegram.messenger.LocaleController.getString(org.telegram.messenger.R.string.RelayAgentPage)));
        items.add(UItem.asShadow(org.telegram.messenger.LocaleController.getString(org.telegram.messenger.R.string.RelayAgentPageInfo)));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        switch (item.id) {
            case ID_SUMMARY_OFF: RelayAgentProgressPrefs.setLiveSummary("off"); break;
            case ID_SUMMARY_RULES: RelayAgentProgressPrefs.setLiveSummary("rules"); break;
            case ID_SUMMARY_LLM: RelayAgentProgressPrefs.setLiveSummary("llm"); break;
            case ID_CADENCE_5: RelayAgentProgressPrefs.setCadence(5); break;
            case ID_CADENCE_10: RelayAgentProgressPrefs.setCadence(10); break;
            case ID_REASONING_HIDDEN: RelayAgentProgressPrefs.setReasoningMode("hidden"); break;
            case ID_REASONING_SHORT: RelayAgentProgressPrefs.setReasoningMode("short"); break;
            case ID_REASONING_FULL: RelayAgentProgressPrefs.setReasoningMode("full"); break;
            case ID_AFTER_COLLAPSE: RelayAgentProgressPrefs.setKeepAfterAnswer(true); break;
            case ID_AFTER_REMOVE: RelayAgentProgressPrefs.setKeepAfterAnswer(false); break;
            case ID_DETAILS: RelayAgentProgressPrefs.setShowDetails(!RelayAgentProgressPrefs.showDetails()); break;
            case ID_AGENT: presentFragment(new RelayAgentSettingsActivity()); return;
            default: return;
        }
        if (listView != null && listView.adapter != null) listView.adapter.update(true);
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }
}
