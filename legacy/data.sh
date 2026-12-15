# Sourced by legacy/build.sh. Pin the parser and the Java 8 signature verifier.
data_jars=()
while read -r hash url; do
    file="lib/${url##*/}"
    if ! echo "$hash  $file" | sha256sum --status -c - 2>/dev/null; then
        curl --retry 3 -fsSL "$url" -o "$file"
        echo "$hash  $file" | sha256sum --status -c -
    fi
    data_jars+=("$file")
done <<'JARS'
96d3dd843dc2911de01cdabcd50064cb9e860353102a0a78c96fd833d396fc7d https://libraries.minecraft.net/com/google/code/gson/gson/2.15.0/gson-2.15.0.jar
12d2d3dd82a9ec15e92ec7c7943ee64f6097c6dc12c07e984f1693b77565b9aa https://repo.maven.apache.org/maven2/org/bouncycastle/bcprov-jdk18on/1.87/bcprov-jdk18on-1.87.jar
JARS
install -Dm644 "$root/catalog.pub" shaded/fun/tnlauncher/legacy/catalog.pub
cp "$root/legacy/LICENSE-Gson.txt" shaded/
unzip -p "${data_jars[1]}" META-INF/LICENSE.md > shaded/LICENSE-BouncyCastle.md
