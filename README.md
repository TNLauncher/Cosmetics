# TNLauncher Cosmetics

Client-side cosmetics for [TNLauncher](https://github.com/TNLauncher/Launcher). Supports multiplayer skins, capes and elytra textures. Each viewer needs a TNLauncher account with authlib-injector and a compatible client. Servers need no changes.

TNLauncher selects a signed build when you start Minecraft. The 2.0.0 compatibility changes require a launcher that reads the new catalog fields and passes the game version to the agent. TNLauncher 1.2.0 predates these changes.

## Compatibility

### Minecraft 1.12.2 through 1.21.11

One Java 8 agent covers [47 stable releases](legacy/clients.json) including 1.13 and 1.13.1. TNLauncher attaches the agent after authlib-injector for Vanilla and modded Java instances. Keep the Java version required by the game. The agent stays in the launcher cache. Do not copy it to the mods folder. To disable its hooks, add `-Dtncosmetics.disabled=true` to the instance JVM arguments.

The launcher supplies the exact game version through `-Dtncosmetics.game` and the public TN profile UUID through `-Dtncosmetics.profile`. Without a supported game version the agent keeps skin support only. It matches the client renderer using the names for Vanilla, Fabric intermediary, Forge SRG or the named NeoForge client. On 1.12–1.14 it draws with the original OpenGL matrix stack. On 1.15 and later it uses Minecraft model parts. From 1.21.2 it also tracks the player associated with each render state.

The agent works on the game skin manager's calls into authlib. Versions through 1.20.2 use a background task. Later clients return a future. Other mods that replace these methods may interfere. CI verifies the original clients and Java runtimes. Individual modpacks and third-party servers need separate testing.

### Minecraft 26.x

TNLauncher 1.1.0 and later install the mod automatically. Disable the managed JAR in the instance's Mods tab to opt out. For manual installation pick one `tncosmetics-<version>+<game>.jar` from the [latest release](https://github.com/TNLauncher/Cosmetics/releases/latest). The matching `tnskins` asset is an identical copy for older launchers. Never install both.

Each row in [variants.json](variants.json) produces one JAR with metadata for Fabric, Forge and NeoForge. For Vanilla the launcher keeps this same file in its cache and attaches it as a Java agent. Only builds marked `vanilla_agent` in the signed catalog can run that way. The game version must match exactly. The catalog lists the minimum loader versions used for the checks.

| Minecraft | Fabric | Forge | NeoForge |
| --- | --- | --- | --- |
| 26.1 | 0.20.1 | 62.0.9 | 26.1.0.19-beta |
| 26.1.1 | 0.20.1 | 63.0.2 | 26.1.1.15-beta |
| 26.1.2 | 0.20.1 | 64.1.7 | 26.1.2.130 |
| 26.2 | 0.20.1 | 65.1.9 | 26.2.0.95 |
| 26.3 | 0.20.1 | 66.1.12 | 26.3.0.119 |
| 26.4 | 0.20.1 | 67.0.5 | 26.4.0.32-beta |

## Outfits

In the launcher, select a TNLauncher account, open **Customization**, upload a 64×64 skin and choose Steve (classic) or Alex (slim). Cape and elytra textures use separate 64×32 PNGs. **Save outfit** keeps one of ten named outfits in your account. **Apply** changes what other compatible clients can see. The game decides when to render each item, so equip elytra to see their texture.

Only the worn textures appear in the signed game profile. Any of the three may be absent. On 26.x missing parts use the server appearance. The legacy agent passes the whole selected profile to the game's skin manager, so fallback for individual parts depends on the game version.

The legacy agent sends profile names to TNLauncher's Yggdrasil API for skin lookups. The 26.x mod uses the local account UUID and looks up other players by name, regardless of the UUID assigned by the server. Matching is case-insensitive. Only signed textures from `https://api.tnlauncher.fun/textures/` take priority over the server skin. The original lookup is the fallback when the profile is unavailable. Lookups are cached for two minutes. Rejoin to refresh.

This changes appearance only. Players sharing a name can display the same skin even when they have different UUIDs. A matching skin does not prove account ownership.

### 3D accessories

Choose **Customization → Accessories → Pets** to equip one of nine runes or three dragons. Your pet hovers beside your right shoulder and moves with your torso, including while walking or flying. You can wear wings or a backpack at the same time. Pets are cosmetic and grant no gameplay effects.

Update the launcher, TNAccount plugin, backend and both client variants before publishing the first catalog containing `pets`. Older readers reject the entire catalog when they encounter an unknown slot.

The client displays the active outfit in singleplayer, multiplayer and inventory previews. Join again to refresh it. The launcher can hide other players’ accessories with `-Dtncosmetics.hideOtherAccessories=true`. Set `-Dtncosmetics.disabled=true` to skip the accessory layer’s lookups and rendering.

The client requests only the active selection by TN profile UUID. Remote names use the existing profile lookup, even for players with a default skin. No launcher token is required. The mod verifies the [content index](content/README.md) with Ed25519 and caches verified models by SHA-256 in `tncosmetics/accessories` inside the instance. Missing items are skipped independently. Armor and elytra take priority, and a visible backpack or pair of wings temporarily hides the cape.

## Build and release

GitHub Actions builds the shared agent once, checks the SHA-1 of each pinned official client, verifies the renderer bindings and checks the skin, player and cape hooks with ASM. The fixture test also verifies the signed catalog and every model, including failures for a wrong key or a changed asset. The JVM tests exercise both hooks, the original skin fallback and opt-out on Java 8, 16, 17 and 21. Run `./legacy/build.sh 1.12.2 1.21.11` with JDK 25 for a subset, or omit the versions to check all legacy clients. To add another legacy version, record its official client SHA-1 in `legacy/clients.json` and update [the bindings](legacy/bindings.txt). Run `python3 legacy/mappings.py` from the repository root to regenerate them. The generator verifies each input in `target/compat` against `legacy/mappings.sha256`. For game version `V` the input files are

- `V.inter.jar` from Fabric Maven, path `net/fabricmc/intermediary/V/intermediary-V-v2.jar` for 1.14 and newer.
- `V.mcp.zip` from Forge Maven, path `de/oceanlabs/mcp/mcp_config/V/mcp_config-V.zip` or `de/oceanlabs/mcp/mcp/1.12.2/mcp-1.12.2-srg.zip` for 1.12.2.

The checked-in bindings allow regular builds to run without downloading the mapping archives.

For 26.x, GitHub Actions reads the matrix from `variants.json`. Every game version compiles against its own official Minecraft client and authlib. The build verifies the pinned game metadata, library hashes and loader installers. The Vanilla test loads all four transformed classes with JVM verification enabled. Fabric checks the injected methods during prelaunch. Forge and NeoForge use a separate test mod to verify the transformed player class before graphics initialization. Tests use an isolated game directory. No game classes ship in the mod.

To check one version locally on Linux with JDK 25, curl, jq, unzip and Xvfb, run

```sh
./build.sh 26.4
xvfb-run -a ./test/loaders.sh 26.4
```

To add a compatible release, add its game manifest URL, SHA-256, loader versions and installer checksums to `variants.json`. Update the shared code or supply a version-specific adapter when the game API differs. Only publish versions that pass the loader checks.

Set `VERSION` and push its matching `vX.Y.Z` tag. After all checks pass, Actions publishes the JARs and `cosmetics.json`, with alias files for TNLauncher 1.1.0. The catalog contains base64 data and an Ed25519 signature. The launcher checks the signature and the JAR hash before installation. The public verification key is in `catalog.pub`. The private key belongs only in the GitHub Actions secret `SKIN_CATALOG_KEY`. Rotating it requires shipping the new public key to launchers first.
