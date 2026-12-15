#!/usr/bin/env bash
# Build + sign the AMOLED-themed Amazon APK.
# Usage: ./build_apk.sh            (reuses decoded tree)
set -euo pipefail
cd /tmp/opencode/amazon

DEX_SLOT=13   # original APK has classes.dex..classes12.dex; next free slot is 13

echo "==> 1/5 compiling theme engine"
AJ="$HOME/Android/Sdk/platforms/android-36/android.jar"
D8="$HOME/Android/Sdk/build-tools/36.0.0/d8"
rm -rf build/out build/dex && mkdir -p build/out build/dex
javac -source 1.8 -target 1.8 -bootclasspath "$AJ" -d build/out \
      build/AmoledTheme.java build/ThemeChooserActivity.java build/NativeDark.java 2>/dev/null
"$D8" --min-api 28 --lib "$AJ" --output build/dex build/out/com/amazon/theme/*.class

echo "==> 2/5 patching smali + resources"
mkdir -p full/assets/amoled
cp build/theme.js full/assets/amoled/theme.js
python3 build/patch_smali.py
python3 build/patch_resources.py
python3 build/patch_skin.py
python3 build/patch_manifest.py

echo "==> 3/5 apktool build"
java -Xmx3g -jar apktool.jar b -f -o built-unsigned.apk full > apktool-build.log 2>&1
tail -1 apktool-build.log

echo "==> 4/5 injecting classes${DEX_SLOT}.dex"
rm -f work.apk aligned.apk
cp built-unsigned.apk work.apk
cp build/dex/classes.dex "classes${DEX_SLOT}.dex"
zip -q work.apk "classes${DEX_SLOT}.dex"

echo "==> 5/5 align + sign"
zipalign -f -p 4 work.apk aligned.apk
apksigner sign --ks amoled.keystore --ks-pass pass:amoled123 --key-pass pass:amoled123 \
    --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
    --out amazon-amoled.apk aligned.apk
apksigner verify amazon-amoled.apk
ls -lh amazon-amoled.apk
unzip -l amazon-amoled.apk | grep -E "classes1[23].dex"
