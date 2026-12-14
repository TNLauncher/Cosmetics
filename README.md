# TNLauncher Cosmetics

Client-side cosmetics for [TNLauncher](https://github.com/TNLauncher/Launcher). The first feature is multiplayer skins. Each viewer needs the mod, a TNLauncher account with authlib-injector and Java 25. Servers need no changes.

TNLauncher 1.1.0 automatically installs and updates the compatible build when starting Minecraft. To opt out, disable the managed JAR in the instance's Mods tab. For manual installation pick one `tncosmetics-<version>+<game>.jar` from the [latest release](https://github.com/TNLauncher/Cosmetics/releases/latest). The matching `tnskins` asset is an identical copy for older launchers. Never install both.

## Compatibility

Each row in [variants.json](variants.json) produces one JAR with metadata for Fabric, Forge and NeoForge. The game version must match exactly. The catalog lists the minimum loader versions used for the checks.

| Minecraft | Fabric | Forge | NeoForge |
| --- | --- | --- | --- |
| 26.1 | 0.20.1 | 62.0.9 | 26.1.0.19-beta |
| 26.1.1 | 0.20.1 | 63.0.2 | 26.1.1.15-beta |
| 26.1.2 | 0.20.1 | 64.1.7 | 26.1.2.130 |
| 26.2 | 0.20.1 | 65.1.9 | 26.2.0.95 |
| 26.3 | 0.20.1 | 66.1.12 | 26.3.0.119 |
| 26.4 | 0.20.1 | 67.0.5 | 26.4.0.32-beta |

## Skins

The local player's skin comes from their account UUID. For other players the client sends the game profile name to the active profile provider, regardless of the UUID assigned by the server. Matching is case-insensitive. Only signed skins from `https://api.tnlauncher.fun/textures/` take priority over the server skin. Minecraft keeps the server skin while loading or on failure. Lookups are cached for two minutes. Rejoin to refresh.

This changes appearance only. Players sharing a name can display the same skin even when they have different UUIDs. A matching skin does not prove account ownership.

## Build and release

GitHub Actions reads the matrix from `variants.json`. Every game version compiles against its own official Minecraft client and authlib. The build verifies the pinned game metadata, library hashes and loader installers. Fabric checks the injected method during prelaunch. Forge and NeoForge use a separate test mod to verify the transformed player class before graphics initialization. Tests use an isolated game directory. No game classes ship in the mod.

To check one version locally on Linux with JDK 25, curl, jq, unzip and Xvfb, run

```sh
./build.sh 26.4
xvfb-run -a ./test/loaders.sh 26.4
```

To add a compatible release, add its game manifest URL, SHA-256, loader versions and installer checksums to `variants.json`. Update the shared code or supply a version-specific adapter when the game API differs. Only publish versions that pass the loader checks.

Set `VERSION` and push its matching `vX.Y.Z` tag. After all checks pass, Actions publishes the JARs and `cosmetics.json`, with alias files for TNLauncher 1.1.0. The catalog contains base64 data and an Ed25519 signature. The launcher checks the signature and the JAR hash before installation. The public verification key is in `catalog.pub`. The private key belongs only in the GitHub Actions secret `SKIN_CATALOG_KEY`. Rotating it requires shipping the new public key to launchers first.
