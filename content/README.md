# Accessory content v1

Run from `TNLauncher-Cosmetics/content` with Node.js 22.20 or recent 24.x. The builder uses Node built-ins. Blockbench is only needed for editing.

```sh
node --test build.test.mjs
node build.mjs target/demo
```

The test build creates a new directory with `catalog.json`, `assets/<sha256>.json` and a test `catalog.pub`. Choose a fresh directory for each build. The private Ed25519 key exists only in memory. Give the matching public key to the isolated test reader. Release clients and servers reject these signatures.

| ID | Slot | Root attachments | Behavior |
| --- | --- | --- | --- |
| [boots-of-speed](source/boots-of-speed.bbmodel) | feet | shoe_left → legL, shoe_right → legR | Stitched leather cuffs |
| [arcane-boots](source/arcane-boots.bbmodel) | feet | shoe_left → legL, shoe_right → legR | Blue and gold with cyan crystals |
| [tranquil-boots](source/tranquil-boots.bbmodel) | feet | shoe_left → legL, shoe_right → legR | Green cuffs with white runes |
| [boots-of-travel](source/boots-of-travel.bbmodel) | feet | shoe_left → legL, shoe_right → legR | Red boots with gold pinions |
| [power-treads](source/power-treads.bbmodel) | feet | shoe_left → legL, shoe_right → legR | Fur trim and bright clasps |
| [radiance](source/radiance.bbmodel) | back | radiance → body | Conflicts with wings |
| [battle-fury](source/battle-fury.bbmodel) | back | battle_fury → body | Conflicts with wings |
| [gold-crown](source/gold-crown.bbmodel) | head | crown → head | Turns with the head |
| [sneakers](source/sneakers.bbmodel) | feet | shoe_left → legL, shoe_right → legR | Single selection, independent legs, optional tint |
| [angel-wings](source/angel-wings.bbmodel) | wings | wing_left and wing_right → body | Conflicts with back, animated in idle, walk and fly |
| [rune-damage](source/rune-damage.bbmodel) | pets | hover → body | Ice-blue crystal cluster |
| [rune-haste](source/rune-haste.bbmodel) | pets | hover → body | Scarlet arrowhead pointing down |
| [rune-illusion](source/rune-illusion.bbmodel) | pets | hover → body | Twin yellow crystals |
| [rune-invisibility](source/rune-invisibility.bbmodel) | pets | hover → body | Smoky violet prism |
| [rune-regeneration](source/rune-regeneration.bbmodel) | pets | hover → body | Lime crystal wrapped in a vine |
| [rune-arcane](source/rune-arcane.bbmodel) | pets | hover → body | Violet diamond with a turquoise core |
| [rune-shield](source/rune-shield.bbmodel) | pets | hover → body | Dark shield with cyan side plates |
| [rune-bounty](source/rune-bounty.bbmodel) | pets | hover → body | Amber crystal with a gold orbit |
| [rune-water](source/rune-water.bbmodel) | pets | hover → body | Cyan droplet |
| [dragon-ember](source/dragon-ember.bbmodel) | pets | hover → body | Terracotta dragon with copper wings |
| [dragon-frost](source/dragon-frost.bbmodel) | pets | hover → body | Steel-blue dragon with pale blue wings |
| [dragon-dusk](source/dragon-dusk.bbmodel) | pets | hover → body | Plum dragon with dusty rose wings |

The rune center is at (14.5, 24, −3.5) in Blockbench. The empty `hover` group swings around (0, 24, −3.5) to raise and lower the rune. Its children rotate around the rune center. Keep the three clips looping at 3 seconds for idle, 2 for walk and 2.5 for fly.

## Editing and fixtures

Edit the embedded textures and geometry in `source/<id>.bbmodel`. Set each item's name, slot, conflicting slots, colorability and root map in [items.json](source/items.json). IDs match `^[a-z0-9][a-z0-9-]{0,63}$`. Reserve `catalog` and `step` for fixture files. Never reassign a retired ID. Increment the positive revision for each published index, including rollbacks.

Use `node build.mjs --fixtures` after intentional edits, then rerun the tests. This replaces the shared Java, Rust and TypeScript examples in [fixtures](fixtures) and generates a new test signature and public key. The signed index data and model bytes match the distribution build. In fixtures, look up models by `<id>.json`. Bind each test to the public key from the same directory.

The [reference pose](fixtures/step.json) gives model-space centers of zero-based cubes calculated from the Blockbench projects. The origin is the neck joint. The head turns 20° and the wings use the first frame. The left foot is forward, towards negative Z. The test checks the jewel, both shoe uppers and both wing tips within 0.00001 skin pixels. Recheck these markers if geometry changes. The fixture command leaves the pose and image untouched.

![Exported sneakers with the left foot forward and right foot back](fixtures/step.png)

## Blockbench subset

Use project format 5.0, Generic Model (`free`), Box UV, one embedded non-interlaced RGBA8 PNG with matching UV and pixel dimensions up to 256 × 256. Keep all six cube faces on texture 0. Use positive whole-pixel sizes and integer UV offsets. Fractional positions are supported. Use groups for rotations. The exporter rejects mirrored UVs, per-cube rotation, inflate, missing references and repeated bones. It emits only geometry, PNG bytes and numeric rotation tracks. External textures, controllers, expression-based keyframes, scripts and archives have no representation.

Place the standing player on the Blockbench floor with the face pointing towards −Z. The table gives absolute Blockbench pivots in skin pixels. Left and right refer to the wearer.

