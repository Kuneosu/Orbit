#!/bin/bash
set -euo pipefail
cd -- "$(dirname -- "$0")"

app="$PWD/build/Orbit.app"
if [[ -L build || -L .build || -L "$app" ]]; then
    echo "빌드 경로에 심볼릭 링크가 있습니다. 실제 폴더를 사용해 주세요." >&2
    exit 1
fi
plutil -lint Resources/Info.plist
if [[ -e "$app" ]]; then
    bundle_id=$(plutil -extract CFBundleIdentifier raw "$app/Contents/Info.plist" 2>/dev/null || true)
    if [[ "$bundle_id" != "dev.orbitmeter.macos" ]]; then
        echo "기존 build/Orbit.app의 번들 ID를 확인할 수 없어 교체하지 않았습니다." >&2
        exit 1
    fi
fi

swift build -c release --product Orbit
bin=$(swift build -c release --show-bin-path)
mkdir -p build
stage=$(mktemp -d "$PWD/build/.orbit.XXXXXXXX")

# 서명 검증이 끝난 번들만 교체한다. 교체에 실패하면 이전 빌드를 복원한다.
cleanup() {
    if [[ -d "$stage/previous.app" && ! -e "$app" ]]; then
        mv "$stage/previous.app" "$app" || return 1
    fi
    rm -rf -- "$stage"
}
trap cleanup EXIT

bundle="$stage/Orbit.app"
mkdir -p "$bundle/Contents/MacOS" "$bundle/Contents/Resources"
install -m 755 "$bin/Orbit" "$bundle/Contents/MacOS/Orbit"
# 디버그 심볼에 포함된 개발자 로컬 경로는 배포 번들에서 제거한다.
binary="$bundle/Contents/MacOS/Orbit"
if codesign -d "$binary" >/dev/null 2>&1; then
    codesign --remove-signature "$binary"
fi
strip -S -x "$binary"
if LC_ALL=C grep -aq '/Users/' "$binary"; then
    echo "실행 파일에 사용자 경로가 남아 있습니다." >&2
    exit 1
fi
install -m 644 Resources/Info.plist "$bundle/Contents/Info.plist"
swift -module-cache-path "$PWD/.build/ModuleCache" Tools/MakeIcon.swift "$stage/Orbit.iconset"
iconutil --convert icns --output "$bundle/Contents/Resources/Orbit.icns" "$stage/Orbit.iconset"
codesign --force --sign - --timestamp=none "$bundle"
codesign --verify --strict --verbose=2 "$bundle"

if [[ -d "$app" ]]; then
    mv "$app" "$stage/previous.app"
fi
mv "$bundle" "$app"
printf '빌드 완료  %s\n' "$app"
