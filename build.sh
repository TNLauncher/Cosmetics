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
rm -rf classes test resources shaded
cp -R "$root/resources" .
sed -i "s/@VERSION@/$version/g; s/@GAME@/$game/g; s/@FORGE@/$forge/g" resources/META-INF/*.toml resources/fabric.mod.json
sed -i "s/\"@PACK@\"/$pack/g" resources/pack.mcmeta

sources=("$root"/src/*.java "$root"/accessories/src/*.java)
# 26.3 changed model submission. 26.4 switched to texture providers.
case "$game" in
    26.1|26.1.*|26.2) submit=26.1; texture=26.1 ;;
    26.3)             submit=26.3; texture=26.1 ;;
    26.4)             submit=26.3; texture=26.4 ;;
    *) echo "No rendering adapter for $game" >&2; exit 1 ;;
esac
sources+=("$root/accessories/$submit/Submit.java" "$root/accessories/$texture/Textures.java")
cp "$root"/accessories/resources/* resources/
install -Dm644 "$root/catalog.pub" resources/fun/tnlauncher/cosmetics/catalog.pub

out="tncosmetics-$version+$game.jar"
# Forge's Mixin supports older class files even when Minecraft requires Java 25.
javac --release 16 -proc:none -cp "$cp" -d classes "${sources[@]}"
# Only Vanilla uses the agent. Its private ASM must not shadow a loader's own ASM.
javac --release 16 -proc:none -cp "classes:$cp" -d vanilla "$root/vanilla/Vanilla.java"
javac -proc:none -cp "fabric/*" -d test "$root/legacy/Relocate.java"
jar cf vanilla.jar -C vanilla .
java -cp 'test:fabric/*' Relocate vanilla.jar fabric/asm-[0-9]*.jar fabric/asm-tree-*.jar
cp "$root/legacy/LICENSE-ASM.txt" resources/
jar --create --date=2026-01-01T00:00:00Z --manifest "$root/manifest.mf" --file "$out" -C classes . -C resources . -C shaded .
javac --release 16 -proc:none -cp "$out:$cp" -d test "$root/test/SkinCheck.java" "$root/test/AccessoryCheck.java"
java -ea -cp "test:$out:$cp" fun.tnlauncher.cosmetics.SkinCheck
java -ea -cp "test:$out:$cp" fun.tnlauncher.cosmetics.AccessoryCheck "$root/content/fixtures"

javac -proc:none -cp "$out:$cp" -d test "$root/test/VanillaCheck.java"
java -Xverify:all -javaagent:"$out" -cp "test:$out:$cp" VanillaCheck

mkdir -p probe/mods
javac --release 16 -proc:none -cp "$cp" -d probe/classes "$root/test/fabric/Probe.java" "$root/test/Hooks.java"
jar --create --file probe/mods/probe.jar -C probe/classes . -C "$root/test/fabric" fabric.mod.json
cp "$out" probe/mods/tnlauncher-cosmetics.jar
timeout 60 java -Djava.awt.headless=true -cp "$cp" net.fabricmc.loader.impl.launch.knot.KnotClient \
    --gameDir "$PWD/probe" --version "$game" --accessToken test | tee fabric.log
grep -q 'TN Cosmetics hooks verified' fabric.log
sha256sum "$out"
