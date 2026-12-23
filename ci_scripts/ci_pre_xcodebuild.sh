#!/bin/bash
# Xcode Cloud: last check before xcodebuild. Only release mode of ci_post_clone.sh links the Release KMP framework,
# so an archive without it skipped the E2E gate and version stamping (e.g. POCKETION_XCODE_CLOUD_MODE=check).
set -euo pipefail

cd "${CI_PRIMARY_REPOSITORY_PATH:-$(cd "$(dirname "$0")/.." && pwd)}"

if [ "${CI_XCODEBUILD_ACTION:-}" = "archive" ] &&
  ! grep -q "XCFrameworks/release/AntigravityShared\.xcframework" PocketIon.xcodeproj/project.pbxproj; then
  echo "error: refusing to archive a project that was not prepared in release mode (see ci_scripts/ci_post_clone.sh)." >&2
  exit 1
fi
