#!/bin/bash
# Xcode Cloud: checks the finished archive before it is distributed.
set -euo pipefail

cd "${CI_PRIMARY_REPOSITORY_PATH:-$(cd "$(dirname "$0")/.." && pwd)}"

if [ "${CI_XCODEBUILD_ACTION:-}" = "archive" ] && [ "${CI_XCODEBUILD_EXIT_CODE:-1}" = "0" ]; then
  python3 scripts/xcode_cloud.py verify-archive "${CI_ARCHIVE_PATH:?error: CI_ARCHIVE_PATH is not set}" \
    --build-number "${CI_BUILD_NUMBER:?error: CI_BUILD_NUMBER is not set}"
fi
