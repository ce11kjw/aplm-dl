#!/bin/bash
set -euo pipefail
# 签名配置来自仓库根的 signing.properties（已 gitignore，密码不入库）
SIGN_CONF=../signing.properties
if [ -f "$SIGN_CONF" ]; then set -a; . "$SIGN_CONF"; set +a; fi
: "${STORE_FILE:?签名未配置：缺 ../signing.properties（见 docs/signing.md）}"
: "${STORE_PASS:?签名未配置：缺 STORE_PASS}"
: "${KEY_ALIAS:?签名未配置：缺 KEY_ALIAS}"
: "${KEY_PASS:?签名未配置：缺 KEY_PASS}"

SDK=/opt/android-sdk; BT=$SDK/build-tools/34.0.0; PLATFORM=$SDK/platforms/android-34/android.jar
cd /opt/aplm-dl/tester; OUT=out; VER=$(grep -oP 'versionName="\K[^"]+' AndroidManifest.xml)
rm -rf "$OUT" && mkdir -p "$OUT/classes"
$BT/aapt2 compile --dir res -o "$OUT/res.zip"
$BT/aapt2 link -o "$OUT/base.apk" -I "$PLATFORM" --manifest AndroidManifest.xml -A assets -R "$OUT/res.zip" --auto-add-overlay
javac -source 8 -target 8 -bootclasspath "$PLATFORM" -classpath libs/xposed-api-82.jar -d "$OUT/classes" $(find src -name '*.java') 2>&1 | tee "$OUT/javac.log"
! grep -q 'error:' "$OUT/javac.log"
$BT/d8 --lib "$PLATFORM" --lib libs/xposed-api-82.jar --release --output "$OUT" $(find "$OUT/classes" -name '*.class')
(cd "$OUT" && zip -j -q base.apk classes.dex)
$BT/zipalign -f 4 "$OUT/base.apk" "$OUT/aligned.apk"
$BT/apksigner sign --ks "../$STORE_FILE" --ks-pass "pass:$STORE_PASS" \
    --ks-key-alias "$KEY_ALIAS" --key-pass "pass:$KEY_PASS" --out "$OUT/aplm-dl-test-v$VER.apk" "$OUT/aligned.apk"
echo "OK: $OUT/aplm-dl-test-v$VER.apk"
