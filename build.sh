#!/bin/bash
set -e

# 签名配置外置：signing.properties 已 gitignore，不入库。
# CI 或换机时可改用同名环境变量，无需落盘。
SIGN_CONF=./signing.properties
if [ -f "$SIGN_CONF" ]; then
    set -a; . "$SIGN_CONF"; set +a
fi
: "${STORE_FILE:?签名未配置：缺 signing.properties 或 STORE_FILE 环境变量}"
: "${STORE_PASS:?签名未配置：缺 STORE_PASS}"
: "${KEY_ALIAS:?签名未配置：缺 KEY_ALIAS}"
: "${KEY_PASS:?签名未配置：缺 KEY_PASS}"
SDK=/opt/android-sdk
BT=$SDK/build-tools/34.0.0
PLATFORM=$SDK/platforms/android-34/android.jar
cd /opt/aplm-dl
# 签名密钥与密码一律从 signing.properties 读（该文件已 gitignore，密码不进仓库）
[ -f signing.properties ] || { echo "FATAL: signing.properties 不存在（见 docs/signing.md）"; exit 1; }
. ./signing.properties
[ -f "$KEYSTORE" ] || { echo "FATAL: keystore 不存在: $KEYSTORE"; exit 1; }
OUT=out
VER=$(grep -oP 'versionName="\K[^"]+' AndroidManifest.xml)

# xposed-api 只做编译期依赖：运行时由框架注入，打进 dex 会和框架的实现冲突
XPOSED=libs/xposed-api-82.jar
# DexKit 及其 Kotlin 运行时必须打进 dex —— 宿主进程里没有这些类
BUNDLED_JARS="libs/dexkit-2.0.4.jar libs/kotlin-stdlib.jar libs/annotations.jar"
# javac 的 -classpath 用冒号分隔；d8 的输入是空格分隔的文件列表
CP="$XPOSED:$(echo $BUNDLED_JARS | tr ' ' ':')"

rm -rf $OUT && mkdir -p $OUT/classes

echo "[1/7] aapt2 compile"
$BT/aapt2 compile --dir res -o $OUT/res.zip

echo "[2/7] aapt2 link"
$BT/aapt2 link -o $OUT/base.apk -I $PLATFORM \
    --manifest AndroidManifest.xml -A assets \
    -R $OUT/res.zip --auto-add-overlay

echo "[3/7] javac"
javac -source 8 -target 8 -bootclasspath $PLATFORM -classpath "$CP" \
    -d $OUT/classes $(find src -name "*.java") 2>&1 | tee $OUT/javac.log
if grep -q "error:" $OUT/javac.log; then exit 1; fi

echo "[4/7] d8 dex (含 DexKit + kotlin-stdlib)"
# kotlin-stdlib 用到 java.util.function 等，需 desugar；--min-api 与 minSdkVersion 26 一致
$BT/d8 --lib $PLATFORM --lib $XPOSED --release --min-api 26 \
    --output $OUT $(find $OUT/classes -name "*.class") $BUNDLED_JARS

echo "[5/7] native 库"
# libdexkit.so 必须在 APK 的 lib/<abi>/ 下，System.loadLibrary 才找得到
rm -rf $OUT/lib && mkdir -p $OUT/lib
cp -r jni/* $OUT/lib/
(cd $OUT && zip -q -r base.apk lib)

echo "[6/7] zip dex + align"
cd $OUT
zip -j -q base.apk classes*.dex
$BT/zipalign -f 4 base.apk aligned.apk

echo "[7/7] sign"
$BT/apksigner sign --ks "./$STORE_FILE" --ks-pass "pass:$STORE_PASS" \
    --key-alias "$KEY_ALIAS" --key-pass "pass:$KEY_PASS" \
    --out aplm-dl-v$VER.apk aligned.apk
echo "产物: out/aplm-dl-v$VER.apk"
ls -la aplm-dl-v*.apk
echo "--- APK 内容抽查 ---"
unzip -l aplm-dl-v$VER.apk | grep -E 'lib/|classes.*\.dex'
