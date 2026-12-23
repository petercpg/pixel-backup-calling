# Pixel Backup Calling

Repository: `petercpg/pixel-backup-calling`. Package name:
`local.pixelbackupcalling` (confirmed 2026-12-24; do not change it,
update continuity depends on it).

A small personal tool for Pixel phones. It forces the two CarrierConfig
flags behind Backup Calling (cross-SIM IMS) and the cross-SIM calling
user flag, per SIM, through a Shizuku instrumentation broker. It also
repairs removable eUICC cards (for example eSTK.me) that got stuck
disabled after being turned off in Android Settings.

Zero-app Backup Calling already works in Taiwan (Tello over Chunghwa
data, verified 2026-12-24). This app is insurance for the cases the
system switches do not cover:

- a roaming travel data eSIM, which needs
  `enable_cross_sim_calling_on_opportunistic_data_bool`;
- a stuck-disabled removable eUICC card, repaired by writing
  `areUiccApplicationsEnabled` back to true instead of clearing all
  telephony data;
- visibility: current flag values and desired state are shown
  separately, and partial failures are reported as partial.

The app has no INTERNET permission and never logs ICCID, IMSI, IMEI or
phone numbers.

## Requirements

- Pixel (developed against Pixel 9 Pro XL / Android 17), minSdk 31.
- Shizuku installed, running, and authorized for this app. After a
  reboot, start Shizuku; desired state reapplies on binder received.
- READ_PHONE_STATE permission (list SIMs).
- Automatic data switching ON in Settings → Network & internet → SIMs.
  Android ties the cross-SIM calling user flag to that switch.
- Wi-Fi Calling ON for the calling SIM.
- If Tailscale is used, exclude `com.google.android.iwlan` in
  Tailscale → App split tunneling, or cross-SIM IMS will not register
  (verified 2026-12-24).

## Cost warning

With Automatic data switching on, the phone may use mobile data on
the other SIM. Abroad, keep Chunghwa data roaming OFF.

## How it works

- `PrivilegedBroker` is an instrumentation component started through
  the Shizuku-wrapped activity manager. Inside shell permission
  delegation it calls the hidden `CarrierConfigManager.overrideConfig`
  (session-only on Android 16 QPR2+), then sets the cross-SIM user
  flag reflectively via `ImsMmTelManager`, with `ITelephony` as
  fallback.
- Disabling writes explicit `false` values, never a null bundle, so
  unrelated overrides such as a SIM name survive.
- Repair calls `SubscriptionManager.setUiccApplicationsEnabled(subId,
  true)` under the same delegation (needs MODIFY_PHONE_STATE, which
  the shell identity holds). It never runs
  `pm clear com.android.providers.telephony`.
- Desired state is keyed by MCC-MNC-slot, not subId or ICCID, and is
  reapplied on Shizuku binder received, app start, and subscription
  changes.

## Build

Android Studio with JDK 21, or from the command line:

```powershell
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

## Release

Releases are tag-triggered and tracked by Essentials App Updates
(Add Repository). Rules that keep that working:

- Tag must be a clean `vX.Y.Z` matching the APK `versionName`
  (suffixes such as `-beta.3` are misread by the update checker and
  rejected by CI). `versionCode` is the commit count.
- Exactly one APK asset per release, signed with the fixed release
  key so updates install over the previous version.
- Signing uses a new, separate key created for this app (not
  NFCGenie's), decided 2026-12-24. Required GitHub secrets for that
  key (CI fails the release if any is missing; there is no dev-key
  fallback):
  - `PIXEL_BACKUP_CALLING_KEYSTORE_BASE64`
  - `PIXEL_BACKUP_CALLING_KEYSTORE_PASSWORD`
  - `PIXEL_BACKUP_CALLING_KEY_ALIAS`
  - `PIXEL_BACKUP_CALLING_KEY_PASSWORD`
- Release notes come from the matching `CHANGELOG.md` section, else
  `## Unreleased`.
- CI publishes CycloneDX and SPDX SBOMs and attests the APK and both
  SBOMs, following the NFCGenie workflow patterns.

```powershell
git tag v0.1.0
git push origin v0.1.0
```

## Verification checklist (summary)

Full plan lives with the project notes; the short version:

1. Taiwan: authorize Shizuku and phone permission, toggle Tello on,
   confirm both flag values flip, Wi-Fi off, call/SMS over Chunghwa
   data.
2. Reboot, start Shizuku, do not open the app: flags reapply and
   Tello registers again.
3. Toggle off: explicit false written, SIM name override (if any)
   still present, Chunghwa unaffected throughout.
4. Repair: disable the eSTK.me card in Settings, confirm it cannot
   be re-enabled there, run Repair, confirm it can, with messages
   and call log intact.
5. Malaysia 2027-01-07: record natural state first; Chunghwa data
   roaming off, Wi-Fi Calling on, Automatic data switching on,
   travel eSIM as default data, Tailscale iwlan exclusion present.
   Test at the hotel with Wi-Fi fallback.
6. Japan 2027-03: same checks over au native data; watch Automatic
   data switching cost behaviour in weak signal.

## Known limits

- The app can force phone-side flags; it cannot make a carrier ePDG
  accept registration from a foreign data IP.
- If Settings resets the user flag, there is no resident watcher;
  reapply happens on the triggers above.
- Same carrier in the same slot shares one desired-state key.
