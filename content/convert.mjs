import assert from 'node:assert/strict'
import { crc32, inflateSync } from 'node:zlib'

export const slots = {
  head: ['head'], face: ['head'], neck: ['body'], chest: ['body', 'armL', 'armR'],
  back: ['body'], wings: ['body'], hands: ['armL', 'armR'], waist: ['body'],
  legs: ['legL', 'legR'], feet: ['legL', 'legR'], tail: ['body'], shoulders: ['body'], pets: ['body']
}

const origins = {
  head: [0, 24, 0], body: [0, 24, 0], armL: [-5, 22, 0], armR: [5, 22, 0],
  legL: [-1.9, 12, 0], legR: [1.9, 12, 0]
}

function texture({ source, path, relative_path, uv_width, uv_height }, { width, height }) {
  assert(!path && !relative_path && source.startsWith('data:image/png;base64,'), 'Embed one PNG')
  assert((uv_width ?? width) === width && (uv_height ?? height) === height, 'UV resolution mismatch')
  assert([width, height].every(n => Number.isInteger(n) && n > 0 && n <= 256), 'Invalid resolution')
  const base64 = source.slice('data:image/png;base64,'.length)
  assert(base64.length < 256 * 1024, 'Texture exceeds model budget')
  const png = Buffer.from(base64, 'base64')
  assert(png.toString('base64') === base64 && png.subarray(0, 8).toString('hex') === '89504e470d0a1a0a', 'Invalid PNG')
  const data = []
  let offset = 8
  while (offset < png.length) {
    const length = png.readUInt32BE(offset)
    const end = offset + length + 8
    const type = png.toString('latin1', offset + 4, offset + 8)
    const chunk = png.subarray(offset + 8, end)
    assert(crc32(png.subarray(offset + 4, end)) === png.readUInt32BE(end), 'PNG checksum')
    if (offset === 8) {
      assert(type === 'IHDR' && length === 13 && chunk.readUInt32BE() === width && chunk.readUInt32BE(4) === height)
      assert(chunk.subarray(8).equals(Buffer.from([8, 6, 0, 0, 0])), 'Expected non-interlaced RGBA8')
    } else if (type === 'IDAT') data.push(chunk)
    else if (type === 'IEND') {
      assert(!length && end + 4 === png.length, 'Trailing PNG bytes')
      const stride = 4 * width + 1
      const { buffer, engine } = inflateSync(Buffer.concat(data), { maxOutputLength: stride * height, info: true })
      assert(engine.bytesWritten === data.reduce((n, d) => n + d.length, 0) && buffer.length === stride * height)
      for (let i = 0; i < buffer.length; i += stride) assert(buffer[i] <= 4, 'PNG filter')
      return base64
    } else {
      assert(!data.length && ({ sRGB: 1, gAMA: 4, pHYs: 9 })[type] === length, 'Unsupported PNG chunk')
    }
    offset = end + 4
  }
  assert.fail('Missing IEND')
}

const rounded = n => Number(n.toFixed(5))

function vector(v, limit = 64) {
  assert(Array.isArray(v) && v.length === 3 && v.every(n => Number.isFinite(n) && Math.abs(n) <= limit), 'Invalid vector')
  return v
}

function rotation(v) {
  const [x, y, z] = vector(v, 360)
  return [-x, -y, z]
}

function clips(animations, groups) {
  const result = {}
  for (const a of animations) {
    assert(['idle', 'walk', 'fly'].includes(a.name) && !result[a.name] && a.loop === 'loop', 'Invalid clip')
    assert(!a.anim_time_update && !a.blend_weight && !a.start_delay && !a.loop_delay, 'Animation expressions')
    assert(Number.isFinite(a.length) && a.length >= 0.01 && a.length <= 60, 'Invalid duration')
    const tracks = Object.create(null)
    for (const [id, track] of Object.entries(a.animators)) {
      const group = groups.get(id)
      assert(group && track.type === 'bone' && !track.rotation_global && !track.quaternion_interpolation, 'Invalid track')
      assert(track.keyframes.length <= 256, 'Too many keyframes')
      let previous = -1
      const frames = track.keyframes.map(({ channel, interpolation, time, data_points }) => {
        assert(channel === 'rotation' && interpolation === 'linear' && data_points.length === 1, 'Expected linear rotation')
        assert(Number.isFinite(time) && time >= 0 && time <= a.length && Math.fround(time) > Math.fround(previous), 'Invalid keyframe time')
        previous = time
        const { x, y, z } = data_points[0]
        const angles = [x, y, z].map(s => {
          assert(typeof s === 'number' || typeof s === 'string' && /^-?(?:\d+\.?\d*|\.\d+)$/.test(s), 'Rotation expression')
          return Number(s)
        })
        return [time, ...rotation(angles)]
      })
      assert(frames[0]?.[0] === 0 && previous === a.length, 'Missing loop endpoints')
      assert.deepEqual(frames[0].slice(1), frames.at(-1).slice(1), 'Discontinuous loop')
      tracks[group.name] = frames
    }
    assert(Object.keys(tracks).length, 'Empty clip')
    result[a.name] = { duration: a.length, tracks }
  }
  return result
}

