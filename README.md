# TNLauncher Skins

The Minecraft 26.4 client mod for [TNLauncher](https://github.com/TNLauncher/Launcher). Use a TNLauncher account with authlib-injector and Java 25. Supported loaders are Fabric 0.20.1+, Forge 67.0.5+ and NeoForge 26.4.0.32-beta+. Each viewer needs the mod. Servers need no changes.

TNLauncher 1.1.0 manages the mod at launch. For manual installation, place a single [release JAR](https://github.com/TNLauncher/Skins/releases/latest) in the instance's `mods` directory. Avoid installing multiple skin providers.

The client uses its own account UUID for the local skin. For other players it sends the game profile name to the active profile provider, regardless of the UUID assigned by the server. Matching is case-insensitive. Only signed skins from `https://api.tnlauncher.fun/textures/` are displayed. A signed TNLauncher skin takes priority over the server skin. Minecraft keeps the server skin while loading, when there is no match or when verification fails. Lookups are cached for two minutes. Rejoin to refresh.

This changes appearance only. Players sharing a name can display the same skin even when they have different UUIDs. A matching skin does not prove account ownership.

## Build and release

GitHub Actions runs `./build.sh` for pull requests, pushes to main and release tags. For a local Linux build use JDK 25, curl, jq and sha256sum. The build downloads only the inputs in `dependencies.txt`, verifies SHA-256, compiles the mod and runs offline checks. The output under `target/` excludes game classes.

Keep the version in the Fabric and both FML descriptors in sync. Test each supported loader before changing `variants.json`. A push of the matching `vX.Y.Z` tag publishes the JAR and `skins.json`. The latter contains the base64 catalog and its Ed25519 signature. The launcher checks the signature and the JAR hash before installation. The public verification key is in `catalog.pub`. The private key belongs only in the GitHub Actions secret `SKIN_CATALOG_KEY`. Rotating it requires shipping the new public key to launchers first.
