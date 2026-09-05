#!/bin/bash
set -e

# 签名配置外置：signing.properties 已 gitignore，密码不入库。
# CI 或换机时可改用同名环境变量，无需落盘。见 docs/signing.md。
SIGN_CONF=./signing.properties
if [ -f "$SIGN_CONF" ]; then
    set -a; . "$SIGN_CONF"; set +a
fi
: "${STORE_FILE:?签名未配置：缺 signing.properties 或 STORE_FILE 环境变量}"
: "${STORE_PASS:?签名未配置：缺 STORE_PASS}"
: "${KEY_ALIAS:?签名未配置：缺 KEY_ALIAS}"
: "${KEY_PASS:?签名未配置：缺 KEY_PASS}"
[ -f "$STORE_FILE" ] || { echo "签名未配置：keystore 不存在: $STORE_FILE" >&2; exit 1; }

SDK=/opt/android-sdk
BT=$SDK/build-tools/34.0.0
PLATFORM=$SDK/platforms/android-34/android.jar
cd /opt/aplm-dl
OUT=out
VER=$(grep -oP 'versionName="\K[^"]+' AndroidManifest.xml)

# xposed-api 只做编译期依赖：运行时由框架注入，打进 dex 会和框架实现冲突
XPOSED=libs/xposed-api-82.jar
# DexKit 及其 Kotlin 运行时必须打进 dex —— 宿主进程里没有这些类
BUNDLED_JARS="libs/dexkit-2.0.4.jar libs/kotlin-stdlib.jar libs/annotations.jar"

# androidx：已解开的 AAR 目录（libs/aar/*.aar → libs/x/<name>/）
# CustomCardView / CustomRecyclerView / CustomConstraintLayout 需要真超类，
# 而这些控件的代码引用各自包的 R.styleable，所以 res 必须逐包编译并生成对应 R。
AARX=libs/x
AAR_JARS=""
EXTRA_PKGS=""
if [ -d "$AARX" ]; then
    for d in "$AARX"/*/; do
        [ -f "$d/classes.jar" ] && AAR_JARS="$AAR_JARS $d/classes.jar"
        pkg=$(grep -oP 'package="\K[^"]+' "$d/AndroidManifest.xml" 2>/dev/null | head -1)
        [ -n "$pkg" ] && EXTRA_PKGS="${EXTRA_PKGS:+$EXTRA_PKGS:}$pkg"
    done
fi
# libs/aar 下的独立 jar（annotation / collection / lifecycle-common 等传递依赖）
for j in libs/aar/*.jar; do
    [ -f "$j" ] && AAR_JARS="$AAR_JARS $j"
done

# javac 的 -classpath 用冒号分隔；d8 的输入是空格分隔的文件列表
CP="$XPOSED:$(echo $BUNDLED_JARS | tr ' ' ':')"
[ -n "$AAR_JARS" ] && CP="$CP:$(echo $AAR_JARS | tr ' ' ':')"

rm -rf $OUT && mkdir -p $OUT/classes $OUT/flat $OUT/gen

echo "[1/8] aapt2 compile 本项目 res"
$BT/aapt2 compile --dir res -o $OUT/res.zip

echo "[2/8] aapt2 compile androidx res"
R_ARGS="-R $OUT/res.zip"
if [ -d "$AARX" ]; then
    for d in "$AARX"/*/; do
        n=$(basename "$d")
        [ -d "$d/res" ] || continue
        [ "$(find "$d/res" -type f | wc -l)" -gt 0 ] || continue
        $BT/aapt2 compile --dir "$d/res" -o "$OUT/flat/$n.zip" >/dev/null
        R_ARGS="$R_ARGS -R $OUT/flat/$n.zip"
        echo "    $n"
    done
fi

echo "[3/8] aapt2 link（--extra-packages 生成各 androidx 包的 R）"
$BT/aapt2 link -o $OUT/base.apk -I $PLATFORM \
    --manifest AndroidManifest.xml -A assets \
    $R_ARGS --auto-add-overlay \
    ${EXTRA_PKGS:+--extra-packages "$EXTRA_PKGS"} \
    --java $OUT/gen
echo "    R.java: $(find $OUT/gen -name 'R.java' | wc -l) 个"

echo "[4/8] javac"
javac -source 8 -target 8 -nowarn -bootclasspath $PLATFORM -classpath "$CP" \
    -d $OUT/classes \
    $(find src -name "*.java") $(find $OUT/gen -name "*.java") \
    2>&1 | grep -v 'bootstrap class path' | tee $OUT/javac.log
if grep -q "error:" $OUT/javac.log; then exit 1; fi

echo "[5/8] d8 dex（DexKit + kotlin-stdlib + androidx）"
# kotlin-stdlib 用到 java.util.function 等，需 desugar；--min-api 与 minSdkVersion 26 一致
# androidx 进来后方法数接近 64K，开 multi-dex 以防越界
$BT/d8 --lib $PLATFORM --lib $XPOSED --release --min-api 26 \
    --output $OUT $(find $OUT/classes -name "*.class") $BUNDLED_JARS $AAR_JARS

echo "[6/8] native 库"
# libdexkit.so 必须在 APK 的 lib/<abi>/ 下，System.loadLibrary 才找得到
rm -rf $OUT/lib && mkdir -p $OUT/lib
cp -r jni/* $OUT/lib/
(cd $OUT && zip -q -r base.apk lib)

echo "[7/8] zip dex + align"
# 注意：此后处于 $OUT 内，仓库根的相对路径需前置 ../
cd $OUT
zip -j -q base.apk classes*.dex
$BT/zipalign -f 4 base.apk aligned.apk

echo "[8/8] sign"
$BT/apksigner sign --ks "../$STORE_FILE" --ks-pass "pass:$STORE_PASS" \
    --ks-key-alias "$KEY_ALIAS" --key-pass "pass:$KEY_PASS" \
    --out aplm-dl-v$VER.apk aligned.apk
echo "产物: out/aplm-dl-v$VER.apk"
ls -la aplm-dl-v*.apk
echo "--- APK 内容抽查 ---"
unzip -l aplm-dl-v$VER.apk | grep -E 'lib/|classes.*\.dex'
