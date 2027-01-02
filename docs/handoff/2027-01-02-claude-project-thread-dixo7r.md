# 2027-01-02: bugs and reliability

Part of a full pass asked for by the owner; simplification, UI and security are other branches.

- **Failed writes:** `viewModelScope` has no exception handler, so a DataStore or Room write that failed closed the app.
  Use `saving { }` in a view model and `launchSaving { }` elsewhere for anything the user changes (`ui/SaveFailures.kt`).
- **Added subtitles:** Media3 1.8.0 doesn't stop the episode when a subtitle file fails. It disables the text renderer
  and reports nothing, so the track stays listed as selected. It also restarts such a load with an error count of 1 each
  time, so a retry limit in the load error policy never applies (`ExternalSubtitleLoads` counts itself).
- **Player tests:** `ExternalSubtitleLoadsTest` plays a WAV in a real `ExoPlayer` under Robolectric. Its clock moves only
  with `shadowOf(Looper.getMainLooper()).idleFor(...)`.
- **List edits** go through `LibraryRepository.change`, which reads and writes in one transaction.
- **Left:** `AccountStore.token()` hides Keystore errors, so a passing one would ask for a new login (never seen). Newer
  and not taken, as each needs a look on a phone or its own branch: Kotlin 2.5.0, Compose BOM 2026.12.00, Coil 3.7.0.
- Not tried on a phone.
