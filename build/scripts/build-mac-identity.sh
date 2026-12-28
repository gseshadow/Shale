#!/bin/bash
# Build only. Distribution requires Developer ID Installer signing and notarization.
set -euo pipefail
cd "$(dirname "$0")/../.."
mkdir -p dist-macos
stage=$(mktemp -d)
trap 'rm -f "$stage/postinstall"; rmdir "$stage"' EXIT
install -m 755 build/scripts/mac-identity/postinstall "$stage/postinstall"
pkgbuild --nopayload --scripts "$stage" --identifier com.shale.desktop.identity \
    --version 1.1.140 --install-location / dist-macos/ShaleIdentity-1.1.140.pkg
