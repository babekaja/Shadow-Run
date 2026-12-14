#!/bin/sh
set -eu

project="$(cd "$SRCROOT/.." && pwd)"
version=$(/usr/bin/awk -F'"' '/^filament = / {print $2; exit}' "$project/gradle/libs.versions.toml")
filament_root="$project/.gradle/filament"
sdk="$filament_root/$version/ios"
archive="filament-v$version-ios.tgz"

if [ "${PLATFORM_NAME:-}" = iphoneos ] && [ ! -f "$sdk/lib/universal/libfilament.a" ]; then
    checksum=29d7acf2cd41fb7637b1e20d987cf2ca881f8d52d42578269b5734b4d24edd0a
    mkdir -p "$filament_root/downloads" "$filament_root/$version"
    stage=$(mktemp -d "$filament_root/$version/ios.XXXXXX")
    trap 'rm -rf "$stage"' EXIT
    cached="$filament_root/downloads/$archive"
    if [ ! -f "$cached" ]; then
        /usr/bin/curl --fail --silent --show-error --location --retry 3 --connect-timeout 20 \
            "https://github.com/google/filament/releases/download/v$version/$archive" \
            --output "$stage/$archive"
        printf '%s  %s\n' "$checksum" "$stage/$archive" | /usr/bin/shasum -a 256 -c -
        mv "$stage/$archive" "$cached"
    fi
    printf '%s  %s\n' "$checksum" "$cached" | /usr/bin/shasum -a 256 -c -
    mkdir "$stage/sdk"
    /usr/bin/tar -xzf "$cached" -C "$stage/sdk" --strip-components 1
    if ! /bin/mv -n "$stage/sdk" "$sdk" || [ ! -f "$sdk/lib/universal/libfilament.a" ]; then
        echo "error: Impossible de préparer le SDK Filament $version pour iOS."
        exit 1
    fi
fi

source="$project/androidApp/src/main/assets/shadow"
bundle="$TARGET_BUILD_DIR/$UNLOCALIZED_RESOURCES_FOLDER_PATH/ShadowAssets"
mkdir -p "$bundle/audio" "$bundle/credits"
for folder in characters tracks menu licenses; do
    mkdir -p "$bundle/$folder"
    /usr/bin/rsync -a --delete "$source/$folder/" "$bundle/$folder/"
done
/bin/cp "$source/"*-CREDITS.txt "$bundle/credits/"
/bin/cp "$project/shared/media/Filament-LICENSE.txt" "$bundle/credits/"
/usr/bin/rsync -a --delete --exclude='*.wav' "$project/shared/media/runner-aac/" "$bundle/audio/"
/usr/bin/rsync -a --delete --include='*.wav' --exclude='*' "$source/audio/" "$bundle/audio/"
