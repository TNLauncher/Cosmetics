import assert from 'node:assert/strict'
import { spawnSync } from 'node:child_process'
import { createHash, generateKeyPairSync, verify } from 'node:crypto'
import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync } from 'node:fs'
import { join } from 'node:path'
import test from 'node:test'
import { compile } from './build.mjs'
import { convert } from './convert.mjs'

const read = file => readFileSync(join(import.meta.dirname, file))
const json = file => JSON.parse(read(file))

function checkCatalog(dir, fixtures) {
  const { data, signature } = JSON.parse(readFileSync(join(dir, 'catalog.json')))
  const key = readFileSync(join(dir, 'catalog.pub'))
  const raw = Buffer.from(data, 'base64')
  const sig = Buffer.from(signature, 'base64')
  assert(verify(null, raw, key, sig))
  assert(!verify(null, raw, read('../catalog.pub'), sig))
  assert.deepEqual(raw, compile().data)
  const catalog = JSON.parse(raw)
  assert.equal(catalog.format, 'tn-accessories-v1')
  for (const { id, sha256, size } of catalog.items) {
    const asset = readFileSync(join(dir, fixtures ? id + '.json' : 'assets/' + sha256 + '.json'))
    assert.equal(asset.length, size)
    assert.equal(createHash('sha256').update(asset).digest('hex'), sha256)
    assert.equal(JSON.parse(asset).version, 1)
  }
  raw[0] ^= 1
  assert(!verify(null, raw, key, sig))
}

test('fixtures match the current projects, signature, sizes and hashes', () => {
  checkCatalog(join(import.meta.dirname, 'fixtures'), true)
})

test('CLI signs a fresh bundle and refuses a non-release key before writing', t => {
  const target = join(import.meta.dirname, 'target')
  mkdirSync(target, { recursive: true })
  const tmp = mkdtempSync(join(target, 'test-'))
  t.after(() => rmSync(tmp, { recursive: true, force: true }))
  const output = join(tmp, 'bundle')
  const args = [join(import.meta.dirname, 'build.mjs'), output]
  const input = generateKeyPairSync('ed25519').privateKey.export({ type: 'pkcs8', format: 'pem' })
  const wrong = spawnSync(process.execPath, [...args, '--sign'], { input })
  assert.notEqual(wrong.status, 0)
  assert.match(wrong.stderr.toString(), /Signing key does not match/)
  assert(!existsSync(output))
  const built = spawnSync(process.execPath, args)
  assert.equal(built.status, 0, built.stderr.toString())
  checkCatalog(output, false)
  assert.notEqual(spawnSync(process.execPath, args).status, 0)
})

test('Blockbench step, head turn and wing tips agree with the exported coordinates', () => {
  const { pose, centers } = json('fixtures/step.json')
  for (const { id, bone, cube, at } of centers) {
    const root = json('fixtures/' + id + '.json').bones.find(b => b.name === bone)
    const { origin, rotation } = pose[root.attachTo]
    const { from, size } = root.cubes[cube]
    const [x, y, z] = from.map((n, i) => n + size[i] / 2 - root.pivot[i])
    const [rx, ry] = rotation.map((n, i) => (n + (root.rotation?.[i] ?? 0)) * Math.PI / 180)
    const z1 = y * Math.sin(rx) + z * Math.cos(rx)
    const rotated = [x * Math.cos(ry) + z1 * Math.sin(ry), y * Math.cos(rx) - z * Math.sin(rx), z1 * Math.cos(ry) - x * Math.sin(ry)]
    const center = rotated.map((n, i) => n + root.pivot[i] + origin[i])
    assert(center.every((n, i) => Math.abs(n - at[i]) < 0.00001), bone)
  }
})

test('each pair covers both inner legs including the outer skin layer during a step', () => {
  for (const { id, slot } of compile().entries) {
    if (slot !== 'feet') continue
    const roots = json('fixtures/' + id + '.json').bones.filter(b => b.attachTo)
    assert.deepEqual(roots.map(b => b.attachTo), ['legL', 'legR'], id)
    for (const { attachTo, cubes } of roots) {
      const x = attachTo === 'legL' ? -2.25 : 2.25
      assert(cubes.some(({ from, size }) =>
        [x, 10, 0].every((v, i) => from[i] < v && v < from[i] + size[i])), id + ' ' + attachTo)
    }
  }
})

