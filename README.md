# Message Killer

Message Killer is a **companion app** for Google Messages (or Samsung Messages)
that gets political ads, campaign fundraising texts, and other unsolicited
donation requests out of your way. It doesn't replace your messaging app, so
RCS chat keeps working.

- **Live filter:** when a political text arrives, Message Killer cancels its
  notification and files a copy in its **Spam folder**.
- **Cleanup:** on demand, or with a daily reminder, it finds political texts in
  your SMS inbox, saves them to the Spam folder, and deletes them from the
  inbox.
- **Spam folder:** every filtered text is kept for **90 days** along with the
  reasons it was flagged. "Not spam" removes it and allow-lists the
  sender. **Export** (download icon) saves everything to your Downloads
  folder as JSON and CSV.
- **Confidence colors:** every flagged text is tagged Unsure (yellow, score
  under 4), Likely (orange, 4–6) or Certain (red, 6+). The review screen and
  the Spam folder list the least sure first (newest first within each), so
  likely mistakes are on top; the Spam folder can switch to newest first.
- **Preview:** before any delete, you see exactly which texts will go. The
  shield button on any text **allows that sender** (their texts stay, and are
  never filtered again).
- **Categories:** Political, Commercial (sales & promotions), and Phishing /
  scams, each with an on/off switch (Filter settings). The Spam folder can be
  filtered by category. Commercial and phishing texts are judged one message
  at a time; only political senders get flagged wholesale.
- **Flagged senders:** once a number sends one political text, everything
  else from that number is filtered too (except verification codes, bank/card
  alerts, and pharmacy/order/appointment notices). The list is rebuilt on
  every full rescan, so a wrongly flagged sender un-flags itself.
- **Prune old messages:** deletes texts older than 90 days from
  conversations you never replied to (never contacts, allowed senders, or
  group chats), after a per-sender preview. Copies go to the Spam folder as
  "Old messages" for 90 days.
- **Restore:** deleted texts that no longer count as spam under the current
  rules are listed on the home screen and can be put back in your inbox; any
  deleted text can also be restored from its Spam folder entry. "Allow
  sender" undoes this. The list is viewable and exportable under *Filter
  settings → Flagged senders*.
- **Spam over time:** the chart icon on the home screen shows spam per
  month as stacked bars (political / commercial / phishing), with totals
  and a month-by-month table. Monthly counts are kept after texts leave the
  Spam folder, so the history keeps growing past 90 days.
