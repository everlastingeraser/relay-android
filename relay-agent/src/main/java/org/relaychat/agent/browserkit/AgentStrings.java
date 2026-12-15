package org.relaychat.agent.browserkit;

import java.util.List;

/**
 * Relay's own words around the agent (docs/relay-browser-v2.md, D1; iOS {@code RelayBrowserKit.AgentStrings}), in the
 * conversation's language: the dock, the cover, the chip and the task list, the sheets, the start page, the close
 * question. The bot's own texts (its hand-over message, its task title) are shown as written. The same table as iOS.
 */
public final class AgentStrings {
    public final AgentLanguage language;

    public AgentStrings(AgentLanguage language) {
        this.language = language != null ? language : AgentLanguage.EN;
    }

    public static AgentStrings of(AgentLanguage language) {
        return new AgentStrings(language);
    }

    private String t(String ru, String en) {
        return language == AgentLanguage.RU ? ru : en;
    }

    // Where the page runs

    public String onPhone() { return t("на телефоне", "on your phone"); }
    public String inCloud() { return t("в облаке", "in the cloud"); }

    // The dock (Phase 1: the bar and the request card, docked under the page)

    /** The headline while a command runs and no step is known yet. */
    public String working() { return t("Работаю на странице", "Working on the page"); }
    /** Between commands. */
    public String thinking() { return t("Думаю над следующим шагом", "Thinking about the next step"); }
    public String takeOver() { return t("Взять управление", "Take over"); }
    public String stop() { return t("Стоп", "Stop"); }
    public String stopAndForget() { return t("Остановить и забыть разрешение", "Stop and Forget Permission"); }
    public String hidePage() { return t("Скрыть страницу; агент продолжит", "Hide the page; the agent goes on"); }
    public String yourTurn() { return t("Ваш ход", "Your turn"); }
    public String done() { return t("Готово", "Done"); }
    public String cant() { return t("Не могу", "I can't"); }
    public String youHaveThePage() { return t("Страница у вас", "You have the page"); }
    public String resume() { return t("Продолжить", "Resume"); }
    public String giveBack() { return t("Вернуть", "Give back"); }
    public String collapse() { return t("Свернуть", "Collapse"); }
    public String expand() { return t("Развернуть", "Expand"); }

    /** «Виталик ждёт, пока вы не продолжите · спрашивал 2 раза». */
    public String botWaits(String bot, int asked) {
        String base = t(bot + " ждёт, пока вы не продолжите", bot + " waits until you resume");
        if (asked <= 0) return base;
        return base + " · " + t("спрашивал " + asked + " " + ruTimes(asked), "asked " + asked + " time" + (asked == 1 ? "" : "s"));
    }

    /** «на dns-shop.ru» beside the bot's name. */
    public String onSite(String site) { return t("на " + site, "on " + site); }

    /** The long-press line: the bot may run its own code here without asking (a permission, not a status). */
    public String codeGrant(String site) { return t("Может выполнять свой код на " + site + " без вопросов", "Always allowed to run code on " + site); }

    /** The cover's spoken label and hint (TalkBack). */
    public String coverLabel(String bot) { return t(bot + " работает на этой странице", bot + " is working on this page"); }
    public String coverHint() { return t("Коснитесь страницы, чтобы взять управление.", "Touch the page to take over."); }

    // The chip and the task list

    public String needsYou() { return t("Нужны вы", "Needs you"); }
    public String needsYou(String what) { return t("Нужны вы: " + what, "Needs you: " + what); }
    public String stateWorking() { return t("работает", "working"); }
    public String stateWaiting() { return t("ждёт", "waiting"); }
    public String stateIdle() { return t("ждёт", "idle"); }
    public String stateNeedsYou() { return t("нужны вы", "needs you"); }
    public String stateYouHavePage() { return t("страница у вас", "you have the page"); }
    public String stateInCloud() { return t("в облаке", "in the cloud"); }
    public String workingEllipsis() { return t("Работаю…", "Working…"); }
    public String idle() { return t("Ждёт", "Idle"); }
    public String watch() { return t("Смотреть", "Watch"); }
    public String bringBack() { return t("На телефон", "Bring back to phone"); }
    public String stopAll() { return t("Остановить все", "Stop all"); }
    public String more() { return t("Ещё", "More"); }
    public String moreTasks(int count) { return t("ещё " + count, count + " more"); }
    public String doubleTapToWatch() { return t("Дважды коснитесь, чтобы смотреть.", "Double-tap to watch."); }
    public String stopAllOf(String bot) { return t("Остановить все задачи " + bot + " и забыть", "Stop all of " + bot + "'s tasks and forget"); }

    // Permission and code questions