export function convert(project, roots, slot) {
  const { meta, groups, elements, outliner, resolution, textures, animations = [] } = project
  assert(meta.format_version === '5.0' && meta.model_format === 'free' && meta.box_uv, 'Expected Blockbench 5.0 free Box UV')
  assert(!project.variable_placeholders && !project.animation_controllers?.length, 'Unsupported expressions')
  assert(Array.isArray(groups) && groups.length > 0 && groups.length <= 16, 'Bone limit')
  assert(Array.isArray(elements) && elements.length > 0 && elements.length <= 64, 'Cube limit')
  assert(Array.isArray(outliner) && Array.isArray(animations), 'Invalid outliner or clips')
  assert(textures.length === 1, 'Expected one texture')
  const png = texture(textures[0], resolution)
  const groupMap = new Map(groups.map(g => [g.uuid, g]))
  const cubes = new Map(elements.map(c => [c.uuid, c]))
  assert(groupMap.size === groups.length && cubes.size === elements.length, 'Duplicate UUID')
  const names = new Set()
  const bones = []

  function visit(node, parent, part) {
    const group = groupMap.get(node.uuid)
    assert(group && typeof node.uuid === 'string', 'Unknown group')
    const { name, origin, rotation: angles = [0, 0, 0] } = group
    assert(typeof name === 'string' && /^[a-zA-Z0-9_-]{1,64}$/.test(name) && name !== '__proto__' && !names.has(name), 'Invalid or duplicate group')
    assert(Array.isArray(node.children) && !group.mirror_uv && group.export !== false && !group.reset, name)
    names.add(name)
    if (!parent) {
      assert(Object.hasOwn(roots, name), 'Unbound root')
      part = roots[name]
    }
    assert(typeof part === 'string' && slots[slot].includes(part), 'Invalid attachment for ' + name)
    const [ox, oy] = origins[part]
    const point = ([x, y, z]) => vector([rounded(ox - x), rounded(oy - y), z])
    const r = rotation(angles)
    const bone = { name, ...(parent ? { parent } : { attachTo: part }), pivot: point(vector(origin)), cubes: [] }
    if (r.some(Boolean)) bone.rotation = r
    bones.push(bone)
    for (const child of node.children) {
      if (typeof child !== 'string') {
        visit(child, name, part)
        continue
      }
      const c = cubes.get(child)
      assert(c && c.type === 'cube' && c.box_uv && !c.mirror_uv && !c.inflate && c.export !== false, 'Invalid cube')
      cubes.delete(child)
      assert(!vector(c.rotation ?? [0, 0, 0]).some(Boolean), 'Rotate a group instead')
      assert(['north', 'south', 'east', 'west', 'up', 'down'].every(face => c.faces[face]?.texture === 0 && !c.faces[face].rotation), 'Unsupported face')
      const from = vector(c.from), to = vector(c.to)
      const size = to.map((n, i) => rounded(n - from[i]))
      assert(size.every(n => Number.isInteger(n) && n > 0 && n <= 64), 'Invalid size')
      const uv = c.uv_offset ?? [0, 0]
      const [w, h, d] = size
      assert(Array.isArray(uv) && uv.length === 2 && uv.every(n => Number.isInteger(n) && n >= 0)
        && uv[0] + 2 * (w + d) <= resolution.width && uv[1] + h + d <= resolution.height, 'Invalid UV')
      bone.cubes.push({ from: point([to[0], to[1], from[2]]), size, uv })
    }
  }

  for (const node of outliner) visit(node)
  assert(!cubes.size && bones.length === groups.length && Object.keys(roots).length === outliner.length, 'Unbound elements')
  return { version: 1, texture: png, bones, clips: clips(animations, groupMap) }
}
