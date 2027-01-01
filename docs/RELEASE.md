# Release a DOT APK from GitHub

Run [Release DOT APK](https://github.com/1227akash/Dot-The-Assistant/actions/workflows/release-apk.yml) on `main`. No push or tag starts a release automatically.

1. Select **Run workflow → main → test** to run unit tests and assemble a production APK without keys. This mode never uploads or publishes an APK.
2. In **Settings → Secrets and variables → Actions → Secrets**, create repository secrets using the original DOT release keystore.

| Secret | Value |
| --- | --- |
| `DOT_KEYSTORE_BASE64` | Original .jks or .keystore file encoded as a single Base64 line |
| `DOT_KEYSTORE_PASSWORD` | Keystore password |
| `DOT_KEY_ALIAS` | Signing alias, defaults to `dot` |
| `DOT_KEY_PASSWORD` | Key password, defaults to the store password |

On Windows, replace the example path and run in PowerShell to copy the encoded key to the clipboard. Paste only into the GitHub secret field, then clear the clipboard. Keep the original file and passwords backed up privately.

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("C:\Keys\dot-release.jks")) | Set-Clipboard
```

3. Check `versionName` and `versionCode` in `app/build.gradle.kts`. Increase both before each subsequent release. The workflow reads the resulting APK version, so 3.6.0 produces tag `v3.6.0`, `DOT-v3.6.0.apk` and `DOT-v3.6.0.apk.sha256`.
4. Choose **draft** to review the files on GitHub Releases. Install the signed APK over the previous production version on a test device. Edit the draft and choose **Publish release**. Alternatively **publish** creates a public release directly. Existing tags and releases are never overwritten.

The signer defaults to the verified public certificate of v3.5.3 (`d8597f4d9fa11a3d1b443eff7e52df1934cf1852d847ac6ebf4b65952b90162c`). If the key is missing, recover it from your previous build machine or backup. The certificate alone cannot sign an update. DOT Precision and DOT Capture are separate test packages.

Only if deliberately starting a new signing identity, set the repository **variable** `DOT_SIGNER_SHA256` to the new certificate's SHA-256 fingerprint from `keytool -list -v -keystore <path> -alias <alias>`. Previous installations signed by another key cannot update directly. Warn users about migration and data loss before publishing.
