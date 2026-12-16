# LauncherZ permanent release signing key

This procedure creates the one permanent signing key used for every production LauncherZ APK. Do this once. Do not regenerate the key for routine releases.

## Important

- Keep the `launcherz-release.jks` file and its passwords private.
- Keep at least one encrypted/offline backup in a place you control.
- Never commit the keystore, Base64 text file, or passwords to this public repository.
- Never paste the keystore or passwords into chat, issues, pull requests, or workflow logs.
- If the keystore is lost, future APKs may no longer be able to update installations signed with it.

## Create it on Android with Termux

1. Open Termux and install the Java keytool package:

   ```sh
   pkg update
   pkg install openjdk-17
   ```

2. Download/clone this repository, or copy the script `scripts/create-launcherz-keystore.sh` into a private folder in Termux.
3. Run:

   ```sh
   bash scripts/create-launcherz-keystore.sh
   ```

4. When keytool prompts for the keystore password, enter a strong password and confirm it. Record it privately. Complete the certificate identity prompts; they are certificate metadata.
5. The script creates:
   - `launcherz-release.jks` — the permanent signing key.
   - `launcherz-keystore.base64.txt` — the Base64 representation for GitHub.

The alias is `launcherz-release`. For this JKS keystore, keytool may prompt for a separate key password. Record that value too. If keytool asks to use the same password as the keystore, that is acceptable; enter the same password and use it for both GitHub password secrets.

## Add GitHub Actions secrets

Open [LauncherZ Actions secrets](https://github.com/suksesjt12-source/LauncherZ/settings/secrets/actions) and create these repository secrets:

| Secret name | Value |
| --- | --- |
| `LAUNCHERZ_KEYSTORE_BASE64` | Entire one-line contents of `launcherz-keystore.base64.txt` |
| `LAUNCHERZ_KEYSTORE_PASSWORD` | Keystore password |
| `LAUNCHERZ_KEY_ALIAS` | `launcherz-release` |
| `LAUNCHERZ_KEY_PASSWORD` | Key password (may be the same as the keystore password) |

Do not share the secret values with anyone. GitHub does not reveal a secret's value after it has been saved.

## After saving the secrets

Run the LauncherZ Android workflow on the bundled-runtime PR branch. Confirm the log says production signing is configured, the APK signature verifies, and the release is marked stable (not prerelease). Before relying on in-app updates, compare the signing certificate of the APK currently installed on the device with the new APK. A debug-signed old install cannot be updated in place by this production key; uninstalling it would remove its app data, so back up any important game/configuration data first.

## Create the key without Termux (GitHub Codespaces)

If you do not want to use Termux, you can use the browser-based terminal in GitHub Codespaces. This still creates the key in a private Codespace; it does not send the key to this public repository.

1. Open the LauncherZ repository and switch to the `feature/bundled-runtime-apk` branch.
2. Select **Code → Codespaces → Create codespace on feature/bundled-runtime-apk**. Codespaces availability and free usage quotas depend on your GitHub account.
3. In the Codespaces terminal, run:

   ```sh
   bash scripts/create-launcherz-keystore.sh
   ```

4. Enter a strong password when prompted by `keytool`. Keep the password private; do not paste it into the terminal command or chat.
5. In the Codespaces file Explorer, download `launcherz-release.jks` and `launcherz-keystore.base64.txt` to a private location you control. Do not commit either file.
6. Add the four values listed above directly in GitHub **Settings → Secrets and variables → Actions**. The alias is exactly `launcherz-release`.
7. After confirming both files are safely backed up and all four Actions secrets are saved, delete the Codespace. Keep an offline backup of the original JKS file and passwords.

If Codespaces is unavailable on your account, do not generate the key in a public workflow or publish it as a build artifact. Ask for another secure local method instead.

## Recovery

Keep the original JKS file and passwords. Do not delete the only copy after adding the Base64 secret. Never rotate this key just to make a new build.
