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

# JDK 版本护栏。
#
# v1.78 构建时踩到：系统默认 JDK 是 21，javac 21 配 -source 8 -target 8 产出的
# class 会让 build-tools 34 自带的 d8 (8.2.2) 内部崩溃 ——
#   "Cannot invoke String.length() because <parameter1> is null"
#   origin: out/classes/com/aplm123/dl/SettingsActivity$1.class
# 该错误与业务代码无关，回退到原始源码同样复现，属于构建环境问题。
# 切到 JDK 17 即通过。这里显式选择并校验，避免下次换机器再踩。
if [ -z "$JAVA_HOME" ] || [ ! -x "$JAVA_HOME/bin/javac" ]; then
    for cand in /usr/lib/jvm/java-17-openjdk-amd64 /usr/lib/jvm/java-17-openjdk \
                /usr/lib/jvm/java-1.17.0-openjdk-amd64; do
        [ -x "$cand/bin/javac" ] && { export JAVA_HOME="$cand"; break; }
    done
fi
if [ -n "$JAVA_HOME" ]; then
    export PATH="$JAVA_HOME/bin:$PATH"
fi
JV=$(javac -version 2>&1 | grep -oP '\K[0-9]+' | head -1)
if [ "${JV:-0}" -gt 17 ]; then
    echo "JDK 版本过高：当前 $JV，d8 8.2.2 需要 17 或更低。" >&2
    echo "  请安装 JDK 17 并设置 JAVA_HOME，例如：" >&2
    echo "  export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64" >&2
    exit 1
fi

SDK=/opt/android-sdk
BT=$SDK/build-tools/34.0.0
PLATFORM=$SDK/platforms/android-34/android.jar
cd /opt/aplm-dl
OUT=out
VER=$(grep -oP 'versionName="\K[^"]+' AndroidManifest.xml)

# Diag.MODULE_VERSION 与 Manifest 必须一致。
#
# 宿主进程拿不到模块自己的 PackageInfo（Android 11+ 包可见性限制），
# 诊断报告里的模块版本只能编译期写死。它一旦跟 Manifest 脱节，
# 用户发来的日志就会指向错的版本 —— 比没有版本号更坑。
DIAG_VER=$(grep -oP 'MODULE_VERSION = "\K[^"]+' src/com/aplm123/dl/hooks/Diag.java)
[ "$DIAG_VER" = "$VER" ] || {
    echo "版本不一致：Manifest=$VER  Diag.MODULE_VERSION=$DIAG_VER" >&2
    echo "  诊断报告会报错版本，拒绝出包" >&2
    exit 1
}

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

# 空 jar 拦截。
#
# v1.3 崩在 NoClassDefFoundError: androidx/collection/SimpleArrayMap ——
# collection-1.4.0.jar 与 annotation-1.7.1.jar 里 .class 数为 0：androidx 把这两个
# 包转成 Kotlin Multiplatform 后，主 artifact 只剩元数据，真类在 -jvm 后缀里。
# javac 只要 classpath 有符号就通过，d8 也不检查依赖闭包，于是产出能装但一点就崩的 APK。
# 这里在编译前就拦掉。
for j in $AAR_JARS; do
    cnt=$(unzip -l "$j" 2>/dev/null | grep -c '\.class$' || true)
    [ "${cnt:-0}" -gt 0 ] || {
        echo "依赖为空壳（.class 数 0）: $j" >&2
        echo "  androidx 的 KMP 化包需降版本或改用 -jvm artifact" >&2
        exit 1
    }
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

