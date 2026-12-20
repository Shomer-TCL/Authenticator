# Authenticator

A lightweight, offline TOTP (RFC 6238) two-factor code generator, built for the
Shomer ROM on the TCL Flip 2 (D-pad, no touchscreen). Plain Android SDK: no
Gradle, no AndroidX, no Google Play services.

Package name: `com.shomer.authenticator`

## What it does

- Add accounts by typing a Base32 secret, scanning a QR code with the camera,
  or picking an image of a QR code.
- Shows live codes with a countdown of the seconds left.
- Stores accounts encrypted on disk (AES-GCM-256). The key is kept in the
  Android Keystore, or, with the optional password lock, derived from the
  password (PBKDF2-HMAC-SHA256).
- Exports and imports backups (plain JSON or encrypted). Plain JSON contains
  the account secrets without encryption; use encrypted export for sensitive
  backups and keep the backup password separately.
- Opens `otpauth://` links and accepts 6-digit SHA-1 TOTP codes with a
  30-second period. Review the account name before confirming a link or QR scan.
- Full D-pad / keypad navigation.
- No built-in updater and no network access: updates come through the Shomer store.

Min SDK 23, target SDK 35.


## ROM requirements

This is a normal app; no privapp XML, platform signing, special app role,
network time service, or Play services is required. Android's clock must be
accurate for TOTP. Keep Android Keystore for local vault protection and
DocumentsUI/compatible document providers for backup import/export and QR
images. The app lets users enter an account manually if a camera or picker is
unavailable. Camera use is optional and follows the normal permission flow.
Do not pregrant it as a privileged permission.

The **Authenticator tests** workflow builds a debug APK with a throwaway key
and uses only a public demo account on a fresh API 30 emulator. It checks
import confirmation, code rendering, and returning to the same vault after
a force-stop. It does not touch real accounts or publish anything. Test
the camera, document picker, and actual keypad on the target ROM separately.

## Build

`build.sh` drives the whole build with `aapt2`, `ecj`, `d8`, `apksigner` and
`zip` (written for Termux). It expects `~/.android/android.jar`,
`~/.android/framework-res.apk` and `~/.android/debug.keystore`, downloads
`zxing-core` 3.5.3 into `libs/` on the first run, and writes `TotpApp.apk`
next to the script.

```sh
./build.sh
```

The version comes from the `VERSION` file. This local script produces a
debug-signed APK for development; it is not a release signing or publishing
workflow. The sources also include synthetic Android tests under `test/`;
`build.sh` does not run them.

## Credits

Based on [flipphoneguy/totp_app](https://github.com/flipphoneguy/totp_app) by
flipphoneguy (with a QR decoder improvement by skohn123). QR decoding uses
[ZXing core](https://github.com/zxing/zxing) (Apache License 2.0), downloaded
at build time. See [NOTICE](NOTICE).

## License

GNU General Public License v3.0, see [LICENSE](LICENSE).
