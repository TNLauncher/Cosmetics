#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
game=${1:-26.4}
variant=$(jq -ce --arg game "$game" '.[] | select(.game == $game)' variants.json)
version=$(cat VERSION)
work="$PWD/target/$game"
mkdir -p "$work"/{fabric,versions/"$game",libraries}
cd "$work"
root=$(cd ../.. && pwd)

fetch() {
    local url=$1 file=$2 hash=$3 check=sha256sum
    if [[ ${#hash} == 40 ]]; then check=sha1sum; fi
    if [[ ! -f $file ]] || ! echo "$hash  $file" | "$check" --check --status 2>/dev/null; then
        curl -fsSL --retry 3 --create-dirs "$url" -o "$file"
        echo "$hash  $file" | "$check" --check --status
    fi
}
export -f fetch
meta="versions/$game/$game.json"
client="versions/$game/$game.jar"
fetch "$(jq -r .metadata <<< "$variant")" "$meta" "$(jq -r .sha256 <<< "$variant")"
fetch "$(jq -r .downloads.client.url "$meta")" "$client" "$(jq -r .downloads.client.sha1 "$meta")"
while read -r hash url; do
    fetch "$url" "fabric/${url##*/}" "$hash"
done < "$root/dependencies.txt"

# Each game's pinned Mojang descriptor provides the matching authlib and runtime jars.
jq -r '.libraries[] | select(.rules == null or any(.rules[]; .os.name == "linux" and .action == "allow"))
    | .downloads.artifact | [.url, ("libraries/" + .path), .sha1] | @tsv' "$meta" > libraries.tsv
xargs -P 8 -n 3 bash -ec 'fetch "$@"' _ < libraries.tsv
cp="fabric/*:$client:$(cut -f2 libraries.tsv | paste -sd:)"
forge=$(jq -r '.loaders.forge | split(".")[0]' <<< "$variant")
pack=$(unzip -p "$client" version.json | jq -er .pack_version.resource_major)
rm -rf classes test resources
cp -R "$root/resources" .
sed -i "s/@VERSION@/$version/g; s/@GAME@/$game/g; s/@FORGE@/$forge/g" resources/META-INF/*.toml resources/fabric.mod.json
sed -i "s/\"@PACK@\"/$pack/g" resources/pack.mcmeta

sources=("$root"/src/*.java)
if [[ $game == 26.4 ]]; then
    sources+=("$root"/accessories/src/*.java)
    cp "$root"/accessories/resources/* resources/
    install -Dm644 "$root/catalog.pub" resources/fun/tnlauncher/cosmetics/catalog.pub
    jq '.mixins += ["tnaccessories.mixins.json"]' resources/fabric.mod.json > fabric.json
    mv fabric.json resources/fabric.mod.json
fi

out="tncosmetics-$version+$game.jar"
# Forge's Mixin supports older class files even when Minecraft requires Java 25.
javac --release 16 -proc:none -cp "$cp" -d classes "${sources[@]}"
jar --create --date=2026-01-01T00:00:00Z --manifest "$root/manifest.mf" --file "$out" -C classes . -C resources .
javac --release 16 -proc:none -cp "$out:$cp" -d test "$root/test/SkinCheck.java"
java -ea -cp "test:$out:$cp" fun.tnlauncher.cosmetics.SkinCheck

if [[ $game == 26.4 ]]; then
    javac --release 16 -proc:none -cp "$out:$cp" -d test "$root/test/AccessoryCheck.java"
    java -ea -cp "test:$out:$cp" fun.tnlauncher.cosmetics.AccessoryCheck "$root/content/fixtures"
fi

mkdir -p probe/mods
javac --release 16 -proc:none -cp "$cp" -d probe/classes "$root/test/fabric/Probe.java"
jar --create --file probe/mods/probe.jar -C probe/classes . -C "$root/test/fabric" fabric.mod.json
cp "$out" probe/mods/tnlauncher-cosmetics.jar
timeout 60 java -Djava.awt.headless=true -Dprobe.game="$game" -cp "$cp" net.fabricmc.loader.impl.launch.knot.KnotClient \
    --gameDir "$PWD/probe" --version "$game" --accessToken test | tee fabric.log
grep -q 'PlayerInfoMixin applied' fabric.log
sha256sum "$out"
