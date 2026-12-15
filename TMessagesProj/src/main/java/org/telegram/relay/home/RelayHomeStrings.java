package org.telegram.relay.home;

import org.telegram.messenger.LocaleController;

import java.util.Locale;

/**
 * The widgets' own words (everything else comes from the bots, already in the person's language), in Relay's language
 * as the other Relay screens choose it (Russian when the interface is Russian, else English; iOS
 * {@code RelayHomeStrings}, Telegram's widget wording).
 */
final class RelayHomeStrings {
    final boolean russian;

    private RelayHomeStrings(boolean russian) {
        this.russian = russian;
    }

    static RelayHomeStrings current() {
        return new RelayHomeStrings(russian());
    }

    static boolean russian() {
        try {
            Locale locale = LocaleController.getInstance().getCurrentLocale();
            return locale != null && "ru".equals(locale.getLanguage());
        } catch (Throwable t) {
            return false;
        }
    }

    String s(String ru, String en) {
        return russian ? ru : en;
    }

    String askBot() {
        return s("Попросите бота сделать виджет", "Ask a bot to make a widget");
    }

    String removed() {
        return s("Виджет удалён", "Widget removed");
    }

    String longPressToEdit() {
        return s("Удерживайте, чтобы изменить", "Long-press to edit");
    }

    String signedOut() {
        return s("Нет доступа · Войдите в Relay", "No access · Sign in to Relay");
    }

    String unsupported() {
        return s("Сервер пока не умеет виджеты «Домой»", "This server has no Home Screen widgets yet");
    }

    String locked() {
        return s("Разблокируйте Relay, чтобы увидеть виджет", "Unlock Relay to see this widget");
    }

    String noPicture() {
        return s("Этот вид виджета пока только на iOS", "This kind of widget is iOS-only for now");
    }

    String today(String time) {
        return s("Сегодня в " + time, "Today at " + time);
    }

    String tomorrow(String time) {
        return s("Завтра в " + time, "Tomorrow at " + time);
    }

    String yesterday(String time) {
        return s("Вчера в " + time, "Yesterday at " + time);
    }

    String addToHome() {
        return s("На экран «Домой»", "Add to Home Screen");
    }

    String deleteWidget() {
        return s("Удалить виджет", "Delete widget");
    }

    String listTitle() {
        return s("Виджеты на экране «Домой»", "Home Screen Widgets");
    }

    String pickTitle() {
        return s("Выберите виджет", "Choose a widget");
    }

    String emptyList() {
        return s("Пока нет виджетов. Попросите бота: «сделай виджет на экран «Домой» со статусом посылки».",
                "No widgets yet. Ask a bot: “make a Home Screen widget with my parcel's status”.");
    }

    String listFooter() {
        return s("Виджеты делают боты. Нажмите на виджет, чтобы поставить его на экран «Домой» или удалить.",
                "Bots make these widgets. Tap one to put it on your Home Screen or delete it.");
    }

    String manualTitle() {
        return s("Добавьте виджет", "Add the widget");
    }

    String manualSteps(String title) {
        return s("Удерживайте палец на пустом месте экрана «Домой» → «Виджеты» → Relay → «Виджет бота» и перетащите его на экран. Затем выберите «" + title + "».",
                "Touch and hold an empty spot on your Home Screen → Widgets → Relay → Bot widget, and drag it onto the screen. Then choose “" + title + "”.");
    }

    String gone() {
        return s("Этого виджета больше нет", "This widget is gone");
    }

    String deleted() {
        return s("Виджет удалён", "Widget deleted");
    }

    String deleteFailed() {
        return s("Не удалось удалить виджет", "Couldn't delete the widget");
    }

    String placed() {
        return s("Виджет на экране «Домой»", "The widget is on your Home Screen");
    }

    String ok() {
        return s("Понятно", "Got it");
    }

    String cancel() {
        return s("Отмена", "Cancel");
    }

    String widgetLabel() {
        return s("Виджет бота", "Bot widget");
    }
}
