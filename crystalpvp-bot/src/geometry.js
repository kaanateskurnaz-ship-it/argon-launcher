'use strict'

/** Kutular [x0, y0, z0, x1, y1, z1]; açılar oyunun derecesi (yaw 0 güney, pitch 90 aşağı). */

const DEG = Math.PI / 180
/** Paketteki yüz numarasına göre: alt, üst, kuzey, güney, batı, doğu. */
const FACES = [[0, -1, 0], [0, 1, 0], [0, 0, -1], [0, 0, 1], [-1, 0, 0], [1, 0, 0]]

const wrap = angle => ((angle + 180) % 360 + 360) % 360 - 180
const clamp = (value, min, max) => Math.min(Math.max(value, min), max)
const flatDistance = (a, b) => Math.hypot(a.x - b.x, a.z - b.z)
const distanceSq = (a, b) => (a.x - b.x) ** 2 + (a.y - b.y) ** 2 + (a.z - b.z) ** 2
const distance = (a, b) => Math.sqrt(distanceSq(a, b))

const bodyBox = (feet, width = 0.6, height = 1.8) => [feet.x - width / 2, feet.y, feet.z - width / 2, feet.x + width / 2, feet.y + height, feet.z + width / 2]
const cube = (x, y, z, height = 1) => [x, y, z, x + 1, y + height, z + 1]
const moved = (box, x, y, z) => [box[0] + x, box[1] + y, box[2] + z, box[3] + x, box[4] + y, box[5] + z]
const grown = (box, by) => [box[0] - by, box[1] - by, box[2] - by, box[3] + by, box[4] + by, box[5] + by]
const overlap = (a, b) => a[0] < b[3] && a[3] > b[0] && a[1] < b[4] && a[4] > b[1] && a[2] < b[5] && a[5] > b[2]

function distanceToBox (p, box) {
  return Math.hypot(
    Math.max(box[0] - p.x, 0, p.x - box[3]), Math.max(box[1] - p.y, 0, p.y - box[4]), Math.max(box[2] - p.z, 0, p.z - box[5])
  )
}

function direction (yaw, pitch) {
  const flat = Math.cos(pitch * DEG)
  return { x: -Math.sin(yaw * DEG) * flat, y: -Math.sin(pitch * DEG), z: Math.cos(yaw * DEG) * flat }
}

function anglesTo (from, to) {
  const x = to.x - from.x
  const z = to.z - from.z
  return { yaw: Math.atan2(z, x) / DEG - 90, pitch: -Math.atan2(to.y - from.y, Math.hypot(x, z)) / DEG }
}

/** Işının kutuya girdiği uzaklık ve yüz; değmiyorsa null. Başlangıç kutunun içindeyse uzaklık 0. */
function rayBox (from, dir, box) {
  let near = 0
  let far = Infinity
  let face = -1
  for (let axis = 0; axis < 3; axis++) {
    const at = axis === 0 ? from.x : axis === 1 ? from.y : from.z
    const step = axis === 0 ? dir.x : axis === 1 ? dir.y : dir.z
    if (Math.abs(step) < 1e-9) {
      if (at <= box[axis] || at >= box[axis + 3]) return null
      continue
    }
    const enter = ((step > 0 ? box[axis] : box[axis + 3]) - at) / step
    const exit = ((step > 0 ? box[axis + 3] : box[axis]) - at) / step
    if (enter > near) {
      near = enter
      face = axis === 0 ? (step > 0 ? 4 : 5) : axis === 1 ? (step > 0 ? 0 : 1) : (step > 0 ? 2 : 3)
    }
    if (exit < far) far = exit
    if (near > far) return null
  }
  return { distance: near, face }
}

module.exports = {
  DEG, FACES, wrap, clamp, flatDistance, distanceSq, distance, bodyBox, cube, moved, grown, overlap, distanceToBox, direction, anglesTo, rayBox
}
