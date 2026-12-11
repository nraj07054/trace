<div align="center">

<img src="website/apple-touch-icon.png" width="72" alt="">

# Trace

**Every rupee leaves a trace.**<br>
A small, private expense tracker for Android. Log a spend from your lock screen in about three taps.

<a href="https://play.google.com/store/apps/details?id=com.homeboundlabs.trace"><img src=".github/readme/play.svg" height="44" alt="Get it on Google Play"></a>&nbsp;
<a href="https://nraj07054.github.io/trace/"><img src=".github/readme/website.svg" height="44" alt="Website"></a>&nbsp;
<a href="https://ko-fi.com/hey_nikhilraj"><img src=".github/readme/coffee.svg" height="44" alt="Buy me a coffee on Ko-fi"></a>

<img src="website/img/home-v2.jpg" width="200" alt="Home: the week as a chart, with your streak, lend &amp; borrow and goals">&nbsp;&nbsp;
<img src="website/img/add.jpg" width="200" alt="Adding an expense with the keypad">&nbsp;&nbsp;
<img src="website/img/categories.jpg" width="200" alt="Categories, including your own">

</div>

Built with Kotlin, Jetpack Compose and Room.

## Features
- **Home:** weekly, monthly, 6-month and yearly stacked-bar chart with a spring animation, category filters and recent expenses. Tap any expense to edit or delete it.
- **Add expense:** keypad entry, category, note and date.
- **Lock-screen quick-add:** a small notification and a Quick Settings tile open the add box over the lock screen, with no unlock needed. A launcher shortcut does the same from the home screen.
- **Voice add:** tap the mic and say "50 for vada pav". Trace fills in the amount, the note and the category. Speech is recognised on the phone (Android 12+ with an offline language installed); nothing is sent anywhere.
- **Insights:** highlights, what changed from last month, and monthly budgets per category.
- **Habits:** a logging streak (logging an expense or "nothing spent" both count; one missed day a week is forgiven), no-spend days, and a month calendar.
- **Lend & borrow:** a personal ledger of who owes whom, with partial repayments, settle up and due-day reminders. It never counts as spending.
- **Payment requests:** a friendly card for WhatsApp with a branded UPI QR (amount filled in), or a full-screen QR to scan in person. Your UPI ID stays on the phone.
- **Savings goals:** jars that fill as you put money aside.
- **Clink lab (prototype):** in Settings → Labs. Two phones split a bill by knocking together: the payer starts the bill, each friend clinks to join, the payer taps Cheers and a second clink gives everyone their share. The phones talk with a short chime and the motion sensor, so it works without internet. Nothing is saved yet; it is for testing on real phones.
- **Monthly recap:** a shareable card with the month's total, top categories and habits.
- - **Custom categories**, currency choice (₹ $ € £), and a friendly first-run onboarding and permissions screen.
- **Dark mode:** light, dark or match the phone. Switching to dark plays a sunset (night comes down from the top); switching back plays a sunrise. In dark mode the Home chart becomes a smooth line graph.

**Private by design:** no account, no bank login. The app has no internet permission at all; everything is stored on your phone.

## Build
Requires JDK 21 (Android Studio's bundled JBR works).
```
./gradlew assembleRelease     # app/build/outputs/apk/release/app-release.apk
./gradlew bundleRelease       # app/build/outputs/bundle/release/app-release.aab (Google Play)
./gradlew testDebugUnitTest   # unit tests
```
Release builds are signed with the upload key in `keystore.properties` when it exists, and with the debug key otherwise.

## Project layout
```
app/src/main/java/com/homeboundlabs/trace/
  clink/        clink-to-split prototype: chime encoder and decoder, knock detection, split rules
  data/         Room database, repository, preferences
  quickadd/     lock-screen notification, tile, quick-add screen, voice input
  ui/           Compose screens: home, add, insights, onboarding, permissions, settings
app/schemas/    Room schema history (used for migrations)
website/        nraj07054.github.io/trace (published by .github/workflows/pages.yml)
```

## Support

<div align="center">

Trace is free, with no ads and no sign-up.<br>
If it helps you, a coffee keeps it going.

<a href="https://ko-fi.com/hey_nikhilraj"><img src=".github/readme/coffee.svg" height="44" alt="Buy me a coffee on Ko-fi"></a>

</div>

## License

Trace is free software, licensed under the [GNU General Public License v3.0](LICENSE).
You can use, study, change and share it; if you distribute a modified version, it must stay open source under the same licence.

Copyright © 2026 Nikhil Raj
