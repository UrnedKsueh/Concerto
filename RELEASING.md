# Releasing Concerto

A checklist for publishing a version on GitHub.

## 1. Prepare

1. Update `versionName` and increase `versionCode` in `app/build.gradle`.
2. Move the `[Unreleased]` entries in `CHANGELOG.md` under the new version and date.
3. Add the release to `WhatsNew.RELEASES` in `WhatsNew.kt`, newest first, with the same code as `versionCode`. This is the text people see after an update, and it works offline.
4. Confirm the build and tests pass: `./gradlew :app:assembleRelease :app:testDebugUnitTest`.
5. Follow the checks in `docs/ORIGINALITY.md` (name search, dependencies, assets).

## 2. Sign

Create a keystore once and keep it private:

```sh
keytool -genkeypair -v -keystore concerto.jks -keyalg RSA -keysize 2048 -validity 10000 -alias concerto
```

- Back up the keystore and passwords somewhere safe. If you lose them, existing users cannot update without uninstalling.
- Never commit the keystore. `.gitignore` excludes `*.jks` and `*.keystore`.
- Sign the release APK with the same key every time. Android Studio's **Build > Generate Signed Bundle / APK** does this, or use `apksigner` from the SDK build-tools.

Verify the result:

```sh
apksigner verify --print-certs Concerto-1.x.apk
sha256sum Concerto-1.x.apk
```

## 3. Publish

1. Commit, then tag: `git tag v1.x && git push origin v1.x`.
2. On GitHub choose **Releases > Draft a new release**, pick the tag, and paste the changelog entry as the notes.
3. Attach the signed APK and put its SHA-256 checksum in the notes.
4. Publish. **Help > Check for update** in the app opens the latest release page.

Do not attach the keystore or any file containing passwords.
