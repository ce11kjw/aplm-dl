#!/bin/bash
# v2 精简构建：无 androidx 依赖，纯 xposed + 自身代码
set -e
SIGN_CONF=./signing.properties
[ -f "$SIGN_CONF" ] && { set -a; . "$SIGN_CONF"; set +a; }
: "${STORE_FILE:?缺 STORE_FILE}"; : "${STORE_PASS:?}"; : "${KEY_ALIAS:?}"; : "${KEY_PASS:?}"
[ -f "$STORE_FILE" ] || { echo "keystore 不存在: $STORE_FILE" >&2; exit 1; }

SDK=/opt/android-sdk
BT=$SDK/build-tools/36.0.0
PLATFORM=$SDK/platforms/android-34/android.jar
cd "$(cd "$(dirname "$0")" && pwd)"
OUT=out
VER=$(grep -oP 'versionName="\K[^"]+' AndroidManifest.xml 2>/dev/null || echo "2.0.0")
[ -z "$VER" ] && VER="2.0.0"
XPOSED=libs/xposed-api-82.jar

CP="$XPOSED"
rm -rf $OUT && mkdir -p $OUT/classes $OUT/gen

echo "[1/6] aapt2 compile"
$BT/aapt2 compile --dir res -o $OUT/res.zip 2>&1 | head -5

echo "[2/6] aapt2 link"
$BT/aapt2 link -o $OUT/base.apk -I $PLATFORM \
    --manifest AndroidManifest.xml -A assets \
    -R $OUT/res.zip --auto-add-overlay \
    --java $OUT/gen 2>&1 | head -10

echo "[3/6] javac"
javac -source 8 -target 8 -nowarn -bootclasspath $PLATFORM -classpath "$CP" \
    -d $OUT/classes \
    $(find src -name "*.java") $(find $OUT/gen -name "*.java") \
    > $OUT/javac.log 2>&1 || {
        grep -v "bootstrap class path" $OUT/javac.log | head -40
        echo "javac 失败（上面是错误），已中止"
        exit 1
    }
grep -v "bootstrap class path" $OUT/javac.log | head -10 || true
if [ ! -d "$OUT/classes/com" ]; then echo "javac 失败"; exit 1; fi

echo "[4/6] d8"
$BT/d8 --lib $PLATFORM --lib $XPOSED --release --min-api 26 \
    --output $OUT $(find $OUT/classes -name "*.class") 2>&1 | head -10

echo "[5/6] 打包"
cp $OUT/base.apk $OUT/unsigned.apk
cd $OUT && zip -q -j unsigned.apk classes.dex && cd ..
$BT/zipalign -f -p 4 $OUT/unsigned.apk $OUT/aligned.apk

echo "[6/6] 签名"
$BT/apksigner sign --ks "$STORE_FILE" --ks-pass "pass:$STORE_PASS" \
    --key-pass "pass:$KEY_PASS" --ks-key-alias "$KEY_ALIAS" \
    --out out/aplm-dl2-v$VER.apk $OUT/aligned.apk

APK=out/aplm-dl2-v$VER.apk
echo ""
echo "产物: $APK ($(stat -c%s $APK) bytes)"
sha256sum $APK
