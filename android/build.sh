#!/bin/bash
# 최초 실행 때 검증된 런타임 두 개를 준비하고 Android SDK로 APK를 만든다.
set -euo pipefail
cd "$(dirname "$0")"
sdk="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
tools="$sdk/build-tools/36.0.0"
lib="$sdk/platforms/android-36/android.jar"
build=$(mktemp -d "$PWD/../build.XXXXXXXX")
trap 'python3 -c "import shutil,sys;shutil.rmtree(sys.argv[1])" "$build"' EXIT
mkdir -p "$build"/{gen,classes}
src=app/src/main
package=Orbit
cp="$lib"
if [[ ${1:-} = tests ]]; then
    src=tests
    package=OrbitChecks
    cp="$cp:$PWD/../build/Orbit.jar"
fi
aapt=("$tools/aapt2" link --min-sdk-version 31 --target-sdk-version 36 --version-code 8 --version-name 1.3.1 -I "$lib" -o "$build/base.apk" --manifest "$src/AndroidManifest.xml" --java "$build/gen")
if [[ -d "$src/res" ]]; then
    "$tools/aapt2" compile --dir "$src/res" -o "$build/res.zip"
    aapt+=("$build/res.zip")
fi
"${aapt[@]}"
find "$src" "$build/gen" -name '*.java' > "$build/inputs"
javac -encoding UTF-8 --release 11 -classpath "$cp" -d "$build/classes" @"$build/inputs"
jar cf "$build/code.jar" -C "$build/classes" .
"$tools/d8" --lib "$lib" --min-api 31 --output "$build" "$build/code.jar"
if [[ "$package" = Orbit ]]; then
    python3 prepare.py
    mkdir -p ../build/lib/arm64-v8a
    for file in libagy.so libcodex.so; do
        ln -sf "../../../runtime/$file" "../build/lib/arm64-v8a/$file"
    done
    # 파일 크기와 수정 시각만으로 기존 캐시를 신뢰하지 않는다.
    if ! python3 prepare.py --check-zip ../build/runtime.zip >/dev/null 2>&1; then
        (cd ../build && zip -q -3 "$build/runtime.zip" lib/arm64-v8a/libagy.so lib/arm64-v8a/libcodex.so)
        python3 prepare.py --check-zip "$build/runtime.zip"
        mv "$build/runtime.zip" ../build/runtime.zip
    fi
    cp ../build/runtime.zip "$build/packed.apk"
    (cd "$build" && unzip -qo base.apk -d contents && cd contents && zip -q -r -0 ../packed.apk . && mv ../packed.apk ../base.apk)
fi
(
    cd "$build"
    zip -q -3 base.apk classes.dex
    "$tools/zipalign" -P 16 -f 4 base.apk aligned.apk
    "$tools/apksigner" sign --ks "${ORBIT_KEYSTORE:-$HOME/.android/debug.keystore}" --ks-key-alias androiddebugkey --ks-pass pass:android --key-pass pass:android --out "$package.apk" aligned.apk
    "$tools/apksigner" verify "$package.apk"
)
mkdir -p ../build
cp "$build/code.jar" "../build/$package.jar"
mv "$build/$package.apk" "../build/$package.apk"
echo "$PWD/../build/$package.apk"
