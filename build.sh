#!/usr/bin/env bash
# 一键构建虚拟定位 LSPosed 模块 APK（在设备本机 Ubuntu 容器里跑）
# 依赖：tools/ 下的 android.jar（API 34）、Xposed API 82、r8，以及系统里的 aapt2/zipalign/apksigner/JDK17
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-17-openjdk-arm64}"
export PATH="$JAVA_HOME/bin:$PATH"

SDK_JAR="$ROOT/tools/android-34/android-34-ext12/android.jar"
XPOSED_JAR="$ROOT/tools/api-82.jar"
R8_JAR="$ROOT/tools/r8.jar"
OUT="$ROOT/build"
APK="$ROOT/vloc-1.0.0.apk"

[ -f "$SDK_JAR" ] || { echo "缺 $SDK_JAR"; exit 1; }
[ -f "$XPOSED_JAR" ] || { echo "缺 $XPOSED_JAR"; exit 1; }
[ -f "$R8_JAR" ] || { echo "缺 $R8_JAR"; exit 1; }

rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex"

# 1. 编译资源（layout / values / drawable）
aapt2 compile --dir "$ROOT/app/res" -o "$OUT/res.zip"

# 2. 链接资源、生成 R.java 和基础 APK
aapt2 link -o "$OUT/base.apk" -I "$SDK_JAR" \
  -A "$ROOT/app/assets" \
  --manifest "$ROOT/app/AndroidManifest.xml" \
  --java "$OUT/gen" \
  --min-sdk-version 24 --target-sdk-version 34 \
  --version-code 1 --version-name 1.0.0 \
  "$OUT/res.zip"

# 3. 编译 Java（对着 android.jar 和 Xposed API 编译，它们都不打进包）
find "$ROOT/app/src" "$OUT/gen" -name '*.java' | sort > "$OUT/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 -Xlint:none \
  -bootclasspath "$SDK_JAR:$XPOSED_JAR" \
  -d "$OUT/classes" @"$OUT/sources.txt"

# 4. 转 dex（Xposed API 由 LSPosed 运行时提供，不打包）
find "$OUT/classes" -name '*.class' | sort > "$OUT/classes.txt"
java -cp "$R8_JAR" com.android.tools.r8.D8 \
  --min-api 24 --lib "$SDK_JAR" --classpath "$XPOSED_JAR" \
  --output "$OUT/dex" @"$OUT/classes.txt"

# 5. 把 classes.dex 写进 APK（没有 zip 命令，用 Python zipfile）
python3 - "$OUT/base.apk" "$OUT/dex/classes.dex" "$OUT/unsigned.apk" <<'PY'
import sys, zipfile, shutil
src, dex, dst = sys.argv[1], sys.argv[2], sys.argv[3]
shutil.copyfile(src, dst)
with zipfile.ZipFile(dst, "a", zipfile.ZIP_DEFLATED) as z:
    z.write(dex, "classes.dex")
PY

# 6. 4 字节对齐
zipalign -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

# 7. 签名（没有 keystore 就自动生成一个，后续升级都用它）
if [ ! -f "$ROOT/keystore.jks" ]; then
  keytool -genkeypair -keystore "$ROOT/keystore.jks" -alias vloc \
    -keyalg RSA -keysize 2048 -validity 36500 \
    -storepass android -keypass android \
    -dname "CN=DSH vLoc, OU=DSH, O=DSH, L=Beijing, C=CN"
fi
apksigner sign --ks "$ROOT/keystore.jks" --ks-pass pass:android --key-pass pass:android \
  --min-sdk-version 24 --out "$APK" "$OUT/aligned.apk"
apksigner verify --verbose "$APK"

echo "OK -> $APK"
