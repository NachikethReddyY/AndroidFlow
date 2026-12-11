# Install AndroidFlow on your phone

These steps are written for doing everything on the phone itself. You need Android 14 or newer on an arm64 phone, and a Wi-Fi connection for the model download.

## 1. Download the APK

1. Open the AndroidFlow **Releases** page on GitHub in your browser.
2. Tap the newest release and download `AndroidFlow-<version>.apk`.

## 2. Allow the install

1. When Android asks, allow installs from your browser (or from the Files app, if you downloaded through it).
2. Open the downloaded APK from the notification or the Downloads folder and tap **Install**.

## 3. Open the app and grant permissions

1. Open **AndroidFlow**.
2. Allow **microphone** access. Dictation cannot work without it.
3. Allow **notifications**. The app uses one to show download progress and status.

## 4. Download the recommended model pack

1. Stay on Wi-Fi. The model pack is large.
2. Tap the button to download the recommended pack. The app picks the pack that fits your phone's RAM (see the table in the [README](../README.md#models-by-phone-ram)).
3. Wait for the download to finish. Each file is checked automatically.

## 5. Allow restricted settings (Android 13 and newer)

Android blocks accessibility services from apps that were not installed from the Play Store, until you allow them.

1. Open **Settings → Apps → AndroidFlow**.
2. Tap the **⋮** menu at the top right.
3. Tap **Allow restricted settings** and confirm with your PIN or fingerprint if asked.

If the option is not in the menu, the phone has not restricted the app. Go on to the next step.

## 6. Turn on the accessibility service

The floating bubble is drawn by an accessibility service, so AndroidFlow needs to be enabled there.

1. Open **Settings → Accessibility**.
2. Under the installed services list, tap **AndroidFlow**.
3. Turn it on and confirm.

## 7. Dictate

1. Tap any text field, such as a message box or search bar. Gboard or your usual keyboard can stay as it is.
2. Tap the AndroidFlow bubble.
3. Speak. The cleaned-up text is inserted into the field.

The bubble floats over other apps, so you can dictate anywhere you can type.

## Troubleshooting

**The bubble does not show.**
- Check that AndroidFlow is turned on under **Settings → Accessibility** (step 6).
- If it still does not appear, make sure step 5 was done. On Android 13 and newer, the service stays off until restricted settings are allowed.
- Make sure no other app is covering the bubble, then open AndroidFlow again and retry.

**Text is not inserted.**
- Some apps do not accept inserted text. Tap the **Copy** card that appears after dictation and paste the text yourself.
- Tap the text field again so it has focus before you tap the bubble.

**The first dictation is slow.**
- This is normal. The models load into memory the first time they are used. Later dictations are much faster.
- If the phone has been busy with other apps, close some of them to free RAM.

**The download failed or stalled.**
- Check the Wi-Fi connection and tap the download button again. Each file is checked against its SHA-256 hash, so a damaged download is rejected rather than used.

## Updating AndroidFlow

Install the new APK over the old one, the same way as the first install. Your models and dictionary are kept.

The install only works if the new APK is signed with the **same key** as the installed one. Android refuses an update signed with a different key, and you would have to uninstall first, which deletes the app's data.

- Release APKs published by this project's CI are signed with the project's release key when the repository has the signing secrets set up.
- Without those secrets, CI builds are signed with the debug key. Those builds cannot update a release-signed install.

### Setting up CI signing (for maintainers)

Create a keystore once, keep it safe, and add it to the repository secrets:

```sh
keytool -genkeypair -v -keystore release.jks -alias androidflow \
  -keyalg RSA -keysize 4096 -validity 10000
```

Add these repository secrets under **Settings → Secrets and variables → Actions**:

| Secret | Value |
|---|---|
| `ANDROIDFLOW_KEYSTORE_BASE64` | The keystore encoded as one line: `base64 -w0 release.jks` |
| `ANDROIDFLOW_STORE_PASSWORD` | The keystore password |
| `ANDROIDFLOW_KEY_ALIAS` | The key alias, for example `androidflow` |
| `ANDROIDFLOW_KEY_PASSWORD` | The key password |

Keep a backup of `release.jks` and its passwords somewhere private. If the key is lost, installed copies can never be updated and users must uninstall first. Do not commit the keystore; the repository ignores `*.jks` and `signing/`.

To sign local builds, put the same values in `signing/keystore.properties` (keys `STORE_FILE`, `STORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`), or export them as `ANDROIDFLOW_STORE_FILE`, `ANDROIDFLOW_STORE_PASSWORD`, `ANDROIDFLOW_KEY_ALIAS` and `ANDROIDFLOW_KEY_PASSWORD`.
