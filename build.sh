#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p target/lib
while read -r hash url; do
    file="target/lib/${url##*/}"
    if ! echo "$hash  $file" | sha256sum --check --status 2>/dev/null; then
        curl --fail --silent --show-error --location --retry 3 "$url" -o "$file"
        echo "$hash  $file" | sha256sum --check
    fi
done < dependencies.txt

version=$(jq -er .version resources/fabric.mod.json)
out="target/tnskins-$version+26.4.jar"
rm -rf target/classes target/test
# Forge's Mixin supports older class files even when Minecraft requires Java 25.
javac --release 16 -proc:none -cp 'target/lib/*' -d target/classes src/*.java
jar --create --date=2026-01-01T00:00:00Z --manifest manifest.mf --file "$out" -C target/classes . -C resources .
javac --release 16 -proc:none -cp "$out:target/lib/*" -d target/test test/*.java
java -ea -cp "target/test:$out:target/lib/*" fun.tnlauncher.skins.SkinCheck
sha256sum "$out"
