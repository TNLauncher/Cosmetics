import assert from 'node:assert/strict'
import { createHash, createPrivateKey, createPublicKey, generateKeyPairSync, sign, verify } from 'node:crypto'
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { convert, slots } from './convert.mjs'

const read = file => readFileSync(new URL(file, import.meta.url))
const json = file => JSON.parse(read('source/' + file))
const bytes = value => Buffer.from(JSON.stringify(value))

export function compile({ revision, items } = json('items.json')) {
  assert(Number.isSafeInteger(revision) && revision > 0 && revision <= 2147483647, 'Invalid revision')
  const ids = new Set()
  const assets = new Map()
  const entries = items.map(({ id, name, slot, conflicts, colorable, roots }) => {
    assert(typeof id === 'string' && /^[a-z0-9][a-z0-9-]{0,63}$/.test(id) && !ids.has(id), 'Invalid or duplicate ID')
    ids.add(id)
    assert(typeof name === 'string' && /^[\p{L}\p{N} -]{1,64}$/u.test(name) && name.trim(), id)
    assert(typeof slot === 'string' && Object.hasOwn(slots, slot) && typeof colorable === 'boolean', id)
    assert(Array.isArray(conflicts) && new Set(conflicts).size === conflicts.length
      && conflicts.every(s => typeof s === 'string' && s !== slot && Object.hasOwn(slots, s)), id)
    if (slot === 'back' || slot === 'wings') assert(conflicts.includes(slot === 'back' ? 'wings' : 'back'), id)
    const asset = bytes(convert(json(id + '.bbmodel'), roots, slot))
    assert(asset.length <= 256 * 1024, id + ' exceeds 256 KiB')
    const sha256 = createHash('sha256').update(asset).digest('hex')
    assets.set(id, asset)
    return { id, name, slot, conflicts, colorable, sha256, size: asset.length }
  })
  const data = bytes({ format: 'tn-accessories-v1', revision, items: entries })
  return { data, entries, assets }
}

function build(output, mode, ...extra) {
  const fixtures = output === '--fixtures'
  assert(output && !extra.length && (fixtures || !output.startsWith('--')) && (!mode || mode === '--sign' && !fixtures),
    'Usage: node build.mjs <new-directory> [--sign] | --fixtures')
  const { data, entries, assets } = compile()
  const { privateKey, publicKey } = mode === '--sign'
    ? { privateKey: createPrivateKey(readFileSync(0)), publicKey: createPublicKey(read('../catalog.pub')) }
    : generateKeyPairSync('ed25519')
  const signature = sign(null, data, privateKey)
  assert(verify(null, data, publicKey, signature), 'Signing key does not match catalog.pub')
  const catalog = bytes({ data: data.toString('base64'), signature: signature.toString('base64') })
  assert(catalog.length <= 1024 * 1024, 'Catalog exceeds 1 MiB')

  if (fixtures) {
    assert(!assets.has('catalog') && !assets.has('step'), 'Reserved fixture filename')
    output = join(import.meta.dirname, 'fixtures')
  } else {
    mkdirSync(output)
    mkdirSync(join(output, 'assets'))
  }
  for (const { id, sha256 } of entries) {
    const file = fixtures ? id + '.json' : 'assets/' + sha256 + '.json'
    writeFileSync(join(output, file), assets.get(id))
  }
  if (!mode) writeFileSync(join(output, 'catalog.pub'), publicKey.export({ type: 'spki', format: 'pem' }))
  writeFileSync(join(output, 'catalog.json'), catalog)
}

assert(import.meta.main !== undefined, 'Use Node 22.18+ or 24.2+')
if (import.meta.main) build(...process.argv.slice(2))
