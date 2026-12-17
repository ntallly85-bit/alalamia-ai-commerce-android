# Android Agent architecture

The Android application is a signed command executor and phone data transport. It is not a second assistant or task system.

## Ownership

The central Desktop backend owns conversations, plans, approvals, tasks, schedules, cancellation, undo, command routing, and result reconciliation. Android receives an already authorized command envelope, verifies it, executes an allowlisted phone capability, and reports the real result and permission state.

`AndroidSyncJobService` uses the Android OS `JobScheduler` only to poll/retry transport work. It does not create or manage business tasks, schedules, approvals, conversations, or a second queue.

`CommandRunner` is the only command execution boundary in the Android app. It supports phone capabilities such as status, approved app launch, and SMS when the operating-system permission is present. It never decides whether a command is approved.

Termux is a separate worker. It handles allowlisted Termux/project-environment capabilities such as its own runtime status. The Android Agent must not execute Termux capabilities, and the Termux Worker must not execute phone capabilities.

## Protocol boundary

The app uses the existing device registration, authentication, signed command, acknowledgement, result, heartbeat, and data-sync endpoints. Durable execution journaling and result outbox handling prevent replay after interruption without moving task ownership into the app.
