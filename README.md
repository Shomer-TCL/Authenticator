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
- Exports and imports backups (plain JSON or encrypted).
- Opens `otpauth://` links.
- Full D-pad / keypad navigation.
- Update checker: polls the latest GitHub release of the upstream project
  (flipphoneguy/totp_app).

Min SDK 23, target SDK 35.

## Build

`build.sh` drives the whole build with `aapt2`, `ecj`, `d8`, `apksigner` and
`zip` (written for Termux). It expects `~/.android/android.jar`,
`~/.android/framework-res.apk` and `~/.android/debug.keystore`, downloads
`zxing-core` 3.5.3 into `libs/` on the first run, and writes `TotpApp.apk`
next to the script.

```sh
./build.sh
```

The version comes from the `VERSION` file.

## Credits

Based on [flipphoneguy/totp_app](https://github.com/flipphoneguy/totp_app) by
flipphoneguy (with a QR decoder improvement by skohn123). QR decoding uses
[ZXing core](https://github.com/zxing/zxing) (Apache License 2.0), downloaded
at build time. See [NOTICE](NOTICE).

## License

GNU General Public License v3.0, see [LICENSE](LICENSE).
