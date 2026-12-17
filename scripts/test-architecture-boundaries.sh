#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

main='app/src/main/java/com/alalamia/aicommerce'

# Android may use the OS JobScheduler for transport polling, but no business
# scheduler, task engine, conversation system, or approval manager belongs here.
if grep -RInE 'class (TaskEngine|Conversation(Store|Manager)|ApprovalManager)|interface (TaskEngine|Conversation|Approval)' "$main"; then
  echo 'forbidden duplicate management system found in Android sources' >&2
  exit 1
fi

grep -F 'class CommandRunner' "$main/CommandRunner.kt" >/dev/null
grep -F 'It never decides approvals' "$main/CommandRunner.kt" >/dev/null
grep -F 'The central backend owns commands, approvals, tasks and schedules' "$main/AndroidSyncJobService.kt" >/dev/null
grep -F 'fun requestSync' "$main/AndroidSyncJobService.kt" >/dev/null
grep -F 'Android transport polling only' "$main/AndroidSyncJobService.kt" >/dev/null
! grep -RInE 'ChatScreen|ConversationStore|TaskEngine|ApprovalManager' "$main"

echo 'Android architecture boundaries: PASS'
