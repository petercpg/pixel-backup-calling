# Changelog

## Unreleased

- Fix status bar / display cutout overlapping the first lines
  (edge-to-edge window insets).

## 0.1.0

- Initial standalone app: per-SIM Backup Calling toggle (both
  CarrierConfig cross-SIM booleans plus the cross-SIM calling user
  flag) via Shizuku instrumentation broker, partial-failure reporting,
  reapply on Shizuku binder received / app start / subscription
  change, and a repair button for removable eUICC cards stuck
  disabled in Android Settings.
