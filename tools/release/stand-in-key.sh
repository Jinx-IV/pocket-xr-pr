#!/usr/bin/env bash
# Makes a throwaway signing key, for trying the release steps without the real ones.
# Usage: stand-in-key.sh <file> <alias> <password>
set -euo pipefail
keytool -genkeypair -keystore "$1" -storetype PKCS12 -alias "$2" -storepass "$3" -keypass "$3" \
  -keyalg RSA -keysize 2048 -validity 2 -dname "CN=Pocket XR stand-in" 2>/dev/null
