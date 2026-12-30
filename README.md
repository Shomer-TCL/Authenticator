# Authenticator

A lightweight, offline TOTP (RFC 6238) and HOTP (RFC 4226) two-factor code generator, built for the
Shomer ROM on the TCL Flip 2 (D-pad, no touchscreen). Plain Android SDK: no
Gradle, no AndroidX, no Google Play services.

Package name: `com.shomer.authenticator`

## What it does

- Add accounts by typing a Base32 secret, scanning a QR code with the camera,
  or picking an image of a QR code. The native scanner reads a live preview without saving photos; Photo is a system-camera fallback. Both paths review before saving.
- Shows live codes with a countdown of the seconds left.
- Stores accounts encrypted on disk (AES-GCM-256). The key is kept in the
  Android Keystore, or, with the optional password lock, derived from the
  password (PBKDF2-HMAC-SHA256).
- Exports and imports backups (plain JSON or encrypted). Plain JSON contains
  the account secrets without encryption; use encrypted export for sensitive
  backups and keep the backup password separately.
- Full OTP parameters: TOTP/HOTP, SHA-1/SHA-256/SHA-512, 6/7/8 digits,
  TOTP period and HOTP counter. Edit accounts from Options. HOTP advances only
  when you explicitly choose Next HOTP code and confirm. Review links/QRs before saving.
- Follow system (default), Shomer Light and Shomer Dark; visible focus and fixed softkeys.
- File imports: Shomer v1/v2 plaintext/encrypted backup, one otpauth link per text
  line, Aegis plaintext JSON, andOTP plaintext JSON, 2FAS plaintext schema 1–4,
  Google Authenticator transfer QR/URI (including individual parts of multipart
  exports). Unsupported proprietary encrypted exports and nonstandard OTP types
  such as Steam are not imported; export a supported plaintext format from the
  original app, and protect/delete that file yourself. Review shows invalid,
  unsupported and duplicate counts; nothing imported without confirmation.
- Existing v1 vaults retain SHA-1/6 digits/30s; new v2 exports store all parameters.
  Do not downgrade to old releases if using nondefault OTP settings.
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
a force-stop. It does not touch real accounts or publish anything. The checks also use RFC OTP vectors and a generated synthetic QR image; physical camera/keyboard compatibility still requires a real Flip 2.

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
