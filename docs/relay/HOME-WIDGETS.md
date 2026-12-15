# Home Screen widgets that bots build (Android)

Port of the shared design (iOS repo `docs/relay-home-widgets.md`, «Review and decisions» wins over the draft; plugin
`org.relaychat.browser` 0.18.0, feature `home_widgets`). A bot makes a **home card** (`stat`, `progress`, `list` ≤ 8
rows, `note`, `scoreboard`); the person puts it on the Android Home Screen as «Relay · Bot widget»; it stays current
from the server and opens the card's link in Relay. This file says what Android built, where it lives, and where it
differs from iOS.

v1 on Android = iOS v1 minus the lock screen: home cards only, three size buckets, tap → the card's link, ↻, scoreboard
± with the server updated, the add path (chat button and Settings), the Settings list, the configuration activity. No
Apps-widget pictures (`snapshot` draws its title and «iOS-only for now»), no `chart`, no widget push.

## Pieces

| What | Where |
|---|---|
| Model, line rules, stamp, score ops, store (pure Java, JVM-tested) | `relay-agent/src/main/java/org/relaychat/agent/home/`: `HomeCard` (the server's view), `HomeContent` (fields → what to draw; `line()` = the shared vectors' line), `HomeStamp` («Updated at 14:05» / «Обновлено в 14:05», stale), `HomeOps` (pending scoreboard taps), `HomeStore` (one account: `GET v1/home[?if_rev]`, event, DELETE, the action queue), `HomeWidgetRules` (size bucket, widget state, `relay://home/add` links) |
| Per-account store in the app | `TMessagesProj/…/relay/home/RelayHome.java` (lane `home-<n>`, made from the stored session, so a cold process drawing or tapping a widget needs no coordinator) |
| The widget | `RelayHomeWidgetProvider` (`AppWidgetProvider`; ↻, ±, pin callback as broadcasts with `goAsync()`), `RelayHomeWidgetViews` (RemoteViews per template × size), `RelayHomeWidgetConfig` (card per app widget id), `res/xml/relay_home_widget_info.xml`, `res/layout/relay_home_*.xml`, `res/drawable/relay_home_*.xml`, colours `relay_home_*` (light in `values/`, dark in `values-night/`) |
| Configuration and Settings list | `RelayHomeWidgetConfigActivity` (an `ExternalActionActivity` like `ChatsWidgetConfigActivity`, after the passcode) hosting `RelayHomeWidgetsActivity` (a `UniversalFragment` list of `TextDetailCell` rows), which is also Settings › Home Screen Widgets (`SettingsActivity`, `RELAY_ID_HOME_WIDGETS`) |
| Add path, widget tap | `RelayHomeUi` (`requestPinAppWidget` with the card's medium preview and the card in the success callback; manual steps without pinning; `relay://home/add`; the widget's tap after the passcode) |
| Chat button | `RelayHomeChatButton` (bridge: a bot's post with `props.relay_home` gets an inline URL button «Add to Home Screen» → `relay://home/add?bot=&slug=`); `ChatActivity.didPressBotButton` hands it to `RelayHomeUi.handleLink` (no «Open this link?»); `RelayLinks` routes a typed `relay://home…` the same way |
| Background freshness | `RelayHomeJob` (`JobService`, periodic 30 min, any network, persisted; scheduled when a widget is placed and on every connect while one is) |
| Wiring | `RelayAgentCoordinator` (`home_changed` → `RelayHome.onEvent`; connect and foreground → pull), `RelayAuth.onTelegramLogout` → `RelayHome.onLoggedOut`, `LaunchActivity.handleIntent` → `RelayHomeUi.onIntent`, `RelayAgentHooks` resume → `RelayHomeUi.resumed` |
| Debug remote | `DEBUG_NAV op=home do=state|pull|redraw|add card=<bot.slug>|set widget=<id|all> card=<bot.slug>` (`RelayDebugNav.home`) |

## Behaviour

- **Data.** The store keeps the server's list in `files/relay-home/<user>/home.json` and the queued taps in `ops.json`.
  It pulls `GET v1/home` (then `?if_rev=<rev>`, usually a 304) at connect, foreground, every `home_changed` (a remove
  drops its card at once), opening the list, ↻, and the job. 404 = an older plugin: the feature flag goes off, cards
  already read are kept and drawn (a passing 404 erases nothing); 401/403 = «No access». A store being signed out is
  closed first: a request finishing after the logout writes nothing back.
  Every change redraws all placed widgets (coalesced 250 ms).
- **Which card.** Each app widget id stores the Mattermost user, server and card id (`bot.slug`, review decision 10: a
  re-posted slug revives the widget). The pin's success callback sets it. A widget placed without a choice (the
  launcher's picker skips the configuration: `configuration_optional`) takes the person's «Add to Home Screen» pick of
  the last 10 minutes, else the newest card, and **keeps it**, so it never follows a later default (iOS's P0 finding);
  «Reconfigure» (the pencil) opens the list.
- **Sizes.** Small below 250 dp wide (a 2×2 stays small on wide-cell launchers; the medium scoreboard's ± need
  ~215 dp); large from 300 dp tall; else medium. On API 31+ all three RemoteViews go to the
  launcher (`RemoteViews(Map<SizeF, RemoteViews>)`) and it picks per size; below, the bucket comes from the options
  (portrait: min width, max height). Measured on the Pixel launcher (API 36): 2×2 = 172×233 dp (small), 4×2 =
  360×233 dp (medium), 4×4 = 360×483 dp (large).
- **Templates** (`RelayHomeWidgetViews`): header = emoji visual in a tinted 20 dp square + title; footer = stamp + ↻
  (medium/large). `stat`: value with tight/spaced unit, delta with ▲/▼ and caption, spark chart (medium 56 dp, large
  150 dp, drawn at its own aspect). `progress`: current step + percent, ≤ 6 segments in the tone, every step with ✓/●/○
  (large, and medium up to 4 steps; else the first and last under the bar), eta · caption. `list`: small 4 rows (the
  last «+N» when more), medium two columns of 4, large 8. `note`: the moment as «Today at 11:00» / «Tomorrow at …»,
  the lines (small 4–5, medium 7, large 16), caption. `scoreboard`: names (● serving), scores, − + per side
  (medium/large), caption.
- **Stamp.** The data's own time (`checked_at` when newer, else `updated_at`), never the render time; past
  `stale_after` (2 × `every` for live cards) the stamp is orange (#FF9500) and the body dims to 70 %.
- **Redraws on their own.** After every pass an inexact `AlarmManager.set(RTC)` broadcast (`ACTION_REDRAW`) is set for
  the earliest moment a widget changes by itself: midnight while a stamp says «today», a card's stale moment, Relay's
  auto-lock moment.
- **Passcode.** While Relay is locked (a passcode set and the app locked, or the auto-lock time since the last pause
  passed: Telegram's `needShowPasscode` rule) every widget shows its title and «Unlock Relay to see this widget»; no
  values reach the launcher. Locking, unlocking, turning the passcode off and pausing (the auto-lock moment) redraw.
- **Taps.** The body opens Relay at the card's link (`RelayHubPanel.openLink`, the Hub card's code: app, URL, post,
  else the bot's chat) after the passcode, switching to the widget's account; a removed card opens its bot's chat; a
  signed-out widget just opens Relay. ↻ pulls (and sends queued taps). ± queues an op (UUID) on the tap's own thread
  (no wait behind a pull on the lane), redraws that widget at once, then sends the card's queued ops in requests of at
  most 50 (the server refuses more whole); 400/404/409 drop that request's ops, 429 / 5xx stop that card, no answer
  stops all; the rest goes with the next pull, tap or job; ops older than a day are dropped. A scoreboard widget uses
  its own root layout with the body built in (`relay_home_widget_score.xml`), so an update reapplies onto the same
  views and a quick second tap is not lost (with the body added per update, 1 of 5 fast taps was lost on the Pixel
  launcher). Every view state is therefore set both ways (the stale stamp is its own view).
- **States.** The chosen title alone while the account's list was never read on this device (not «removed»);
  «Widget removed · Long-press to edit» (card gone), «No access · Sign in to Relay» (signed out or 401),
  «Ask a bot to make a widget» (no card to show), «This server has no Home Screen widgets yet» (404).
- **Look.** Telegram's widget palette (`widget_name` #212121 text, #8B8D8F secondary, white / #1C1C1E card,
  `app_widget_background_corner_radius` = the system radius on API 31+), tones ok #34C759, warn #FF9500,
  bad #FF3B30, info/neutral #007AFF. Light and dark from resources, so the launcher's night mode picks them.
- **Words** are Relay's language (`LocaleController`: Russian strings when the interface is Russian, else English),
  as the other Relay screens choose them. The picker label and description (`RelayHomeWidgetLabel`,
  `RelayHomeWidgetDescription`) are Android resources, English only (as all of Relay for Android, LOCALIZATION.md).

## Deviations from the spec, and why

- **No relative countdown on `note`** («через 25 мин»): an Android widget redraws on data changes and every 30 min,
  so a relative time would lie between redraws; it shows the absolute moment («Tomorrow at 11:00») instead.
- **Medium is richer than iOS's**: a 4×2 Android widget is ~233 dp tall (iOS medium ~155 pt), so medium lists every
  progress step up to 4, two list columns of 4, larger scores. Large starts at 300 dp tall.
- **Default card**: iOS dropped the default (an unedited widget followed a moving default). Android keeps one because
  the choice is stored per widget id at first draw, so it cannot move.
- **No `chart`/`snapshot`/pictures, no lock screen, no widget push** (v1 scope). Live cards show the bot's/last
  checked values with their honest time; the phone does not run their source app for home cards (same as iOS v1).
- **Pin preview** carries no bitmap (no spark): the pin request is one binder call. A pin callback's request code is
  per card, so two pins asked in a row keep their own cards. `onRestored` moves the cards to the new widget ids.
- **Job id** `0x52484D45` (1380470085). A force-stop cancels it; the next connect with widgets placed schedules it again.
- **Telegram's Chats/Contacts widgets** are still in the launcher's list next to «Bot widget» (pre-existing in the
  fork; not part of this change).

## Tests

- JVM (`relay-agent`): `org.relaychat.agent.home.*` — `HomeVectorsTest` (all 47 accepted cases of
  `src/test/resources/home/home-vectors.json`, the server's file, `SOURCE` holds its hash), `HomeContentTest`
  (templates, stamp in both languages, ops, size buckets, states, links), `HomeStoreTest` (list, 304, 404, 401,
  offline, events, person delete, optimistic taps, offline queue across a relaunch, lost answers counted once,
  rejected and rate-limited actions, expiry) over `FakeHomePlugin`.
  `cd relay-agent && GRADLE_USER_HOME=~/relay-builds/relay-android/gradle-home ./gradlew --no-daemon --max-workers=2 test --tests 'org.relaychat.agent.home.*'`
- Emulator (Mojo, AVD `relay-hw-api36`, API 36, Pixel launcher; mmdev user `widgets`, bot `agent-browser`), screenshots
  in `~/relay-builds/home-widgets/android-shots/` (on the build Mac):
  - HOME-A1 chat button → pin dialog with the medium preview → placed: `01-bot-dm`, `02-pin-dialog`, `03-placed-medium`.
  - Settings › Home Screen Widgets → sheet → pin: `04-settings`, `05-settings-list`, `06-settings-sheet`,
    `07-pin-scoreboard`, `08-two-widgets`; Delete from the sheet (gone on the server): `33-list`, `34-sheet`, `35-deleted`.
  - HOME-A2 configuration (pencil → list → choose): `16-longpress`, `18-config-activity`, `19-after-config`.
  - HOME-A3 every template (stat, two progress, two notes, list, scoreboard) × small/medium/large on the final build,
    light and dark: `final-{light,dark}-<card>-SM.png` (small 2×2 above medium 4×2) and `-L.png` (large 4×4). Earlier
    iterations: `m1-*`, `m2-*`, `dark-*`, `22-large-stat`.
  - HOME-A4 bot PATCH: Relay in the background → widget in ~1 s (`14-bot-patch-background`); process killed → the job
    pulls it (`15a-killed-before-job`, `15-job-after-kill`).
  - HOME-A6 scoreboard: + ×3 → 6 : 2 on the widget and the server within 1 s (`09-score-tapped`); offline (iptables)
    + → shown at once, one op queued, server unchanged; online ↻ → server updated, queue empty (`10-offline-tap`,
    `11-online-again`).
  - HOME-A8 tap opens the bot chat, warm and from a killed process; back lands on the chat list (`13-tap-opens-chat`,
    `31-tap-cold`, `32-back-after-tap`).
  - HOME-A9 bot removes the card → «Widget removed»; the same slug re-posted → the widget shows it again
    (`23-test-card`, `24-removed`, `25-reposted`).
  - Signed out → «No access · Sign in to Relay» on every widget; signed in again → cards back (`28-signed-out-*`,
    `29-signed-in-again`). Stale stamp (`stale_after` 60 s): `30-stale`.

- Review fixes (follow-up commit), re-checked on the emulator: 8 fast + taps → +8 on the server (`r10`, `r11`); 55
  taps offline → 55 queued, online ↻ → 50 sent, the other 5 after the server's 10 s window (`r12`, `r13`); a 2×2 with
  the scoreboard is small, no ± (`r1`, `r10`); passcode lock → «Unlock Relay to see this widget» on every widget, unlock
  → values back (`r14-locked`, `r15-unlocked`); a 60 s `stale_after` turns orange by the alarm alone, nothing touched
  (`r16-fresh`, `r17-stale-by-alarm`).

### Not tested

- The manual-steps dialog (the Pixel launcher can pin); launchers other than Pixel; API < 31 (single RemoteViews
  path, size from options); Russian widget words on a device (Relay for Android is English-only; the stamp's Russian
  is JVM-tested); the «Ask a bot» and «no Home Screen widgets» states on a device (rules JVM-tested); the passcode
  wait before a tap opens the card; two accounts; a 30-minute job firing on its own (forced with
  `cmd jobscheduler run -f`). The chat button was verified before its URL check became exact
  (`HomeWidgetRules.parseAdd`, JVM-tested); the recheck on the final build was cut short. The midnight rollover by the
  alarm (the same mechanism as the stale moment, checked); `onRestored`; the logout race (JVM-tested on the store).
- The emulator was a new AVD `relay-hw-api36` (`~/relay-builds/home-widgets/avd/` on Mojo): `relay-api36` was already
  running for another task on port 5600, and a second instance of an AVD needs every instance read-only.
