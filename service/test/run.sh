#!/bin/sh
# Tests the service in Firebase's emulators. Needs firebase-tools and Java, but no account.
cd "$(dirname "$0")/.." || exit 1
for line in MAILBOX_PASS=test WEB_KEY=test "FIRST_CODE=ACORN AMBER 1000"; do
    grep -qs "^${line%%=*}=" functions/.secret.local || echo "$line" >> functions/.secret.local
done
exec firebase emulators:exec --project demo-nook "node --test test/service.test.js test/mailbox.test.js"