| Slots | Allowed parts and pivots |
| --- | --- |
| head, face | head (0, 24, 0) |
| neck, back, wings, waist, tail, shoulders, pets | body (0, 24, 0) |
| hands | armL (−5, 22, 0), armR (5, 22, 0) |
| chest | body, armL, armR |
| feet, legs | legL (−1.9, 12, 0), legR (1.9, 12, 0) |

Map every top-level group name to an allowed part. Children inherit the attachment. Both back and wings must list the other slot as a conflict. A slot holds one item. The server validates selections. Client-side armor, elytra, cape and invisibility rules leave the saved selection intact.

## Runtime model

Each asset is one UTF-8 JSON object with `version: 1`, `texture` (plain base64 PNG), `bones` and `clips`. Limit each asset to 256 KiB including texture and animations, with up to 16 bones and 64 cubes total. Render thumbnails from this same geometry and texture. The v1 tint mask covers the whole colorable texture. Multiply RGB by the chosen `#RRGGBB` channels divided by 255, preserving alpha. Missing color means white.

- One skin pixel equals 1/16 block. Positive X points to the wearer's left, Y down, Z back. Relative to the attachment's Blockbench origin, map positions and angles from `[x,y,z]` to `[-x,-y,z]`.
- Each bone has a unique ASCII name (letters, digits, hyphens and underscores), a root `attachTo` or earlier `parent` name, a `pivot`, optional `rotation` in degrees and `cubes`. Both pivots and cube minimum corners (`from`) are absolute within the attached part, including descendants. The opposite corner is `from + size`.
- Start with the posed body part. Append each ancestor and bone transform in order. With column vectors each transform is `T(pivot) Rz Ry Rx T(-pivot)`. A point rotates around X, then Y, then Z. Apply no extra child offset.
- For cube size `[w,h,d]`, `uv: [u,v]` starts a Minecraft box unwrap in PNG pixels from the top left. The top strip has depth d, with top and bottom starting at u+d and u+d+w. Below it, at v+d, the −X, front (−Z), +X and back (+Z) faces have widths d, w, d, w and height h. The full rectangle spans `2*(w+d)` by `h+d`.
- Supported loop names are `idle`, `walk`, `fly`. Each has a `duration` of 0.01–60 seconds and `tracks` keyed by bone name. Frames are `[seconds,rx,ry,rz]` in strictly increasing order, at most 256 per track. Author matching first and last rotations at 0 and duration. Linearly interpolate at time modulo duration and add degrees to the base rotation. A missing track contributes zero.

## Signed distribution

Only in the release process, feed the Ed25519 private PEM through standard input to `node build.mjs <new-directory> --sign`. The builder verifies the signature against [the pinned public key](../catalog.pub) before creating output. It writes assets first and the index last. Keep source projects, fixtures and private keys outside the served directory.

The index envelope contains base64 `data` and `signature` and fits in 1 MiB. Verify Ed25519 over the decoded data bytes before parsing the UTF-8 JSON. Require `format` equal to `tn-accessories-v1`, a positive `revision` and `items`. Each entry contains `id`, `name`, `slot`, `conflicts`, `colorable`, lowercase hex `sha256` and `size` in bytes. Check size and SHA-256 against the exact asset bytes before parsing. The JAR installation catalog `cosmetics.json` has its own schema and is built separately.

## S3 publication

The [content workflow](../.github/workflows/accessories.yml) tests the builder and publisher on pull requests affecting content and on main. Only a tag matching `accessories-v<revision>` publishes models. The Minecraft JAR workflow keeps its separate `vX.Y.Z` tags.

1. In the Cosmetics repository configure Actions variables `S3_BUCKET` and `AWS_REGION` for the backend's private bucket. Set `S3_ENDPOINT` only for a custom S3 endpoint. The provider must support If-None-Match for new objects and If-Match for index updates. On Buckets.ru, which rejects If-Match, the workflow serializes releases and compares the index before and after writing. Keep this workflow as the only writer there because an external write between comparison and upload could be lost.
2. Use the existing `SKIN_CATALOG_KEY` secret and separate publisher secrets `AWS_ACCESS_KEY_ID` and `AWS_SECRET_ACCESS_KEY`. Limit publisher GetObject and PutObject permissions to `accessories/assets/*` and `accessories/catalog-pets.json`. Keep `textures/*` outside its permissions.
3. Increment `revision` in `source/items.json`, regenerate fixtures with `node build.mjs --fixtures` and run `node --test build.test.mjs`. Tag the reviewed commit, for example `accessories-v2` for revision 2.
4. The publisher builds a fresh signed bundle, writes immutable `accessories/assets/<sha256>.json` objects and compares any existing object byte for byte. It replaces `accessories/catalog-pets.json` last, conditional on the previous ETag or absence of that key. A failed upload leaves the old index in place. Repeating the same release restores missing files and checks existing ones without rewriting the index. A content mismatch stops publication. To roll back, republish the earlier content with a higher revision.
5. The backend checks for updates every five minutes. Verify the served revision through `GET /v1/accessories/catalog?pets=1`. Clients without pet support continue to use the signed revision 6 in `accessories/catalog.json`. No source project, signing key or fixture goes into S3.

Run `./publish.test.sh` with a disposable Moto server at `127.0.0.1:9000`, AWS CLI with conditional PUT support, jq and OpenSSL. The test creates a temporary signing key and a dedicated emulator bucket.
