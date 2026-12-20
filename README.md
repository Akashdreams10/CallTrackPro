# CallTrack Pro — Android starter project

Native Android app (Kotlin + Jetpack Compose) for tracking completed outgoing calls.

## Features in this starter
- Reads Android's call log and imports outgoing calls only when duration is greater than zero.
- Does not import missed, rejected, failed, or zero-duration outgoing calls.
- In-app call initiation using Android `ACTION_CALL`.
- Local response status, feedback notes, and follow-up date.
- Dashboard counters and CSV export (opens in Excel / Google Sheets).
- Manual Sync button and sync on app launch.

## Build
1. Open this folder in Android Studio (Giraffe or newer; current stable recommended).
2. Let Gradle sync and install the Android SDK Platform 35 if prompted.
3. Connect an Android phone with USB debugging enabled, or create an emulator.
4. Run the `app` configuration.
5. Grant Call Log and Phone permissions when prompted.

## Important Android limitations
- This starter synchronizes call history when the app is opened or when you tap **Sync now**. It does not promise continuous background detection while the app is force-stopped.
- Android and Google Play restrict `READ_CALL_LOG`. Google Play distribution may require the app to qualify for an allowed Call Log permission use case (often default Phone/Assistant role). For private sideloading, the user still has to grant the permission.
- `ACTION_CALL` launches a call through the system telephony service; it does not replace the phone's dialer UI.
- Call-log availability and duration semantics vary by device/manufacturer and carrier. A positive duration is used as the connected-call criterion, but it is not a guarantee that a human answered.
- Data is stored locally in app preferences. Uninstalling the app clears its local records. Export regularly.
- This is a starter implementation, not a Play-Store-certified release. Test on the target Android devices before relying on it.

## Suggested next production steps
- Move storage to Room database with migrations and encrypted backup.
- Add contact-name resolution with explicit Contacts permission.
- Add scheduled local notifications for follow-ups.
- Implement a compliant default-dialer role only if that is genuinely required and appropriate.
- Add automated tests and privacy/data-retention controls.
