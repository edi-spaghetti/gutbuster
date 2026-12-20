#!/bin/sh
# Publish the built APK for the in-app updater. Usage: tools/publish_update.sh "what's new"   (after assembleDebug)
exec "$(dirname "$0")/../../android-common/publish_update.sh" "$(dirname "$0")/.." "$@"
