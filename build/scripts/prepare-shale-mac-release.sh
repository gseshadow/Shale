#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
if [[ -n "${SHALE_RELEASE_ROOT:-}" ]]; then
  ROOT=$(cd -- "$SHALE_RELEASE_ROOT" && pwd)
else
  ROOT=$(cd -- "$SCRIPT_DIR/../.." && pwd)
fi

usage() {
  echo "Usage: $0 <branch> <version> [source-revision]" >&2
  echo "Example: $0 codex/latest 1.0.11" >&2
  exit 1
}

if [[ $# -lt 2 || $# -gt 3 ]]; then
  usage
fi

BRANCH="$1"
VERSION="$2"
SOURCE_REVISION="${3:-}"
REMOTE="${SHALE_RELEASE_REMOTE:-origin}"

if [[ "$(uname -s)" != "Darwin" ]]; then
  echo "This script must be run on macOS." >&2
  exit 1
fi

cd "$ROOT"

export PATH="/Users/admin/apache-maven/bin:/Library/Java/JavaVirtualMachines/liberica-jdk-21.jdk/Contents/Home/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin:$PATH"

if ! command -v mvn >/dev/null 2>&1; then
  echo "mvn not found in PATH: $PATH" >&2
  exit 1
fi

echo "setting runtime environment"
DEFAULT_MAC_JAVA_HOME="/Library/Java/JavaVirtualMachines/liberica-jdk-21.jdk/Contents/Home"
export JAVA_HOME="${JAVA_HOME:-$DEFAULT_MAC_JAVA_HOME}"
export MAC_RUNTIME_IMAGE="${MAC_RUNTIME_IMAGE:-$JAVA_HOME}"


echo "===================================="
echo "Preparing Shale macOS release"
echo "Branch:  $BRANCH"
echo "Version: $VERSION"
echo "Root:    $ROOT"
echo "===================================="
echo

echo "Step 0: Safely sync Mac build workspace to the requested source"
if [[ -n "$SOURCE_REVISION" ]]; then
  REQUESTED_REVISION="$SOURCE_REVISION"
else
  echo "WARNING: no source revision supplied; Mac may not include committed local changes ahead of origin/$BRANCH" >&2
  REQUESTED_REVISION="$REMOTE/$BRANCH"
fi
# The checkout may predate the workspace helper. Resolve and verify its bytes
# from the requested commit before running any checkout code or cleaning POMs.
git fetch "$REMOTE"
REQUESTED_REVISION=$(git rev-parse --verify "$REQUESTED_REVISION^{commit}")
WORKSPACE_HELPER_PATH="build/scripts/mac_release_workspace.py"
EXPECTED_HELPER_BLOB=$(git rev-parse "$REQUESTED_REVISION:$WORKSPACE_HELPER_PATH")
WORKSPACE_HELPER=$(mktemp "${TMPDIR:-/tmp}/shale-mac-workspace.XXXXXX")
trap 'rm -f "$WORKSPACE_HELPER"' EXIT
git show "$REQUESTED_REVISION:$WORKSPACE_HELPER_PATH" > "$WORKSPACE_HELPER"
if [[ "$(git hash-object "$WORKSPACE_HELPER")" != "$EXPECTED_HELPER_BLOB" ]]; then
  echo "Fetched workspace helper content did not match requested revision $REQUESTED_REVISION" >&2
  exit 1
fi
echo "Verified Mac workspace helper from requested revision: $REQUESTED_REVISION ($EXPECTED_HELPER_BLOB)"
python3 "$WORKSPACE_HELPER" \
  --root "$ROOT" prepare --remote "$REMOTE" --revision "$REQUESTED_REVISION"

cleanup_release_poms() {
  local release_status=$?
  trap - EXIT
  if ! python3 "$WORKSPACE_HELPER" --root "$ROOT" cleanup; then
    echo "Failed to restore release-generated POM changes; inspect the Mac workspace." >&2
    if [[ $release_status -eq 0 ]]; then
      release_status=1
    fi
  fi
  rm -f "$WORKSPACE_HELPER"
  exit "$release_status"
}
trap cleanup_release_poms EXIT
PREVIOUS_VERSION=$(python3 "$ROOT/build/scripts/preflight-version.py" "$ROOT" --print-root-version)

echo
echo "Step 2: Update root pom version"
python3 - "$ROOT" "$VERSION" <<'PY'
from pathlib import Path
import re
import sys

root = Path(sys.argv[1])
version = sys.argv[2]

root_pom = root / "pom.xml"
text = root_pom.read_text(encoding="utf-8")
text_new, count = re.subn(
    r'(<artifactId>shale-parent</artifactId>\s*<version>)([^<]+)(</version>)',
    r'\g<1>' + version + r'\g<3>',
    text,
    count=1,
    flags=re.DOTALL
)
if count != 1:
    raise SystemExit("Failed to update root pom version")
root_pom.write_text(text_new, encoding="utf-8")
PY

echo
echo "Step 3: Update child parent versions"
python3 - "$ROOT" "$VERSION" <<'PY'
from pathlib import Path
import re
import sys

root = Path(sys.argv[1])
version = sys.argv[2]

child_poms = [
    root / "shale-core" / "pom.xml",
    root / "shale-data" / "pom.xml",
    root / "shale-contracts" / "pom.xml",
    root / "shale-integration-tests" / "pom.xml",
    root / "shale-ui" / "pom.xml",
    root / "shale-desktop" / "pom.xml",
    root / "shale-updater" / "pom.xml",
    root / "shale-server" / "pom.xml",
]

pattern = re.compile(
    r'(<parent>\s*<groupId>com\.shale</groupId>\s*<artifactId>shale-parent</artifactId>\s*<version>)([^<]+)(</version>)',
    re.DOTALL
)

for pom in child_poms:
    text = pom.read_text(encoding="utf-8")
    text_new, count = pattern.subn(r'\g<1>' + version + r'\g<3>', text, count=1)
    if count != 1:
        raise SystemExit(f"Failed to update parent version in {pom}")
    pom.write_text(text_new, encoding="utf-8")
PY

echo
echo "Step 4: Verify versions"
grep -n "<version>$VERSION</version>" "$ROOT/pom.xml" >/dev/null
for pom in \
  "$ROOT/shale-core/pom.xml" \
  "$ROOT/shale-data/pom.xml" \
  "$ROOT/shale-contracts/pom.xml" \
  "$ROOT/shale-integration-tests/pom.xml" \
  "$ROOT/shale-ui/pom.xml" \
  "$ROOT/shale-desktop/pom.xml" \
  "$ROOT/shale-updater/pom.xml" \
  "$ROOT/shale-server/pom.xml"; do
  grep -n "<version>$VERSION</version>" "$pom" >/dev/null || {
    echo "Version verification failed for $pom" >&2
    exit 1
  }
done
python3 "$ROOT/build/scripts/preflight-version.py" "$ROOT" "$PREVIOUS_VERSION"

echo
echo "Step 5: Clean old mac outputs"
rm -rf "$ROOT/dist-macos"
mkdir -p "$ROOT/dist-macos"

DIST_MAC="$ROOT/dist-macos"
MAC_ZIP_NAME="ShaleApp-$VERSION-mac.zip"
MAC_ZIP_PATH="$DIST_MAC/$MAC_ZIP_NAME"
META_PATH="$DIST_MAC/shale-mac-release.json"

if [[ -z "${MAC_RUNTIME_IMAGE:-}" && -n "${JAVA_HOME:-}" ]]; then
  export MAC_RUNTIME_IMAGE="$JAVA_HOME"
fi

echo
echo
echo "Step 6: Build macOS app image"
echo "Runtime image preference: MAC_RUNTIME_IMAGE=${MAC_RUNTIME_IMAGE:-<unset>} JAVA_HOME=${JAVA_HOME:-<unset>}"
"$ROOT/build/scripts/build-shale-macos.sh" app-image

DIST_MAC="$ROOT/dist-macos"
MAC_ZIP_NAME="ShaleApp-$VERSION-mac.zip"
MAC_ZIP_PATH="$DIST_MAC/$MAC_ZIP_NAME"
META_PATH="$DIST_MAC/shale-mac-release.json"

APP_PATH=""
if [[ -d "$DIST_MAC/Shale.app" ]]; then
  APP_PATH="$DIST_MAC/Shale.app"
elif [[ -d "$DIST_MAC/Shale" ]]; then
  APP_PATH="$DIST_MAC/Shale"
fi

if [[ -z "$APP_PATH" ]]; then
  echo "Expected mac app image not found after app-image build" >&2
  exit 1
fi

echo
echo "Step 7: Create Mac updater ZIP"
ditto -c -k --sequesterRsrc --keepParent \
  "$APP_PATH" \
  "$MAC_ZIP_PATH"

python3 "$ROOT/build/scripts/credential_guard.py" release "$MAC_ZIP_PATH"
echo
echo "Step 8: Build macOS DMG"
"$ROOT/build/scripts/build-shale-macos.sh" dmg

echo
echo "Step 9: Locate DMG"
DMG_PATH=$(find "$DIST_MAC" -maxdepth 1 -type f -name "*.dmg" | head -n 1 || true)

if [[ -z "$DMG_PATH" ]]; then
  echo "Expected DMG not found in $DIST_MAC" >&2
  ls -lah "$DIST_MAC" >&2
  exit 1
fi

echo "DMG found: $DMG_PATH"
echo
echo "Step 10: Compute SHA256"
MAC_SHA256=$(shasum -a 256 "$MAC_ZIP_PATH" | awk '{print tolower($1)}')

echo
echo "Step 11: Write metadata JSON"
cat > "$META_PATH" <<EOF
{
  "version": "$VERSION",
  "macZipName": "$MAC_ZIP_NAME",
  "macSha256": "$MAC_SHA256"
}
EOF
python3 "$ROOT/build/scripts/credential_guard.py" scan "$META_PATH"

echo
echo "Step 12: Final verification"
if [[ ! -f "$MAC_ZIP_PATH" ]]; then
  echo "Expected Mac ZIP not found: $MAC_ZIP_PATH" >&2
  exit 1
fi

if [[ ! -f "$META_PATH" ]]; then
  echo "Expected metadata JSON not found: $META_PATH" >&2
  exit 1
fi

if [[ ! -f "$DMG_PATH" ]]; then
  echo "Expected DMG not found after verification: $DMG_PATH" >&2
  exit 1
fi

echo
echo "===================================="
echo "Mac release prepared successfully"
echo "APP:  $APP_PATH"
echo "DMG:  $DMG_PATH"
echo "ZIP:  $MAC_ZIP_PATH"
echo "JSON: $META_PATH"
echo "SHA:  $MAC_SHA256"
echo "===================================="
