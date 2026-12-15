# Relay for Android — languages

Relay for Android speaks **English and Russian**, the way Telegram-Android does: on a Russian phone (or with Russian as
the app's language in Android 13+) a fresh install is Russian, and Settings › Language switches between English and
Русский at once. (Polish 2b had made it English only; that is undone here.)

## Where the Russian comes from

Telegram-Android bundles English (`res/values/strings.xml`) and downloads every other language from Telegram's servers
as a language pack (`langpack.getLangPack` / `langpack.getDifference`, stored by `LocaleController.saveRemoteLocaleStrings`
in `files/<lang>.xml` and read with `getLocaleFileStrings`). Relay never talks to Telegram: the bridge answers
`langpack.getLanguages` with an empty stub and `loadRemoteLanguages` returns at once. So Relay **bundles** the pack.

| What | Where |
|---|---|
| Telegram's official Russian pack for Android | `TMessagesProj/src/main/relay-langpacks/values-ru/strings.xml` (generated, do not edit) |
| What the import kept and dropped, and why | `TMessagesProj/src/main/relay-langpacks/ru-import-report.txt` |
| Relay's own strings in Russian, and the Telegram texts Relay rewrote | `TMessagesProj/src/main/res/values-ru/strings.xml` |
| The import | `Tools/relay-langpack/import_telegram_pack.py` |

**Source and version.** The public export of translations.telegram.org, `https://translations.telegram.org/ru/android/export`
(served as `android_ru_v62887719.xml`, sha256 `cd3208cf…e4a8`, 15,857 strings), downloaded 2026-12-15. It is the same
text Telegram's servers send to the Android app as `langpack.getLangPack("android", "ru")`.

**What the import keeps** (numbers for v62887719 against this tree's English, 11,898 keys):

- 14,282 of 15,857 strings; they translate 11,471 English keys. Nearly all of the other 427 are Relay's own (Russian in
  `res/values-ru`) or language-neutral; English shows, per key, for whatever is left, as in Telegram.
- Only keys English has. A plural form (`_one`, `_few`, `_many`, `_other`, …) needs only its base key to be a plural in
  English, so Russian keeps `_few` and `_many` (1,542 strings dropped: newer or other-platform keys).
- Format arguments must fit English's: no index English doesn't pass, the same conversion per index (`%1$d` stays a
  number). 7 dropped (`PreviewForwardFile_*`, `NoTopicsDescription`). Leaving an argument out is allowed (34, e.g.
  «одно сообщение»).
- Relay's rewrites win: where Relay's English is upstream's with "Telegram" replaced by "Relay", the translation gets the
  same replacement (65 strings); a translation that names Telegram where English doesn't
  («Telegram вычисляет размер кэша…») says Relay too (50). Any other rewrite drops the string (26, e.g. `LogOutInfo`,
  `ClearCacheInfo`, `AppNameBeta`); Relay's Russian for them is in `res/values-ru`.

**Relay's own strings.** Every `Relay*` key in `values/strings.xml` has Russian in `res/values-ru/strings.xml` (lowercase
«вы», Telegram's capitalisation, the iOS terms: треды, упоминания, «Не беспокоить», «Свой статус»), except the Hub and
Apps keys (`RelayHub*`, `RelayApps*`, `RelayLauncher*`, `RelayComposerApps`), which `relay-qa-hub` (H7) translates. Relay
screens that wrote English in code now read string resources the same way (H7's mechanism, `LocaleController.getString`
/ `formatPluralString`, never the device language): Settings › Cloud browser and its status line, the cloud hand-off's
menus, watch dialog and lease page, the agent notifications, background tabs (pill, list, notification), the browser's
HTTP sign-in, automatic purchases, the composer's @all/@here hints and "(Only visible to you)", Bot banners while
browsing, Clear Browsing History.

Mattermost's system posts ("bob joined the channel.") are worded in the app's language from their type and props
(`RelaySystemPosts`; English keeps the server's text). Like Telegram's chat-list previews, posts already loaded keep the
language they were converted in until they are loaded again.

The agent's own words (the browser dock, task pill and cards, its menus and questions) follow the app's language too
since rc-1 (`AgentSession.appLanguage`, set by `RelayBrowserV2.wireLanguage` from `LocaleController`), as on iOS
(`RelayInterfaceLanguage`, pipeline CHAT-001): a Russian interface never shows an English dock because the bot wrote
in English. The conversation's language (`relay_progress.lang`, `AgentLanguage`) decides only where no app language is
set (the JVM tests).

## How it is applied

1. **Build.** `TelegramStringsTask` (buildSrc) turns `values/strings.xml` into `assets/localization_en.bin` and each
   `values-<lang>/strings.xml` into `assets/localization_<lang>.bin`. `TelegramBuildAppPlugin` also feeds it
   `src/main/relay-langpacks/values-*/strings.xml`, added last, so for a key in both the pack wins over Telegram's small
   bundled `res/values-ru` subset (a later file wins). Relay's keys are not in the pack, so `res/values-ru` gives them.
   The pack is outside `res`, so aapt never compiles it; packaging keeps `localeFilters = ["zz"]` (no Android
   resources per language; Telegram reads its own tables).
2. **Runtime.** Russian is Telegram's built-in `LocaleInfo` "ru" (`pathToFile == null`, not remote): `applyLanguage`
   sets the locale and plural rules (`PluralRules_Russian`), and `checkLocalizationInternal` layers
   `localization_ru.bin` over English. No file in `files/`, no network.
3. **Which language** (`LocaleController`, Relay hooks):
   - `relayKeepOfferedLanguages` leaves English and Русский in Telegram's list (the other bundled subsets, 2–13% of the
     strings, are not offered).
   - A choice in Settings › Language is Telegram's override (`language` in `mainconfig.xml`) and wins.
   - Otherwise the device's language, or the per-app language: Russian when it is Russian, else English.
     `onDeviceConfigurationChange` picks again when it changes (Telegram's own path would keep the strings and switch
     to whatever bundled subset the new locale has).
   - Updating from an English-only build: those stored `language=en` at every start; `relayDropForcedLanguage` forgets
     it once (`relayLanguageChosen`), so the update follows the device like a fresh install.
4. **Settings.** The Language row and its Settings search entry are back; `LanguageSelectActivity` is allowed again
   (out of `RelayFeatures.DENIED_FRAGMENTS`) with its translation section hidden (`RelayFeatures.TRANSLATE`);
   `RestrictedLanguagesSelectActivity` stays denied. Switching uses Telegram's `applyLanguage` + `reloadInterface`.

Dates, times and numbers follow the app language (Telegram derives its formatters from it). Not RTL.

## Refreshing the pack

```sh
curl -fsSL -o /tmp/ru.xml https://translations.telegram.org/ru/android/export   # android_ru_v<version>.xml
python3 -I Tools/relay-langpack/import_telegram_pack.py --pack /tmp/ru.xml --lang ru --version <version> \
    --source "translations.telegram.org/ru/android/export, <date>"
```

Then read the report's "Relay rewrote" list: each key there needs Russian in `res/values-ru/strings.xml` (and so does
any new `Relay*` key). Re-run the import after rebasing on a new Telegram release or changing English texts, since the
checks compare against this tree's `values/strings.xml` and `upstream-13.2.2-7303`'s (update `UPSTREAM_TAG` on a rebase).

## Adding another language

Download its export, run the import with `--lang <code>`, translate Relay's strings into `res/values-<code>`, add the
code to `RELAY_LANGUAGES` in `LocaleController`. Arabic or Hebrew also need an RTL pass over Relay's own screens.

## Tests

`Tools/relay-e2e/test_polish2b.py` (languages scenario): the Language row and search entry, the list (English and
Русский only, no translation section), switching ru → en live, Russian on the chat list, Settings, a chat and the attach
menu (no English UI words left), the Russian plural of Town Square's member count, per-app ru-RU → Russian and de-DE /
ar → English, the update from an English-only build, and `language=de` → English.
