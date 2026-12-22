#!/bin/bash
# Builds build/dist/Skil-<version>-<arch>.dmg for the architecture of the JDK in use.
#
#   scripts/package-macos.sh 1.2.0
#
# Needs a JDK 25 with jlink and jpackage. JAVA_HOME is used when it is one, otherwise the JDK the Kotlin Toolchain
# downloaded.
#
#   SIGN_IDENTITY   "Developer ID Application: …" from the keychain. Without it the app is signed ad hoc, and macOS asks
#                   people to approve it before its first launch.
#   NOTARY_PROFILE  Profile saved with `xcrun notarytool store-credentials`. Needs SIGN_IDENTITY.
set -euo pipefail
cd "$(dirname "$0")/.."

R8_VERSION=9.6.3
R8_SHA256=1b6a1ae2e088c7821256c71e1e5df7b0d0b1e4ed397bede779bfe116754895ac

die() { echo "error: $*" >&2; exit 1; }
step() { echo "==> $*"; }

version=${1:-}
# jpackage refuses a major version of 0 on macOS.
[[ $version =~ ^[1-9][0-9]*\.[0-9]+\.[0-9]+$ ]] || die "usage: $0 <major.minor.patch>, starting at 1.0.0"

is_jdk25() { [[ -x $1/bin/jpackage ]] && grep -q '^JAVA_VERSION="25[".]' "$1/release"; }
jdk=${JAVA_HOME:-}
if [[ -z $jdk ]] || ! is_jdk25 "$jdk"; then
  jdk=
  for candidate in "$HOME"/Library/Caches/JetBrains/Kotlin/extract.cache/*OpenJDK25*/*/Contents/Home; do
    if is_jdk25 "$candidate"; then jdk=$candidate; fi
  done
  [[ -n $jdk ]] || die "set JAVA_HOME to a JDK 25"
fi
case $(sed -n 's/^OS_ARCH="\(.*\)"/\1/p' "$jdk/release") in
  aarch64) arch=arm64 ;;
  x86_64) arch=x64 ;;
  *) die "unknown architecture in $jdk/release" ;;
esac

work=build/package/$arch
dist=build/dist
app=$work/Skil.app
dmg=$dist/Skil-$version-$arch.dmg
rm -rf "$work"
mkdir -p "$work/input" "$work/resources" build/tools "$dist"

step "Compiling"
./kotlin package -m desktopApp -f executable-jar
unzip -q build/tasks/_desktopApp_executableJarJvm/desktopApp-jvm-executable.jar 'BOOT-INF/lib/*' -d "$work"
libs=$work/BOOT-INF/lib

# Skiko ships its native library for every system in one jar. Only this Mac's goes in the app, outside the jar, so it
# is covered by the signature and never unpacked to ~/.skiko.
unzip -q "$libs"/skiko-awt-runtime-all-*.jar "libskiko-macos-$arch.dylib" -d "$work/input"
rm "$libs"/skiko-awt-runtime-all-*.jar

step "Shrinking"
r8=build/tools/r8-$R8_VERSION.jar
[[ -f $r8 ]] || curl -sSfL --retry 3 -o "$r8" "https://dl.google.com/dl/android/maven2/com/android/tools/r8/$R8_VERSION/r8-$R8_VERSION.jar"
echo "$R8_SHA256  $r8" | shasum -a 256 -c --status || die "$r8 has the wrong checksum, delete it and try again"
"$jdk/bin/java" -cp "$r8" com.android.tools.r8.R8 --release --classfile --lib "$jdk" \
  --pg-conf packaging/r8.pro --output "$work/input/skil.jar" "$libs"/*.jar 2>&1 | { grep -v "^Warning: Resource 'META-INF/.*already exists" || true; }
# Leftovers that only matter to build tools.
zip -qd "$work/input/skil.jar" module-info.class 'META-INF/versions/*' 'META-INF/maven/*' 'META-INF/proguard/*' 'META-INF/com.android.tools/*' DebugProbesKt.bin

"$jdk/bin/java" -cp "$work/input/skil.jar" packaging/VerifyJar.java "$work/input/skil.jar"

step "Linking the Java runtime"
modules=$("$jdk/bin/jdeps" --print-module-deps --ignore-missing-deps --multi-release 25 "$work/input/skil.jar")
# jdk.unsupported has sun.misc.Unsafe, which jdeps doesn't report.
"$jdk/bin/jlink" --add-modules "$modules,jdk.unsupported" --output "$work/runtime" \
  --strip-debug --strip-native-commands --no-header-files --no-man-pages --compress zip-9

# Local symbols are only useful to a debugger. The files are signed again below.
find "$work/input" "$work/runtime" -name '*.dylib' -exec strip -x {} + 2>&1 | { grep -v 'invalidate the code signature' || true; }

step "Creating Skil.app"
"$jdk/bin/jimage" extract --dir "$work/template" --include 'regex:.*/Info-lite.plist.template' "$jdk/lib/modules"
template=$(find "$work/template" -name Info-lite.plist.template)
sed -e "s|<string>10.11</string>|<string>11.0</string>|" -e '/NSMicrophoneUsageDescription/,/<\/string>/d' "$template" > "$work/resources/Info.plist"
# The launcher fills in $APPDIR.
# shellcheck disable=SC2016
"$jdk/bin/jpackage" --type app-image --dest "$work" --resource-dir "$work/resources" \
  --name Skil --app-version "$version" --copyright "© $(date +%Y) Fajar Ulin Nuha" \
  --icon packaging/macos/icon.icns --mac-package-identifier com.fajarnuha.skil --mac-app-category developer-tools \
  --input "$work/input" --main-jar skil.jar --main-class com.fajarnuha.skil.MainKt --runtime-image "$work/runtime" \
  --java-options '-Dskiko.library.path=$APPDIR' \
  --java-options --enable-native-access=ALL-UNNAMED \
  --java-options -XX:+UseSerialGC

step "Signing"
identity=${SIGN_IDENTITY:--}
sign=(codesign --force --options runtime --sign "$identity")
if [[ $identity != - ]]; then sign+=(--timestamp); fi
find "$app/Contents" -type f \( -name '*.dylib' -o -name jspawnhelper \) -exec "${sign[@]}" --entitlements packaging/macos/entitlements.plist {} + 2>&1 | { grep -v 'replacing existing signature' || true; }
"${sign[@]}" "$app/Contents/runtime"
"${sign[@]}" --entitlements packaging/macos/entitlements.plist "$app"
codesign --verify --deep --strict "$app"

step "Creating the disk image"
mkdir "$work/image"
cp -R "$app" "$work/image/"
ln -s /Applications "$work/image/Applications"
rm -f "$dmg"
# hdiutil sometimes reports "Resource busy" while macOS is still scanning the files.
for attempt in 1 2 3; do
  if hdiutil create -quiet -volname Skil -srcfolder "$work/image" -fs HFS+ -format ULMO -ov "$dmg"; then break; fi
  [[ $attempt -lt 3 ]] || die "hdiutil failed"
  sleep 5
done
if [[ $identity != - ]]; then codesign --sign "$identity" --timestamp "$dmg"; fi

if [[ -n ${NOTARY_PROFILE:-} ]]; then
  [[ $identity != - ]] || die "NOTARY_PROFILE needs SIGN_IDENTITY"
  step "Notarizing"
  xcrun notarytool submit "$dmg" --keychain-profile "$NOTARY_PROFILE" --wait
  xcrun stapler staple "$dmg"
fi

echo "$dmg: $(du -h "$dmg" | cut -f1 | tr -d ' '), installed $(du -sh "$app" | cut -f1 | tr -d ' ')"
