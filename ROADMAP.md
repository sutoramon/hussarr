# Hussarr release roadmap

These are proposed milestones. Dates and distribution channels remain open.
The [changelog](CHANGELOG.md) records implemented changes.

## 1. Prepare a test build

- [ ] Verify first launch and the demo on Android 8 and a current Android device in English and Hungarian.
- [ ] On test servers, exercise offline recovery, denied permissions, a cancelled upload and switching networks.
- [ ] Check that the release links in gradle.properties work for someone without repository access.
      While the repository is private, omit the private source link from the public build or supply a public source URL.
- [ ] Decide where testers obtain a signed build and its corresponding source. Test updating without losing settings.

## 2. Make distribution reproducible

- [ ] Update versionCode and versionName in app/build.gradle.kts, both README version badges and CHANGELOG.md.
- [ ] Run the [build checks](CONTRIBUTING.md) and review lint results. Check the history for secrets,
      personal addresses and private infrastructure details. Review third-party notices and the [privacy policy](PRIVACY.md).
- [ ] Build from the reviewed commit. For Google Play use [the Play checklist](docs/play-store.md) and the manual
      Play bundle workflow. For direct APK distribution verify the signing certificate with Android SDK apksigner,
      record the SHA-256 checksum and verify installation. Keep the signing key private.
- [ ] After publication, test the download without signing in to GitHub. Replace the beta contact with the verified
      release link on both [site pages](site/README.md). Check that old links still work.

## 3. Learn from the first users

- [ ] Group reports by service and server version. Turn recurring failures into regression tests.
- [ ] Collect integration requests with a concrete use case and a public API reference.
      Prioritize the most common tasks that can be tested and maintained.
