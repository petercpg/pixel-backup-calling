# Changelog

## Unreleased

## 0.1.11

- Repair flow adds a DSDS toggle (switchMultiSimConfig 1 then 2),
  the recovery proven on 2026-12-27 for a disabled removable
  eUICC profile. Expect both SIMs to drop briefly; re-enable
  the other SIM in Settings afterwards if needed.

## 0.1.10

- Repair also calls SubscriptionManager.setSubscriptionEnabled
  (the API Settings uses) and reports its return value.

## 0.1.9

- Broker accepts string int arguments (adb am instrument).
- Profile switch targets the subscription cardId via
  EuiccManager.createForCardId; the default manager is the
  built-in eUICC, not the removable card (switch result 2).

## 0.1.8

- Repair also calls EuiccManager.switchToSubscription: writing
  the UICC flag alone left the SIM invisible in Settings.
  Switch result is shown via broadcast.

## 0.1.7

- Preserve scroll position across refresh; show results as a
  toast too (repair result was off-screen at the bottom).

## 0.1.6

- Repair candidates: slot<0 and not satellite-only.
  SubscriptionInfo has no isRemovableEmbedded; removable eUICC
  profiles report isEmbedded=false.

## 0.1.5

- Fix isRemovableEmbedded/areUiccApplicationsEnabled reflection:
  hidden methods need getDeclaredMethod, getMethod returned
  false for every subscription (broker diagnostics 2026-12-27).

## 0.1.4

- Repair section shows broker subscription-list diagnostics
  when no candidates are found.

## 0.1.3

- Repair candidates now come from the broker under shell
  delegation: a regular app only sees active subscriptions, so
  the disabled profile was invisible to the UI process.

## 0.1.2

- Repair detection: also list inactive removable-eUICC profiles
  as candidates. Disabling in Settings can leave
  areUiccApplicationsEnabled=1 with simSlotIndex=-1, which
  flag-only detection missed (field test 2026-12-27).

## 0.1.1

- Fix broker launch failing with NoSuchMethodError on
  IInstrumentationWatcher.Stub (missing HiddenApiBypass exemptions
  in the Application class).
- Fix status bar / display cutout overlapping the first lines
  (edge-to-edge window insets).

## 0.1.0

- Initial standalone app: per-SIM Backup Calling toggle (both
  CarrierConfig cross-SIM booleans plus the cross-SIM calling user
  flag) via Shizuku instrumentation broker, partial-failure reporting,
  reapply on Shizuku binder received / app start / subscription
  change, and a repair button for removable eUICC cards stuck
  disabled in Android Settings.