- **Wrong-number scams:** add your first name and nicknames under *Filter
  settings → Your names* (your phone's profile name is offered). A text from
  an unknown number that greets you by any other name ("Hi Anna", "Diane are
  u getting this") is filtered as a scam.
- **Last scan details** (*Filter settings*): the newest 50 texts the last
  scan checked, with each one's score and the rules that fired; exportable
  as JSON for analysis.
- **STOP replies (optional):** the review screen before deleting has a
  "Reply STOP before deleting" switch. It replies once to each sender whose
  texts carry an opt-out footer, with the word the footer asks for (STOP, END,
  STOPALL); tap the stop sign on a text to skip that sender. Replies go out
  while Message Killer briefly holds the SMS role, so they don't appear in your
  Messages threads. *Filter settings → STOP replies* lists every sender you
  replied to; anyone who texts again afterwards (other than an "unsubscribed"
  confirmation) is highlighted with what they sent. *Spam over time* charts
  STOP replies per month. Each sender's record keeps the text that prompted
  your reply, the reply and when the phone network confirmed it, and every text
  after it, split at the 10 business days the FCC gives senders to comply. A
  violator's record can be copied and comes with where to report it (7726,
  the FCC, the FTC, the Washington Attorney General).
- **Contacts are never filtered:** with Contacts access, texts from anyone in
  your contacts (including synced Google contacts) are never silenced or
  deleted. Other allowed senders can be viewed and removed under *Filter
  settings → Allowed senders*.

> **Status:** MVP / prototype. See [`plan.md`](plan.md) for the roadmap and
> the technical evaluation.

## Platform support

| Platform | Live filter | Spam folder | Delete from inbox |
|----------|-------------|-------------|-------------------|
| Android  | Yes (notification access) | Yes, 90 days | Yes, with one tap per cleanup (Message Killer is briefly the default SMS app) |
| iOS      | Planned: new texts from unknown senders → Junk only | No | No |

## How it works (Android)

1. **Classify:** on-device rules score each text, looking for fundraising
   platforms (ActBlue, WinRed), donation asks ("chip in", "2X-matching every
   gift"), deadline pressure ("end-of-quarter deadline"), politicians
   introducing themselves ("It's Sherrod Brown."), party, election and
   office terms, and bulk-text "Reply STOP" / "Stop2End" footers. A text is
   filtered at a score of 3; from a sender who isn't a contact, an opt-out
   footer alone is enough (no friend or contractor writes one). Verification
   codes, bank alerts, prescriptions, appointments and service notices
   (outages, flights, school closures) are never filtered. You can add your own
   keywords and allowed senders. Nothing leaves the phone.
2. **Silence (live filter):** a notification listener reads incoming message
   notifications. If a text is political, it cancels the notification and
   files a copy in the Spam folder. Your phone may still buzz once before the
   notification is removed.
3. **Clean up:** Android only lets the *default SMS app* delete texts. When
   you tap **Scan now** (or the daily reminder) and confirm on the review screen:
   1. Message Killer files the political texts in your inbox.
   2. It asks to become the default SMS app for a moment.
   3. It deletes those texts.
   4. It opens Google Messages, which offers **Set default SMS app** (the same
      one-tap system dialog) to take the role back. Android only lets an app
      request the SMS role for itself; *Default apps* is the fallback.

   RCS chats can be silenced but not deleted, because Android doesn't give
   other apps access to them.

## Versions

The app version (e.g. `0.16.0 (build 42)`) is shown at the bottom of the home
screen and in the release title. It's a semantic version from `pubspec.yaml`,
bumped on every published build.

## Requirements

- [Flutter SDK](https://docs.flutter.dev/get-started/install) (stable channel,
  3.x) with Dart 3
- Android Studio or the Android command-line tools (Android SDK 34+), JDK 17
- An Android phone running Android 10 (API 29) or newer
- USB debugging turned on for the phone
  (Settings → About phone → tap *Build number* 7 times → Developer options →
  *USB debugging*)

Check your setup with:

```bash
flutter doctor
```

## Install the prototype on your phone (no computer needed)

Each push to `main` builds an APK automatically (GitHub Actions →
[`android-prototype.yml`](.github/workflows/android-prototype.yml)) and posts
it to the rolling **prototype** release. On your Android phone, open this link
in the browser:

**https://github.com/mckoss/message-killer/releases/download/prototype/message-killer.apk**

1. Download the file, then tap it in the notification or in *Files → Downloads*.
2. The first time, Android will ask you to allow your browser to
   *install unknown apps*. Allow it, then go back and tap **Install**.
3. If Play Protect warns about an unrecognized app, tap *More details →
   Install anyway*.
4. To update later, open the same link again and install over the old version.
   Builds are signed with a fixed prototype key (see
   `android/prototype-signing/`), so updates keep your Spam folder and
   settings.

The release page with build notes is
<https://github.com/mckoss/message-killer/releases/tag/prototype>. To build a
branch that isn't `main`, go to *Actions → Android prototype APK → Run
workflow* and pick the branch.

> Development branches (`ccr-*`) also publish to this link, so it always has
> the newest build.

## Building from source

```bash
git clone https://github.com/mckoss/message-killer.git
cd message-killer
flutter pub get
```

### Run on a connected Android phone

```bash
flutter devices          # confirm the phone is listed
flutter run              # debug build, hot reload enabled
```

### Build and install a release APK

```bash
flutter build apk --release
adb install -r build/app/outputs/flutter-apk/app-release.apk
```

You can also copy the APK to the phone and open it there. You will have to allow
installing apps from that source.

### First launch on the phone

1. **Allow access to your texts and contacts** (SMS and Contacts permissions;
   contacts are never filtered). If the switch is greyed
   out ("Restricted setting"), open *App info → ⋮ → Allow restricted
   settings*, then try again. Sideloaded apps on Android 13+ need this.
2. **Turn on the live filter:** tap *Open*, choose Message Killer, and allow
   notification access. This step may also need "Allow restricted settings".
3. Tap **Scan now**, review the list, then tap **Delete**. When asked, choose Message Killer
   as the default SMS app. Then tap **Switch back**: Google Messages opens;
   tap **Set default SMS app** and confirm.
4. Optional: turn on **Daily cleanup reminder**.
5. Use **Filter settings** (top right) to add keywords, allow senders, or paste
   a text to see whether it would be filtered.

> **Tip:** Back up your messages before the first cleanup (for example with
> Google One backup). Deleted texts are kept in the Spam folder for 90 days,
> but restoring them to the inbox isn't built yet.

## Project structure

```
message-killer/
├── lib/                             # Flutter UI
│   ├── main.dart
│   ├── native_api.dart              # typed wrapper around the platform channel
│   ├── format.dart
│   └── screens/
│       ├── home_screen.dart         # setup, live filter, cleanup, daily toggle
│       ├── cleanup_flow.dart        # scan → default-app switch → delete → switch back
│       ├── spam_folder_screen.dart  # 90-day Spam folder + detail
│       ├── stats_screen.dart        # spam per month, stacked by category
│       └── settings_screen.dart     # keywords, allow list, "test a message"
├── android/app/src/main/kotlin/com/mckoss/message_killer/
│   ├── Classifier.kt                # rules engine (plain JVM, unit-tested)
│   ├── SpamStore.kt                 # SQLite Spam folder, 90-day retention
│   ├── MessageNotificationListener.kt  # live filter
│   ├── SmsInbox.kt / Cleanup.kt     # read, scan, delete
│   ├── DailyCleanupJob.kt           # daily scan + reminder notification
│   ├── DefaultSmsComponents.kt      # components Android requires of an SMS app
│   ├── Notifications.kt / AppSettings.kt
│   └── MainActivity.kt              # platform channel, permissions, role request
├── android/app/src/test/…/ClassifierTest.kt
├── test/                            # Dart unit + widget tests (fake native API)
├── README.md
└── plan.md
```

## Development

```bash
flutter analyze                                 # static analysis / lints
flutter test                                    # Dart unit + widget tests
(cd android && ./gradlew :app:testDebugUnitTest)  # classifier tests
dart format .                                   # formatting
```

## Privacy

- All classification happens on the device by default.
- Spam folder copies are stored only in the app's private storage on your
  phone and are purged after 90 days.
- Any future cloud/LLM classification will be strictly opt-in and clearly
  labeled.

## Disclaimer

Message Killer deletes data from your phone. Use it at your own risk and keep
a backup. It is meant for personal, sideloaded use. Publishing to Google Play
would need Google's SMS-permission approval (see `plan.md`).

## License

TBD.
