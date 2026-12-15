#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
root=$PWD
version=$(cat VERSION)
mkdir -p target/legacy/{lib,clients}
cd target/legacy
while read -r hash url; do
    [[ $url == */org/ow2/asm/* ]] || continue
    file="lib/${url##*/}"
    if [[ ! -f $file ]] || ! echo "$hash  $file" | sha256sum --status -c - 2>/dev/null; then
        curl --retry 3 -fsSL "$url" -o "$file"
        echo "$hash  $file" | sha256sum --status -c -
    fi
done < "$root/dependencies.txt"

rm -rf classes shaded
source "$root/legacy/data.sh"
cp "$root/legacy/bindings.txt" shaded/fun/tnlauncher/legacy/
javac --release 8 -Xlint:-options -cp 'lib/*' -d classes "$root"/legacy/src/*.java
jar cf raw.jar -C classes .
javac -cp 'lib/*' -d test "$root/legacy/Relocate.java"
java -cp 'test:lib/*' Relocate raw.jar lib/asm-[0-9]*.jar lib/asm-tree-*.jar "${data_jars[@]}"
cp "$root/legacy/LICENSE-ASM.txt" shaded/
out="tncosmetics-legacy-$version.jar"
printf 'Premain-Class: fun.tnlauncher.legacy.Agent\nBoot-Class-Path: %s\n' "$out" > manifest.mf
jar --create --date=2026-01-01T00:00:00Z --manifest manifest.mf --file "$out" -C shaded .
javac -cp "$out:lib/*" -d test "$root"/legacy/test/{BindingCheck,ClientCheck}.java
javac --release 8 -Xlint:-options -cp "$out" -d test "$root"/legacy/test/LegacyDataCheck.java
java -ea -cp "test:$out" fun.tnlauncher.legacy.LegacyDataCheck "$root/content/fixtures"

# The default CI run verifies every pinned release. Locally pass a subset, e.g. 1.12.2 1.21.11.
if (( $# == 0 )); then mapfile -t games < <(jq -r 'keys[]' "$root/legacy/clients.json"); else games=("$@"); fi
for game in "${games[@]}"; do
    hash=$(jq -er --arg game "$game" '.[$game]' "$root/legacy/clients.json")
    echo "$hash $game"
done > checksums
xargs -P 6 -n 2 bash -ec '
    file="clients/$2.jar"
    if [[ ! -f $file ]] || ! echo "$1  $file" | sha1sum --status -c - 2>/dev/null; then
        curl --retry 3 -fsSL "https://piston-data.mojang.com/v1/objects/$1/client.jar" -o "$file"
        echo "$1  $file" | sha1sum --status -c -
    fi' _ < checksums
java -Xmx512m -javaagent:"$out" -cp "test:lib/*" ClientCheck $(awk '{print "clients/"$2".jar"}' checksums)
