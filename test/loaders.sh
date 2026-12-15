#!/usr/bin/env bash
# Run after build.sh on a Linux runner with Xvfb. Verify skin and accessory hooks before display startup.
set -euo pipefail
game=$1
variant=$(jq -ce --arg game "$game" '.[] | select(.game == $game)' variants.json)
version=$(cat VERSION)
root=$PWD
cd "target/$game"
export LIBGL_ALWAYS_SOFTWARE=1 ALSOFT_DRIVERS=null
echo '{"profiles":{}}' > launcher_profiles.json
mkdir -p mods assets
cp "tncosmetics-$version+$game.jar" mods/tnlauncher-cosmetics.jar
# A separate test-only mod triggers the real loader before any OpenGL window opens.
mkdir -p check/META-INF
for file in resources/META-INF/*.toml; do
    sed '/^\[\[mixins\]\]$/{N;/tnaccessories/d;}; s/tncosmetics/tnprobe/g; s/TNLauncher Cosmetics/TN Probe/g' \
        "$file" > "check/META-INF/${file##*/}"
done
echo 'MixinConfigs: tnprobe.mixins.json' > probe.mf
cp "$root/test/fml/tnprobe.mixins.json" check/
javac --release 16 -proc:none -cp "fabric/*:versions/$game/$game.jar" -d check "$root/test/fml/MainMixin.java" "$root/test/Hooks.java"
jar --create --file mods/tnprobe.jar --manifest probe.mf -C check .

for loader in forge neoforge; do
    v=$(jq -er --arg l "$loader" '.loaders[$l]' <<< "$variant")
    hash=$(jq -er --arg l "$loader" '.installers[$l]' <<< "$variant")
    if [[ $loader == forge ]]; then
        url="https://maven.minecraftforge.net/net/minecraftforge/forge/$game-$v/forge-$game-$v-installer.jar"
    else
        url="https://maven.neoforged.net/releases/net/neoforged/neoforge/$v/neoforge-$v-installer.jar"
    fi
    curl -fsSL --retry 3 "$url" -o installer.jar
    echo "$hash  installer.jar" | sha256sum -c -
    timeout 180 java -Djava.awt.headless=true -jar installer.jar --installClient "$PWD" > install.log 2>&1 || { tail -40 install.log; exit 1; }
    unzip -p installer.jar version.json > loader.json
    cp=$( { jq -r '.libraries[].downloads.artifact.path | "libraries/" + .' loader.json; cut -f2 libraries.tsv; } | awk '!seen[$0]++' | paste -sd:)
    mapfile -t jvm < <(jq -r --arg dir "$PWD/libraries" '.arguments.jvm[] | split("${library_directory}") | join($dir)' loader.json)
    mapfile -t args < <(jq -r '.mainClass, .arguments.game[]' loader.json)
    timeout 90 java -Xmx2G -cp "$cp:versions/$game/$game.jar" "${jvm[@]}" "${args[@]}" \
        --version "$game" --gameDir "$PWD" --assetsDir "$PWD/assets" --username TestPlayer \
        --accessToken test --uuid 0123456789ab4455a234567890abcdef --userType legacy > "$loader.log" 2>&1 || {
        tail -80 "$loader.log"; exit 1;
    }
    grep -q 'TN Cosmetics hooks verified' "$loader.log" || { tail -60 "$loader.log"; exit 1; }
    echo "$loader $v applied the TNLauncher Cosmetics skin and accessory hooks"
done
