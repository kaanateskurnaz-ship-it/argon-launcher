'use strict'
const { FACES, direction, distanceSq, distanceToBox, rayBox } = require('./geometry')

const BLOCK_RANGE = 4.5
const ENTITY_RANGE = 3
const FACE_SAMPLES = [0.5, 0.2, 0.8]
const ANY_FACE = () => true

/**
 * Vanilla istemcinin nişangâhı ve fare tıkları. Bot buradan geçmeyen hiçbir şeye dokunamaz: duvar arkası, menzil dışı yok.
 * Tıklar beklemeden, doğrudan paketle gider.
 */
class Clicker {
  constructor (bot, view, predictor) {
    this.bot = bot
    this.view = view
    this.predictor = predictor
    this.eye = { x: 0, y: 0, z: 0 }
    /** Nişangâhı kesen varlıklar: [{ entity, box }] */
    this.bodies = []
  }

  /** Tick'in göz konumu ve çevredeki varlıklar. */
  begin (eye, bodies) {
    this.eye = eye
    this.bodies = bodies
  }

  /** Nişangâhın altında ne var: { entity, distance } ya da { x, y, z, face, distance }; menzilde bir şey yoksa null. */
  crosshair (yaw, pitch) {
    return this.#trace(direction(yaw, pitch), 0)
  }

  /** @param margin varlık, arkasındaki bloktan en az bu kadar önde olmalı */
  #trace (dir, margin) {
    const block = this.view.look(this.eye, dir, BLOCK_RANGE)
    let nearest = null
    for (const { entity, box } of this.bodies) {
      const hit = rayBox(this.eye, dir, box)
      if (hit && hit.distance < (nearest?.distance ?? BLOCK_RANGE)) nearest = { entity, distance: hit.distance }
    }
    if (nearest && (!block || nearest.distance < block.distance - margin)) return nearest.distance < ENTITY_RANGE ? nearest : null
    // aynı uzaklıktaki blokla varlıktan hangisinin öne çıkacağı yuvarlamaya kalır; plan buna güvenmesin
    return nearest && nearest.distance < block.distance + margin ? null : block
  }

  /** Göz, verilen noktaya baksaydı nişangâhın altında ne olurdu. */
  #lookingAt (point) {
    const length = Math.sqrt(distanceSq(point, this.eye))
    return this.#trace({ x: (point.x - this.eye.x) / length, y: (point.y - this.eye.y) / length, z: (point.z - this.eye.z) / length }, 0.001)
  }

  /** Bloğun şu an tıklanabilecek en yakın noktası: { x, y, z, face, point }; yoksa null. */
  face (x, y, z, allowed = ANY_FACE) {
    const [x0, y0, z0, x1, y1, z1] = this.view.outline(x, y, z)
    let best = null
    let bestDistance = BLOCK_RANGE ** 2
    for (let face = 0; face < 6; face++) {
      if (!allowed(face)) continue
      const [nx, ny, nz] = FACES[face]
      const facing = nx + ny + nz > 0
        ? (this.eye.x - x1) * nx + (this.eye.y - y1) * ny + (this.eye.z - z1) * nz
        : (this.eye.x - x0) * nx + (this.eye.y - y0) * ny + (this.eye.z - z0) * nz
      if (facing <= 0.01) continue
      for (const a of FACE_SAMPLES) {
        for (const b of FACE_SAMPLES) {
          const point = {
            x: nx === 0 ? x0 + a * (x1 - x0) : nx > 0 ? x1 : x0,
            y: ny === 0 ? y0 + (nx === 0 ? b : a) * (y1 - y0) : ny > 0 ? y1 : y0,
            z: nz === 0 ? z0 + b * (z1 - z0) : nz > 0 ? z1 : z0
          }
          const far = distanceSq(point, this.eye)
          if (far >= bestDistance) continue
          const seen = this.#lookingAt(point)
          if (seen && !seen.entity && seen.x === x && seen.y === y && seen.z === z && seen.face === face) {
            best = { x, y, z, face, point }
            bestDistance = far
          }
        }
      }
    }
    return best
  }

  /** Varlığın şu an vurulabilecek bir noktası; yoksa null. */
  body (entity, box) {
    if (distanceToBox(this.eye, box) >= ENTITY_RANGE) return null
    const inside = (value, axis) => Math.min(Math.max(value, box[axis] + 0.05), box[axis + 3] - 0.05)
    const x = (box[0] + box[3]) / 2
    const y = (box[1] + box[4]) / 2
    const z = (box[2] + box[5]) / 2
    const points = [
      { x: inside(this.eye.x, 0), y: inside(this.eye.y, 1), z: inside(this.eye.z, 2) },
      { x, y, z },
      { x, y: box[4] - 0.1, z },
      { x, y: box[1] + 0.15, z },
      { x: box[0] + 0.1, y, z: box[2] + 0.1 },
      { x: box[3] - 0.1, y, z: box[2] + 0.1 },
      { x: box[0] + 0.1, y, z: box[5] - 0.1 },
      { x: box[3] - 0.1, y, z: box[5] - 0.1 }
    ]
    return points.find(point => this.#lookingAt(point)?.entity === entity) ?? null
  }

  inHitRange (box) {
    return distanceToBox(this.eye, box) < ENTITY_RANGE
  }

  /** Sol tık. */
  attack (entity) {
    this.bot.attack(entity)
  }

  /** Nişangâhın altındaki bloğa sağ tık; tıkın sıra numarasını döndürür. */
  useOn (seen, yaw, pitch) {
    const dir = direction(yaw, pitch)
    const sequence = this.predictor.next()
    this.bot._client.write('block_place', {
      hand: 0,
      location: { x: seen.x, y: seen.y, z: seen.z },
      direction: seen.face,
      cursorX: this.eye.x + dir.x * seen.distance - seen.x,
      cursorY: this.eye.y + dir.y * seen.distance - seen.y,
      cursorZ: this.eye.z + dir.z * seen.distance - seen.z,
      insideBlock: false,
      sequence,
      worldBorderHit: false
    })
    this.bot.swingArm()
    return sequence
  }

  /** Havaya sağ tık (yemek, inci). */
  use (yaw, pitch) {
    this.bot._client.write('use_item', { hand: 0, sequence: this.predictor.next(), rotation: { x: yaw, y: pitch } })
  }

  /** Bloğu kırma adımı: status 0 başla, 1 vazgeç, 2 bitir. */
  dig (status, { x, y, z, face }) {
    const sequence = status === 1 ? 0 : this.predictor.next()
    this.bot._client.write('block_dig', { status, location: { x, y, z }, face, sequence })
    return sequence
  }
}

module.exports = { Clicker, BLOCK_RANGE, ENTITY_RANGE }
