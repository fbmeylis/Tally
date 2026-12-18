# Hasap

A minimalist debt wallet for Android. Pick a person from your contacts, record
what they owe you or what you owe them, and see everyone ranked by amount with
the totals on top.

## Get the APK without installing anything

1. Create a free account at github.com and make a new empty repository.
2. Upload everything in this folder to it (keep the folder structure,
   including the hidden `.github` folder).
3. Open the repository's **Actions** tab. A run called "Build APK" starts by
   itself and takes about three minutes.
4. When it turns green, open **Releases** on the repository page and download
   `Hasap.apk` on your phone. Open it and allow the install.

## Or build it on a computer

Open this folder in Android Studio and press Run, or run
`./gradlew assembleRelease`. The APK lands in
`app/build/outputs/apk/release/app-release.apk`.

## Features

- Each debt has its own currency (euro, dollar, TMT, zloty, Turkish lira, or any
  code you type). "All converted" shows everything in the currency you pick,
  using daily rates from ExchangeRate-API.
- Daily automatic backup at a time you choose, to a file you pick once
  (choose Google Drive in the picker).
- Share one person's balance and history through any app.
- Follows the phone's colours on Android 12+, with light and dark mode.
- English, Turkish and Turkmen.
- Payment capture: reads the payment notifications of Google Wallet, Yapı Kredi
  and Bank Pekao (after you allow notification access) and turns each into an
  expense in the matching account. The category is guessed from the notification
  text (`CAT_RULES` in `index.html`), shown on each payment waiting for review,
  and changeable with one tap; a change is remembered for that place.

## Home screen widgets

Six kinds, added from Settings > **Add home screen widget** or from the
launcher's widget list:

| Widget | Size | Shows |
| --- | --- | --- |
| Hasap | 4x4 | Section tabs, the balance, everyone in a scrolling list |
| Hasap mini | 2x2 | One balance on a colour block |
| Hasap quick add | 4x2 | The balance, your last three people and accounts; a tap opens the add form |
| Hasap total | 4x1 | The People balance across one row |
| Hasap top | 4x2 | The biggest balances, ranked; taller shows more |
| Hasap spending | 4x2 | This month's expenses from your accounts, by category |

They share one section, currency, sort order and hide-amounts setting, and
follow the colour set chosen in the app (Android 12+).

`WidgetShotsTest` draws every widget with Android's own layout code on the
build machine. Each build pushes the pictures to the `widget-shots` branch.
A branch named `try/...` builds and draws the widgets without publishing a
release.

## Where your data lives

- On the phone, in the app's private storage.
- Android's built-in backup copies it to your Google account automatically
  (Settings > Google > Backup must be on), so it returns when you reinstall
  or change phones.
- Settings > **Back up to Google Drive** saves a file wherever you choose in
  the system picker, Drive included. **Restore from backup** reads it back.
- Settings > **Send summary to Google Keep** creates a Keep note with every
  balance. Keep has no way for apps to sync data both ways, so this is a
  one-way snapshot.

## Notes

- Contacts are chosen through Android's own contact picker, and the number
  you pick is saved for WhatsApp sharing. For people without a saved number the
  app asks once for the contacts permission to find the number by name. It uses
  the internet only to download exchange rates.
- `app/tally.keystore` signs every build with the same key, which lets a new
  build install over the old one without losing data. Its password is in
  `app/build.gradle`; replace both if you ever publish the app.
- The whole interface is `app/src/main/assets/index.html`. The widgets are
  `HasapWidget.java` (layout and data) and `WidgetArt.java` (the drawn figures).
- Figures and headings are set in Anybody by Tyler Finck (SIL Open Font License,
  see `app/src/main/assets/fonts-license.txt`).
