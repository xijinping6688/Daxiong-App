#!/usr/bin/env bash
# 大雄手动构建链：aapt2 → javac → d8 → 加 .so → zipalign → apksigner
# 前置：.toolchain/jdk（Temurin 21）、.toolchain/android-sdk（platform-35 + build-tools 35）、
#       libs/libmihomo-android-v0.3.23.aar、libs/kotlin-stdlib-2.0.21.jar
set -euo pipefail
cd "$(dirname "$0")"
export JAVA_HOME="$PWD/.toolchain/jdk"
export PATH="$JAVA_HOME/bin:$PATH"
SDK="$PWD/.toolchain/android-sdk"
BT="$SDK/build-tools/34.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
AAR="libs/libmihomo-android-v0.3.23.aar"
KOTLIN="libs/kotlin-stdlib-2.0.21.jar"
XZJAR="libs/xz-1.10.jar"
ZXING="libs/zxing-core-3.5.3.jar"
OUT="build"
rm -rf "$OUT/gen" "$OUT/classes" "$OUT/dex" "$OUT/apk"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex" "$OUT/apk/lib/arm64-v8a" "$OUT/aar"

# 1. 解 AAR（只取 arm64 核心，控制体积）
(cd "$OUT/aar" && unzip -o -q "../../$AAR" classes.jar "jni/arm64-v8a/*")
cp "$OUT/aar/jni/arm64-v8a/libclash.so" "$OUT/aar/jni/arm64-v8a/libmihomo-jni.so" "$OUT/apk/lib/arm64-v8a/"

# 2. 资源编译 + 链接
"$BT/aapt2" compile --dir res -o "$OUT/gen/res.zip"
"$BT/aapt2" link -o "$OUT/gen/base.apk" -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml --java "$OUT/gen" "$OUT/gen/res.zip" \
  --min-sdk-version 26 --target-sdk-version 34 --version-code 21 --version-name 0.02

# 3. Java 编译（纯 Java，无 androidx）
find src "$OUT/gen" -name "*.java" > "$OUT/sources.txt"
"$JAVA_HOME/bin/javac" -encoding UTF-8 -source 8 -target 8 \
  -classpath "$ANDROID_JAR:$OUT/aar/classes.jar:$KOTLIN:$XZJAR:$ZXING" \
  -d "$OUT/classes" @"$OUT/sources.txt"

# 4. dex（含核心 facade 与 kotlin-stdlib）
"$BT/d8" --release --min-api 26 --lib "$ANDROID_JAR" --output "$OUT/dex" \
  $(find "$OUT/classes" -name "*.class") "$OUT/aar/classes.jar" "$KOTLIN" "$XZJAR" "$ZXING"

# 5. 组装 APK：base.apk + classes.dex + lib/arm64-v8a/*.so
cp "$OUT/gen/base.apk" "$OUT/apk/unsigned.apk"
cp "$OUT/dex/classes.dex" "$OUT/apk/classes.dex"
mkdir -p "$OUT/apk/assets/geo"
# GEO 数据库 xz 预压缩（首次连接解压一次），比 zip deflate 再小约 2.3MB
xz -9 -c geo/country.mmdb > "$OUT/apk/assets/geo/country.mmdb.xz"
xz -9 -c geo/geosite.dat > "$OUT/apk/assets/geo/geosite.dat.xz"
# 瘦身：核心 .so 与 dex 压缩存放（extractNativeLibs=true，安装时解压，不影响启动速度）
(cd "$OUT/apk" && zip -q -9 unsigned.apk classes.dex lib/arm64-v8a/libclash.so lib/arm64-v8a/libmihomo-jni.so)
(cd "$OUT/apk" && zip -q -0 unsigned.apk assets/geo/country.mmdb.xz assets/geo/geosite.dat.xz)

# 6. 对齐 + 签名（自签测试包，keystore 在工程内生成一次）
"$BT/zipalign" -f -p 4 "$OUT/apk/unsigned.apk" "$OUT/apk/aligned.apk"
if [ ! -f daxiong-release.keystore ]; then
  "$JAVA_HOME/bin/keytool" -genkeypair -keystore daxiong-release.keystore \
    -alias daxiong -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$KEYSTORE_PASS" -keypass "$KEYSTORE_PASS" \
    -dname "CN=Daxiong, O=Anthony, C=CN"
fi
mkdir -p dist
"$BT/apksigner" sign --ks daxiong-release.keystore \
  --ks-pass "pass:$KEYSTORE_PASS" --key-pass "pass:$KEYSTORE_PASS" \
  --out dist/Daxiong-v0.02-arm64.apk "$OUT/apk/aligned.apk"
echo "BUILD OK: dist/Daxiong-v0.02-arm64.apk"
ls -lh dist/Daxiong-v0.02-arm64.apk
sha256sum dist/Daxiong-v0.02-arm64.apk