test('shoes including tilted trim fit within a quarter of a 12-pixel leg', () => {
  for (const { id, slot } of compile().entries) {
    if (slot !== 'feet') continue
    const { bones } = json('fixtures/' + id + '.json')
    for (const root of bones.filter(b => b.attachTo)) {
      const heights = []
      for (const bone of bones.filter(b => b === root || b.parent === root.name)) {
        // The current shoes only tilt trim around X.
        const [pitch, yaw, roll] = bone.rotation ?? [0, 0, 0]
        assert(!yaw && !roll && (!bone.parent || !root.rotation), id)
        const angle = pitch * Math.PI / 180
        const [, py, pz] = bone.pivot
        for (const { from: [, y, z], size: [, h, d] } of bone.cubes) {
          for (const v of [y, y + h]) for (const w of [z, z + d]) {
            heights.push(py + (v - py) * Math.cos(angle) - (w - pz) * Math.sin(angle))
          }
        }
      }
      assert(Math.max(...heights) - Math.min(...heights) <= 3 + 1e-6, id + ' ' + root.name)
    }
  }
})

test('overlapping shoe details do not share a face plane', () => {
  for (const { id, slot } of compile().entries) {
    if (slot !== 'feet') continue
    for (const { name, cubes } of json('fixtures/' + id + '.json').bones) {
      for (const [i, a] of cubes.entries()) {
        for (const b of cubes.slice(i + 1)) {
          const offset = b.from.map((v, axis) => v - a.from[axis])
          if (offset.some((v, axis) => v >= a.size[axis] || -v >= b.size[axis])) continue
          const aligned = offset.some((v, axis) => v === 0 || Math.abs(v + b.size[axis] - a.size[axis]) < 1e-6)
          assert(!aligned, id + ' ' + name + ' ' + a.from + ' / ' + b.from)
        }
      }
    }
  }
})

test('clips flap in opposite directions, children retain absolute pivots', () => {
  const project = json('source/angel-wings.bbmodel')
  const [left, right] = project.outliner
  left.children.push(right)
  project.outliner.pop()
  const { bones, clips } = convert(project, { wing_left: 'body' }, 'wings')
  const child = bones.find(bone => bone.name === 'wing_right')
  assert.equal(child.parent, 'wing_left')
  assert.equal(child.attachTo, undefined)
  assert.deepEqual(child.pivot, [-1.5, 3, 2.5])
  for (const [name, amplitude] of Object.entries({ idle: 6, walk: 14, fly: 38 })) {
    const { wing_left, wing_right } = clips[name].tracks
    assert.equal(wing_left[4][2], -amplitude)
    assert.equal(wing_right[4][2], amplitude)
  }
})

test('bad metadata, paths, attachments and conflicts are rejected', () => {
  const { items } = json('source/items.json')
  const wings = items.find(item => item.id === 'angel-wings')
  for (const change of [{ id: '../escape' }, { conflicts: [] }, { roots: { wing_left: 'legL', wing_right: 'body' } }]) {
    assert.throws(() => compile({ revision: 1, items: [{ ...wings, ...change }] }))
  }
  assert.throws(() => compile({ revision: 1, items: [wings, wings] }), /duplicate ID/)
})

test('reject invalid models, PNGs, expressions, cycles and animation limits', () => {
  const roots = { wing_left: 'body', wing_right: 'body' }
  for (const change of [
    p => p.meta.format_version = '99',
    p => p.groups.length = 17,
    p => p.elements.length = 65,
    p => p.outliner[0].children.push(p.outliner[0]),
    p => p.elements[0].from[1] = Infinity,
    p => p.elements[0].uv_offset[0] = 62,
    p => p.resolution.width = 257,
    p => p.textures[0].source = 'https://example.invalid/a.png',
    p => p.textures[0].source += 'AAAA',
    p => p.textures[0].source = p.textures[0].source.slice(0, -8),
    p => p.animations[0].length = 0,
    p => p.animations[0].anim_time_update = 'query.time',
    (_, frames) => frames[0].data_points[0].x = '2 + 3',
    (_, frames) => frames[1].time = 0,
    (_, frames) => frames.length = 257,
    (_, frames) => frames.at(-1).data_points[0].y = '40'
  ]) {
    const project = json('source/angel-wings.bbmodel')
    change(project, Object.values(project.animations[0].animators)[0].keyframes)
    assert.throws(() => convert(project, roots, 'wings'), String(change))
  }
})
