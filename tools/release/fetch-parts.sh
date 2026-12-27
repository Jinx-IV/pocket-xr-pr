#!/usr/bin/env bash
# Puts the files that a release needs and the repository doesn't hold in place: the Samsung NPU parts (docs/RELEASE.md)
# and AI 3D's depth model (docs/AI-3D.md). They are taken out of a published Pocket XR APK, which already carries them, so
# this needs no access to the private repository. Each file is checked against the SHA-256 that tools/fetch-npu.sh and
# tools/ai3d-model.py name. To ship new ones, change them here once an APK with them is out, or use those two tools.
# Usage: fetch-parts.sh            (run from the repository root)
set -euo pipefail

url=https://github.com/pocket-xr/pocket-xr/releases/download/v1.9.3/pocketxr-1.9.3-362.apk
apk_sha=f4113cc6fdc9179ceccebbc3a8c92ad028f68821d6301fb7fdd5809d360eaab6

# In the APK, in the source tree, SHA-256.
files=(
  "assets/npu/hand_detector_e9955.tflite app/src/npu/assets/npu/hand_detector_e9955.tflite 04cc8963055b647437f00afc04fc759890baab3d1540280bf4635e4e914044e4"
  "assets/npu/hand_landmarks_e9955.tflite app/src/npu/assets/npu/hand_landmarks_e9955.tflite 3a3eff0ce29147ad8bfb1b9872c89f9e0b815b747bf5ac5c88c375fb57becb8d"
  "lib/arm64-v8a/libLiteRt.so app/src/npu/jniLibs/arm64-v8a/libLiteRt.so 2164acbab6dd5b6470db02b0372e64f39dff66da7ae47c8e27444c8e91893edd"
  "lib/arm64-v8a/libLiteRtDispatch_Samsung.so app/src/npu/jniLibs/arm64-v8a/libLiteRtDispatch_Samsung.so 20d28259c42182c2750b13e6b4a8ebb6a5b935903d760f868975da81d1214d06"
  "assets/ai3d/dav2s_224x126_fp16.tflite app/src/ai3d/assets/ai3d/dav2s_224x126_fp16.tflite 4ac66ef67f48098cac87592ce8bb9accc89f7d3b45925e97bf5442a8932e8032"
)

[ -f settings.gradle.kts ] || { echo "fetch-parts: run from the repository root" >&2; exit 2; }
apk="$(mktemp)"
trap 'rm -f "$apk"' EXIT
curl -fsSL --retry 3 -o "$apk" "$url"
echo "$apk_sha  $apk" | sha256sum -c --quiet
for entry in "${files[@]}"; do
  read -r from to sha <<< "$entry"
  mkdir -p "$(dirname "$to")"
  unzip -p "$apk" "$from" > "$to"
  echo "$sha  $to" | sha256sum -c
done