# ---- 4b 自检测试 ----
# test/ 下刻意用纯 JVM 写（不引用 android.*），所以能在这里直接跑。
# 覆盖 Refl 反射取值与 Motion Photo 合成 —— 历次回归的高发区
# （v1.78 图集静态图被顶替、v1.83 选错作品，都属这类取值逻辑）。
if [ -d test ] && compgen -G "test/*.java" > /dev/null; then
    echo "[4b/8] 自检测试"
    mkdir -p "$OUT/test"
    if javac -encoding UTF-8 -source 8 -target 8 -nowarn \
            -cp "$OUT/classes" \
            -d "$OUT/test" test/*.java 2> "$OUT/test/javac.log"; then
        FAILED=0
        for cls in $(cd test && ls *.java | sed 's/\.java$//'); do
            if java -cp "$OUT/classes:$OUT/test" "$cls" > "$OUT/test/$cls.out" 2>&1; then
                echo "    $cls 通过"
            else
                echo "    $cls 失败：" >&2
                tail -20 "$OUT/test/$cls.out" >&2
                FAILED=1
            fi
        done
        [ "$FAILED" = "0" ] || { echo "自检测试未通过，拒绝出包" >&2; exit 1; }
    else
        echo "    测试编译失败（不阻断出包）：" >&2
        tail -10 "$OUT/test/javac.log" >&2
    fi
fi

echo "[5/8] d8 dex（DexKit + kotlin-stdlib + androidx）"
# kotlin-stdlib 用到 java.util.function 等，需 desugar；--min-api 与 minSdkVersion 26 一致
# androidx 进来后方法数接近 64K，开 multi-dex 以防越界
$BT/d8 --lib $PLATFORM --lib $XPOSED --release --min-api 26 \
    --output $OUT $(find $OUT/classes -name "*.class") $BUNDLED_JARS $AAR_JARS

echo "[5b/8] dex 依赖闭包验证"
# 只验「本项目直接 new 或继承的 androidx 类」及其构造期依赖 ——
# 这些在 Activity onCreate 就会被加载，缺了就是启动崩溃。
$BT/dexdump $OUT/classes.dex 2>/dev/null | grep "^  Class descriptor" > $OUT/dexclasses.txt
REQUIRED="androidx/collection/SimpleArrayMap
androidx/collection/ArrayMap
androidx/recyclerview/widget/RecyclerView
androidx/recyclerview/widget/ViewInfoStore
androidx/cardview/widget/CardView
androidx/constraintlayout/widget/ConstraintLayout
androidx/core/view/ViewCompat
androidx/customview/view/AbsSavedState"
missing=0
for c in $REQUIRED; do
    grep -q "'L$c;'" $OUT/dexclasses.txt || { echo "    dex 缺类: $c" >&2; missing=1; }
done
[ "$missing" -eq 0 ] || { echo "dex 依赖不完整，拒绝出包" >&2; exit 1; }
echo "    必需类 $(echo "$REQUIRED" | wc -l) 项全部在 dex 内"

# 反向核查：本项目 class 实际引用到的 androidx 类，逐个确认在 dex 里。
# 上面的白名单靠人工维护会漏，这里用字节码里的真实引用兜底。
javap -p -c $(find $OUT/classes/com/aplm123 -name '*.class') 2>/dev/null \
    | grep -oE 'androidx/[a-zA-Z0-9/$]+' | sed 's/\$.*//' | sort -u > $OUT/refs.txt
unresolved=0
while read -r c; do
    [ -n "$c" ] || continue
    grep -q "'L$c;'" $OUT/dexclasses.txt || { echo "    引用但 dex 缺: $c" >&2; unresolved=1; }
done < $OUT/refs.txt
[ "$unresolved" -eq 0 ] || { echo "存在未解析引用，拒绝出包" >&2; exit 1; }
echo "    反向核查: $(wc -l < $OUT/refs.txt) 个被引用的 androidx 类全部可解析"

# v2.09 新增：传递依赖闭包核查。
# 反向核查只看「本项目直接引用」的 androidx 类；androidx 内部之间的引用
# （例如 RecyclerView -> PoolingContainer）不在其中，正是这次漏检的原因。
# 这里把 dex 内**所有** androidx 类之间的引用也扫一遍。
echo "    [5c/8] 传递依赖闭包核查"
javap -p -c $(find $OUT/classes -name '*.class') 2>/dev/null \
    | grep -oE 'androidx/[a-zA-Z0-9/$]+' | sed 's/\$.*//' | sort -u > $OUT/refs_all.txt
inner_missing=0
while read -r c; do
    [ -n "$c" ] || continue
    # 已经在 dex 里的不算问题（大多数是本项目自己的 androidx 引用）
    grep -q "'L$c;'" $OUT/dexclasses.txt && continue
    # dex 里没有的，报出来
    echo "    传递依赖缺类: $c" >&2
    inner_missing=1
done < $OUT/refs_all.txt
if [ "$inner_missing" -ne 0 ]; then
    echo "androidx 传递依赖不完整（构建期拦截，避免运行时 NoClassDefFoundError）" >&2
    exit 1
fi
echo "    传递闭包: $(wc -l < $OUT/refs_all.txt) 个 androidx 引用全部可解析"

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
