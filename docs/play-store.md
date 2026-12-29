# Publishing on Google Play

Everything the store asks for is prepared here. Policies change, so compare with Play Console when you fill in the forms.

## Before the first upload

- [ ] Choose the account type. New personal accounts must run a closed test with at least 12 testers for 14 days
      in a row before production ([details](https://support.google.com/googleplay/android-developer/answer/14151465)).
- [ ] Check that the name "Hussarr" is free, on Play and as a trademark.
- [ ] Use a public address of `PRIVACY.md` as the privacy policy in Play Console.
- [ ] Decide on the application id. `app.hussarr` can never change after the first upload.
- [ ] Create an upload key, fill in `keystore.properties` (see the README) and keep a copy of both somewhere safe.
      Use Play App Signing. An install from Play and one signed with another key can't update each other.
- [ ] Without a computer for building: store the key as the repository secrets `UPLOAD_KEYSTORE` (base64) and
      `UPLOAD_KEYSTORE_PASSWORD`, then start **Actions > Play bundle**. The key must have the alias `upload`.
- [ ] Or on your own computer: `./gradlew bundleRelease` → `app/build/outputs/bundle/release/app-release.aab`

```bash
keytool -genkeypair -v -keystore upload.jks -alias upload -keyalg RSA -keysize 4096 -validity 10000
```

## App access: how the reviewer gets in

Without a server the app would be empty, so it has a demo mode. Under "App access", choose that all or some
functionality is restricted, and paste these instructions:

> The app is a remote control for software on the user's own home server, so there is no account to sign in to.
> To see every feature without a server: open the app and tap "Try the demo" at the bottom of the first page.
> All pages are then filled with invented data. "End" on the first page leaves the demo.

## Tips and donations

The support page shows a tip link only in builds that ask for it, so a normal build for Play has none:

```bash
./gradlew assembleRelease -Pdonations   # GitHub: with the link from hussarr.donationUrl
./gradlew bundleRelease                 # Google Play: without it
```

- Play's [payments policy](https://support.google.com/googleplay/android-developer/answer/9858738) generally forbids
  leading users to other ways of paying. Its [FAQ](https://support.google.com/googleplay/android-developer/answer/10281818)
  exempts a tip when all of it goes to the creator and the user gets nothing digital for it, not even a badge.
- A link may therefore be allowed, but apps have been rejected over donation links. Publish without it first, and
  add it in a later update if you want to try. `hussarr.sourceUrl` counts as well if the page behind it asks for tips.
- The other way is tips through Play Billing. That needs products in Play Console and a library that is not open source.
- Never reward a tip with features, badges or icons.

## Store listing

Default language: English (United States). Hungarian is an additional translation.


Texts and graphics are in `fastlane/metadata/android/` in English and Hungarian: title, descriptions, release notes,
icon (512 × 512), feature graphic (1024 × 500) and phone screenshots (1080 × 2160). The screenshots show invented
titles and drawn pictures. Keep it that way: no real posters, and no copyrighted names in download lists.

Category: Tools. Describe the app as a remote control for the user's own server.

## Data safety: suggested answers

| Question | Answer | Why |
| --- | --- | --- |
| Does the app collect or share user data? | No | Nothing reaches the developer, and there are no analytics or ad SDKs |
| Is all data encrypted in transit? | No, if the form asks | The user can enter an `http://` address |
| Can users ask for deletion? | Not applicable | Nothing is stored outside the phone; uninstalling removes it |

You sign for these answers, so check them against Google's current definitions of "collect" and "share".

## Other declarations

- Ads: none. Target audience: 18 and over is the simplest; the app is not made for children.
- Content rating: utility, no user-generated content of its own, no sharing between users.
- Government, financial and health features: none.

## Permissions

| Permission | Used for |
| --- | --- |
| `INTERNET`, `ACCESS_NETWORK_STATE` | Talking to the user's servers |
| `POST_NOTIFICATIONS` | Optional notifications, asked for when they are turned on |
| `USE_BIOMETRIC` | Optional app lock |
| `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED` | Added by WorkManager for the periodic check, and by the video player |

No access to photos, files, location, contacts or accounts on the phone.

## Security warnings to expect

The pre-launch report may point out plain HTTP and trust in certificates the user has installed. Both are deliberate:
services on a home network often have no public certificate. The app warns about `http://` where the address is entered,
and accepts a self-signed certificate only after the user has approved its fingerprint.

## Every release

1. Raise `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Add `changelogs/<versionCode>.txt` for each language, at most 500 characters.
3. Check the [target API level](https://support.google.com/googleplay/android-developer/answer/11926878) Play requires. The app targets 36.
