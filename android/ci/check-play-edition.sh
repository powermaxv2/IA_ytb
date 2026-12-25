#!/usr/bin/env bash
# Usage: check-play-edition.sh <build-tools folder> <app-play.apk>
#
# The Google Play edition (core/Edition.kt) is cut out of the full one when it is built. Fails when something that Google
# Play refuses is still in it: a permission, a component, the code or a library of the downloader, of the YouTube player or
# of the updates; or when a native library is missing or not made for the phones with 16 KB pages.
set -euo pipefail

tools=${1:?"Usage : $0 <build-tools> <apk>"}
apk=${2:?"Usage : $0 <build-tools> <apk>"}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
failed=0
fail() { echo "::error::Édition Google Play : $1"; failed=1; }

unzip -q "$apk" -d "$work/apk"
"$tools/aapt" dump xmltree "$apk" AndroidManifest.xml > "$work/manifest.txt"
"$tools/aapt" dump badging "$apk" > "$work/badging.txt"
grep -q "^package: name='com.powermaxv2.gulp'" "$work/badging.txt" || fail "identifiant inattendu"
grep -q "^targetSdkVersion:'36'" "$work/badging.txt" || fail "targetSdkVersion inattendu"

for name in REQUEST_INSTALL_PACKAGES UPDATE_PACKAGES_WITHOUT_USER_ACTION USE_EXACT_ALARM READ_MEDIA_ MANAGE_EXTERNAL_STORAGE \
  QUERY_ALL_PACKAGES FOREGROUND_SERVICE DownloadService UpdateCheckJob InstallStatusReceiver AppReplacedReceiver UpdateEntry; do
  ! grep -q "$name" "$work/manifest.txt" || fail "$name est dans le manifeste"
done

# The classes of the app are renamed by R8: what its code says and calls is not.
[ -s "$work/apk/classes.dex" ] || fail "code introuvable"
cat "$work"/apk/classes*.dex "$work"/apk/assets/i18n/* > "$work/code.bin"
for text in com/yausername androidx/media3 yt-dlp googlevideo youtubei ytInitial releases/download api.github.com /maven2 \
  PackageInstaller DexClassLoader; do
  ! LC_ALL=C grep -aqF -- "$text" "$work/code.bin" || fail "« $text » est resté dans le code"
done

! ls "$work"/apk/lib | grep -vxE "arm64-v8a|x86_64" || fail "processeur 32 bits"
for abi in arm64-v8a x86_64; do
  [ -s "$work/apk/lib/$abi/libgulpffmpeg.so" ] || fail "FFmpeg absent ($abi)"
  for library in "$work/apk/lib/$abi"/*.so; do
    name=$(basename "$library")
    case $name in libpython* | libqjs* | libquickjs* | libffmpeg* | *.zip.so) fail "$name ($abi)" ;; esac
    pages=$(readelf -lW "$library" | awk '$1 == "LOAD" { print $NF }' | sort -u)
    for page in $pages; do [ $((page)) -ge 16384 ] || fail "$name ($abi) : pages de $((page)) octets"; done
  done
done
grep -aq -- "--enable-gpl\|--enable-nonfree" "$work/apk/lib/arm64-v8a/libavutil.so" && fail "FFmpeg compilé sous GPL"

[ "$failed" = 0 ] || exit 1
echo "Édition Google Play : rien d'interdit trouvé."