    public String consentTitle(String bot) { return t("Разрешить " + bot + " пользоваться вашим браузером?", "Let " + bot + " use your browser?"); }
    public String wantsBrowser(String bot) { return t(bot + " хочет пользоваться вашим браузером", bot + " wants to use your browser"); }
    public String consentDetail() {
        return t("Он будет открывать страницы, читать их, нажимать и вводить текст в браузере Relay. То, что вы вводите в поля паролей, он не видит. Вы можете взять страницу на себя или остановить его в любой момент.",
                "It will open pages, read them and tap and type on them in Relay's browser. Its page reads leave out what you type into password fields. You can take the page over or stop it at any time.");
    }
    public String consentCardDetail() {
        return t("Он работает в фоне на своей странице, пока она открыта; коснитесь его значка, чтобы смотреть или взять управление. То, что вы вводите в поля паролей, он не видит.",
                "It works in the background in its own page, while it has a page open; tap its chip to watch or take over. Its page reads leave out what you type into password fields.");
    }
    public String wantsToOpen(List<String> sites) {
        if (sites == null || sites.isEmpty()) return "";
        String list;
        if (sites.size() == 1) {
            list = sites.get(0);
        } else {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < sites.size() - 1; i++) {
                if (i > 0) b.append(", ");
                b.append(sites.get(i));
            }
            list = b + t(" и ", " and ") + sites.get(sites.size() - 1);
        }
        return t("Он хочет открыть " + list + ".", "It wants to open " + list + ".");
    }
    public String consentHint() { return t("Удерживайте «Разрешить», чтобы разрешить этому боту всегда.", "Touch and hold Allow to always allow this bot."); }
    public String allow() { return t("Разрешить", "Allow"); }
    public String dontAllow() { return t("Не разрешать", "Don't Allow"); }
    public String alwaysAllow(String bot) { return t("Всегда разрешать " + bot, "Always Allow " + bot); }
    public String evalTitle(String bot) { return t("Разрешить " + bot + " выполнить код на этой странице?", "Let " + bot + " run code on this page?"); }
    public String withSiteScripts() { return t(" · с доступом к скриптам сайта", " · with access to the site's own scripts"); }
    public String botSays() { return t("Бот говорит: ", "The bot says: "); }
    public String codeLines(int n) {
        if (language == AgentLanguage.RU) {
            int mod10 = n % 10, mod100 = n % 100;
            String word = mod10 == 1 && mod100 != 11 ? "СТРОКА" : (mod10 >= 2 && mod10 <= 4 && !(mod100 >= 12 && mod100 <= 14) ? "СТРОКИ" : "СТРОК");
            return "JAVASCRIPT · " + n + " " + word;
        }
        return "JAVASCRIPT · " + n + " LINE" + (n == 1 ? "" : "S");
    }
    public String evalWarning() {
        return t("Этот код может прочитать всё на этой странице, включая то, что вы ввели, и действовать от вашего имени на этом сайте.",
                "This code can read everything on this page, including what you typed, and act as you on this site.");
    }
    public String runOnce() { return t("Выполнить один раз", "Run Once"); }
    public String allowOnSite() { return t("Разрешить на этом сайте до закрытия браузера", "Allow on This Site Until I Close the Browser"); }

    // Confirming a consequential step (docs/relay-browser-v2.md, 2.4; iOS 8d460f6aa1)

    /** «Виталик спрашивает · dns-shop.ru». */
    public String asks(String bot, String site) {
        String who = t(bot + " спрашивает", bot + " asks");
        return site == null || site.isEmpty() ? who : who + " · " + site;
    }
    public String whatHappens() { return t("Что произойдёт: ", "What happens: "); }
    public String allowOnce() { return t("Разрешить один раз", "Allow Once"); }
    public String decline() { return t("Отклонить", "Decline"); }

    // The done panel (2.2)

    public String toChat() { return t("В чат", "To Chat"); }
    public String closePage() { return t("Закрыть", "Close"); }

    // Closing an agent's page (docs/relay-browser-v2.md, review 14)

    public String closeAgentPageTitle(String label) { return t(label + " работает на этой странице", label + " is working on this page"); }
    public String closeAgentPageText() { return t("Свернуть страницу — задача продолжится. Остановить — бот прекратит работу.", "Minimize the page and the task goes on, or stop the bot."); }
    public String minimize() { return t("Свернуть", "Minimize"); }
    public String stopTask() { return t("Остановить задачу", "Stop the Task"); }
    public String cancel() { return t("Отмена", "Cancel"); }

    // The bottom bar and its ⋯ menu (Phase 2, 2.1; Telegram's own items keep Telegram's strings)

    public String minimizeToChat() { return t("Свернуть в чат", "Minimize to Chat"); }
    public String tabs() { return t("Вкладки", "Tabs"); }
    public String menu() { return t("Меню", "Menu"); }
    public String addressBar() { return t("Адрес", "Address"); }
    public String showBar() { return t("Показать панель", "Show the toolbar"); }
    public String clearBrowsingHistory() { return t("Очистить историю", "Clear Browsing History"); }
    public String browsingHistoryCleared() { return t("История очищена. Боты больше не видят страницы, которые вы открывали.", "Browsing history cleared. Bots no longer see the pages you visited."); }
    public String noOtherTabs() { return t("Других вкладок пока нет", "No other tabs yet"); }
    public String noOtherTabsText() { return t("Здесь появятся страницы, которые открывают боты.", "Pages that bots open will appear here."); }
    public String ok() { return t("ОК", "OK"); }

    // The start page

    public String happeningNow() { return t("Сейчас идёт", "Happening now"); }
    public String favorites() { return t("Избранное", "Favorites"); }
    public String recent() { return t("Недавние", "Recent"); }
    public String searchOrAddress() { return t("Поиск или адрес", "Search or address"); }
    public String open() { return t("Открыть", "Open"); }
    public String backgroundTab() { return t("Фоновая вкладка", "Background tab"); }
    public String playing() { return t("Играет", "Playing"); }
    public String paused() { return t("На паузе", "Paused"); }
    public String addToFavorites() { return t("В избранное", "Add to Favorites"); }
    public String removeFromFavorites() { return t("Убрать из избранного", "Remove from Favorites"); }
    public String startEmpty() { return t("Откройте сайт или попросите бота в чате что-нибудь сделать в браузере.", "Open a site, or ask a bot in a chat to do something in the browser."); }

    /** «1 раз», «2 раза», «5 раз». */
    static String ruTimes(int n) {
        int mod10 = n % 10;
        int mod100 = n % 100;
        if (mod10 >= 2 && mod10 <= 4 && !(mod100 >= 12 && mod100 <= 14)) return "раза";
        return "раз";
    }
}
