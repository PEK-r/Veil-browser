#!/bin/bash
# Build script for Veil Android browser (Gradle-free, Termux-friendly)
# Usage:
#   ANDROID_JAR=/path/to/android.jar ./build.sh
#   export ANDROID_HOME=/path/to/android-sdk && ./build.sh

set -euo pipefail

# === Configuration ===
APP_NAME="Veil"
PACKAGE="com.nai.veil"
MANIFEST="AndroidManifest.xml"
SRC_DIR="src"
RES_DIR="res"
ASSETS_DIR="assets"
OUTPUT_DIR="build"
CLASSES_DIR="$OUTPUT_DIR/classes"
DEX_DIR="$OUTPUT_DIR/dex"
APK_UNSIGNED="$OUTPUT_DIR/Veil-unsigned.apk"
APK_ALIGNED="$OUTPUT_DIR/Veil-aligned.apk"
APK_SIGNED="$OUTPUT_DIR/$APP_NAME.apk"
KEYSTORE="$OUTPUT_DIR/debug.keystore"
KEY_ALIAS="androiddebugkey"

# === Tool checks ===
for tool in aapt2 d8 zipalign apksigner javac keytool; do
    if ! command -v "$tool" >/dev/null 2>&1; then
        echo "ERROR: Required tool '$tool' not found in PATH"
        echo "Install with: pkg install android-tools openjdk-17"
        exit 1
    fi
done

# Define tool variables for use in steps
AAPT2=aapt2
D8=d8
ZIPALIGN=zipalign
APKSIGNER=apksigner

# === Environment ===
# Allow explicit ANDROID_JAR override
if [ -n "${ANDROID_JAR:-}" ]; then
    ANDROID_JAR="$ANDROID_JAR"
else
    ANDROID_HOME="${ANDROID_HOME:-$HOME/android-sdk}"
    if [ ! -d "$ANDROID_HOME" ]; then
        echo "ERROR: ANDROID_HOME directory not found at $ANDROID_HOME"
        echo "Please set ANDROID_HOME to the location of your Android SDK, or install the Android SDK in Termux."
        echo "Example: export ANDROID_HOME=$HOME/android-sdk"
        exit 1
    fi
    # Find latest platform
    PLATFORM_DIR=$(ls -d "$ANDROID_HOME"/platforms/android-* 2>/dev/null | sort -V | tail -n1)
    if [ -z "$PLATFORM_DIR" ]; then
        echo "ERROR: No Android platform found in $ANDROID_HOME/platforms/"
        exit 1
    fi
    ANDROID_JAR="$PLATFORM_DIR/android.jar"
fi

if [ -z "$ANDROID_JAR" ] || [ ! -f "$ANDROID_JAR" ]; then
    echo "ERROR: android.jar not found. Set ANDROID_HOME or ANDROID_JAR."
    exit 1
fi

echo "[Veil] Using android.jar: $ANDROID_JAR"

# === Steps ===
echo "[Veil] Cleaning output directory..."
rm -rf "$OUTPUT_DIR"
mkdir -p "$CLASSES_DIR" "$DEX_DIR"

echo "[Veil] Compiling resources with aapt2..."
# First compile resources to flat files
$AAPT2 compile --dir "$RES_DIR" -o "$OUTPUT_DIR/compiled_res.zip"

# Then link everything
$AAPT2 link \
    -o "$OUTPUT_DIR/resources.apk" \
    -I "$ANDROID_JAR" \
    --manifest "$MANIFEST" \
    -R "$OUTPUT_DIR/compiled_res.zip" \
    --auto-add-overlay \
    --java "$CLASSES_DIR"

echo "[Veil] Compiling Java sources with javac..."
# Find all .java files under src/
find "$SRC_DIR" -name "*.java" > "$OUTPUT_DIR/sources.list"

# Include generated R.java in compilation
find "$CLASSES_DIR" -name "R.java" >> "$OUTPUT_DIR/sources.list" 2>/dev/null || true

# Compile
javac -d "$CLASSES_DIR" -sourcepath "$SRC_DIR" -cp "$ANDROID_JAR" @"$OUTPUT_DIR/sources.list"

echo "[Veil] Converting bytecode with d8..."
# Find all class files recursively
find "$CLASSES_DIR" -name "*.class" > "$OUTPUT_DIR/classes.list"
$D8 --lib "$ANDROID_JAR" --output "$DEX_DIR" @"$OUTPUT_DIR/classes.list"
if [ ! -f "$DEX_DIR/classes.dex" ]; then
    echo "ERROR: d8 failed to produce classes.dex"
    exit 1
fi

# Zip into unsigned APK
# First combine everything into a single folder
mkdir -p "$OUTPUT_DIR/package/assets"
cp -r "$ASSETS_DIR"/* "$OUTPUT_DIR/package/assets/" 2>/dev/null || true
cp "$DEX_DIR/classes.dex" "$OUTPUT_DIR/package/classes.dex"

# Create a fresh unsigned APK from resources.apk
cp "$OUTPUT_DIR/resources.apk" "$APK_UNSIGNED"

# Add dex and assets
cd "$OUTPUT_DIR/package"
zip -r "../../$APK_UNSIGNED" .
cd ../..

echo "[Veil] Aligning APK with zipalign..."
$ZIPALIGN -p 4 "$APK_UNSIGNED" "$APK_ALIGNED"

echo "[Veil] Signing APK with apksigner..."
# Create a debug keystore if missing
if [ ! -f "$KEYSTORE" ]; then
    keytool -genkeypair \
        -keystore "$KEYSTORE" \
        -alias "$KEY_ALIAS" \
        -keypass android \
        -storepass android \
        -keyalg RSA \
        -keysize 2048 \
        -validity 10000 \
        -dname "CN=Android Debug,O=Android,C=US"
fi

$APKSIGNER sign \
    --ks "$KEYSTORE" \
    --ks-pass pass:android \
    --ks-key-alias "$KEY_ALIAS" \
    --key-pass pass:android \
    --out "$APK_SIGNED" "$APK_ALIGNED"

echo "[Veil] Done! APK: $APK_SIGNED"
cp build/Veil.apk /sdcard/Download