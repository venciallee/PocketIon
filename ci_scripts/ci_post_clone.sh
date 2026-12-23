#!/bin/bash
# Xcode Cloud: runs right after the clone, before Xcode opens the project.
#
# PocketIon.xcodeproj and AntigravityShared.xcframework are generated, never committed, so both are built here.
#
# Mode (workflow variable POCKETION_XCODE_CLOUD_MODE, else derived from the Xcode Cloud action):
#   release  Archive for TestFlight: E2E gate on this commit, Release KMP, version + build number.
#   check    Build only: AntigravityData unit tests, then Debug KMP.
#
# Optional workflow variables:
#   POCKETION_VERSION_NAME                Version to ship (default: git tag, then the root VERSION file)
#   POCKETION_SKIP_E2E_GATE=true          Same meaning as skip_e2e_gate in ios-release.yml (bootstrap / hotfix only)
#   POCKETION_GITHUB_FEEDBACK_CLIENT_ID   Public client ID for in-app /feedback (empty = browser fallback)
#   GITHUB_TOKEN                          Read-only token, only needed if GitHub rate-limits the gate lookup
set -euo pipefail

cd "${CI_PRIMARY_REPOSITORY_PATH:-$(cd "$(dirname "$0")/.." && pwd)}"

ACTION="${CI_XCODEBUILD_ACTION:-}"
MODE="${POCKETION_XCODE_CLOUD_MODE:-}"
if [ -z "${MODE}" ]; then
  case "${ACTION}" in
    archive) MODE="release" ;;
    build | build-for-testing | analyze) MODE="check" ;;
    test-without-building)
      echo "[xcode-cloud] ${ACTION}: nothing to build."
      exit 0
      ;;
    *)
      echo "error: cannot tell which action this is (CI_XCODEBUILD_ACTION='${ACTION}'). Set POCKETION_XCODE_CLOUD_MODE to 'release' or 'check' in the workflow." >&2
      exit 1
      ;;
  esac
fi
echo "[xcode-cloud] mode=${MODE} action=${ACTION:-unknown} commit=${CI_COMMIT:-unknown}"

# App Store Connect requires the iOS 27 SDK from April 2027 (same rule as scripts/select-xcode.sh).
XCODE_VERSION="$(xcodebuild -version)"
XCODE_VERSION="${XCODE_VERSION%%$'\n'*}"
case "${XCODE_VERSION}" in
  "Xcode 27" | "Xcode 27."*) echo "[xcode-cloud] ${XCODE_VERSION}" ;;
  *)
    echo "error: Xcode 27.x required, this workflow uses '${XCODE_VERSION}'. Change it under Environment in the workflow." >&2
    exit 1
    ;;
esac

SYNC_ARGS=(--require-kmp)
case "${MODE}" in
  release)
    # First, because it is free: a commit that may not ship must not burn ~40 compute minutes.
    python3 scripts/xcode_cloud.py gate --sha "${CI_COMMIT:-$(git rev-parse HEAD)}"

    : "${CI_BUILD_NUMBER:?error: CI_BUILD_NUMBER is not set, refusing to archive with a placeholder build number}"
    VERSION_NAME="${POCKETION_VERSION_NAME:-}"
    if [ -z "${VERSION_NAME}" ] && [[ "${CI_TAG:-}" =~ ^(release-ios-|ios-)?v([0-9]+\.[0-9]+\.[0-9]+.*)$ ]]; then
      VERSION_NAME="${BASH_REMATCH[2]}"
    fi
    VERSION_NAME="${VERSION_NAME:-$(tr -d '[:space:]' < VERSION)}"
    echo "[xcode-cloud] version ${VERSION_NAME} (${CI_BUILD_NUMBER})"
    python3 scripts/release_version.py --set-version "${VERSION_NAME}" --build-number "${CI_BUILD_NUMBER}"
    SYNC_ARGS+=(--release-kmp)
    ;;
  check)
    swift test --package-path apps/ios/Packages/AntigravityData
    ;;
  *)
    echo "error: POCKETION_XCODE_CLOUD_MODE must be 'release' or 'check', got '${MODE}'." >&2
    exit 1
    ;;
esac

if [ -n "${POCKETION_GITHUB_FEEDBACK_CLIENT_ID:-}" ]; then
  echo "POCKETION_GITHUB_FEEDBACK_CLIENT_ID = ${POCKETION_GITHUB_FEEDBACK_CLIENT_ID}" >> local.signing.xcconfig
elif [ "${MODE}" = "release" ]; then
  echo "warning: POCKETION_GITHUB_FEEDBACK_CLIENT_ID is not set; in-app /feedback falls back to the browser."
fi
if [ -n "${CI_TEAM_ID:-}" ]; then
  SYNC_ARGS+=(--team "${CI_TEAM_ID}")
fi

export HOMEBREW_NO_AUTO_UPDATE=1 HOMEBREW_NO_INSTALL_CLEANUP=1
brew install openjdk@21 xcodegen
bash scripts/sync-xcode.sh "${SYNC_ARGS[@]}"
