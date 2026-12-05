# Tally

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
   `Tally.apk` on your phone. Open it and allow the install.

## Or build it on a computer

Open this folder in Android Studio and press Run, or run
`./gradlew assembleRelease`. The APK lands in
`app/build/outputs/apk/release/app-release.apk`.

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

- Contacts are chosen through Android's own contact picker, so the app asks
  for no permissions at all.
- `app/tally.keystore` signs every build with the same key, which lets a new
  build install over the old one without losing data. Its password is in
  `app/build.gradle`; replace both if you ever publish the app.
- The whole interface is `app/src/main/assets/index.html`.
