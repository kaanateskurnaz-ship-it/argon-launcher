'use strict'
const { bodyBox, moved, flatDistance, distance } = require('./geometry')
const { REPLACEABLE, HAZARD, WATER, LAVA } = require('./blocks')
const { PathFinder, diggable, STEP, JUMP } = require('./pathfinder')

const LOOKAHEAD = 1.3
const MAX_SAFE_DROP = 3
/** Saldıramadan bu kadar tick geçince yol aranır; yol da bu aralıkla yenilenir. */
const PATIENCE = 15
/** Obsidyen kazmak ~43 tick sürer; bu arada yol değişip kazıyı yarım bırakmasın. */
const DIG_PATIENCE = 75
const KEYS = ['forward', 'back', 'left', 'right', 'jump', 'sprint']
const STILL = { x: 0, z: 0 }

const unit = (x, z) => {
  const length = Math.hypot(x, z)
  return length < 1e-4 ? STILL : { x: x / length, z: z / length }
}

/** Ayaklar: çevredeki yönleri puanlar, en iyisine klavyeyle (W/A/S/D, zıpla, koş) gider; takılırsa yol arar. */
class Mover {
  constructor (bot, view, hands) {
    this.bot = bot
    this.view = view
    this.hands = hands
    this.path = []
    /** Son aramada rakibe daha yakın bir yer bulunamadı (arada lav, uçurum, duvar var). */
    this.unreachable = false
    this.strafeSign = 1
    this.strafeTicks = 0
    this.stuckTicks = 0
    this.idleTicks = 0
    this.pathTimer = 0
    this.tapTicks = 0
    this.last = { x: 0, y: 0, z: 0 }
    this.pathFrom = this.last
  }

  get #feet () {
    return this.bot.entity.position
  }

  get #standing () {
    return this.bot.entity.onGround || this.bot.entity.isInWater
  }

  /** Basılı tuşlar; yazılmayan bırakılır. */
  #keys (pressed) {
    for (const key of KEYS) this.bot.setControlState(key, Boolean(pressed[key]))
  }

  stop () {
    this.#keys({})
  }

  /** Koşarken vurunca hız kesilir; koşma tuşunu bırakıp yeniden basmak bir sonraki vuruşu da savurur (W-tap). */
  recoil () {
    if (!this.bot.getControlState('sprint')) return
    this.bot.entity.velocity.x *= 0.6
    this.bot.entity.velocity.z *= 0.6
    this.tapTicks = 2
  }

  /** Olduğu yerde bekler; sıvıdaysa batmamak için yüzer. */
  rest () {
    this.#keys({ jump: this.bot.entity.isInWater || this.bot.entity.isInLava })
  }

  /** İstenen dünya yönünü, bakış yönüne göre W/A/S/D'ye çevirir. */
  #press (dir, jump) {
    const yaw = Math.PI - this.bot.entity.yaw
    const forward = -Math.sin(yaw) * dir.x + Math.cos(yaw) * dir.z
    const left = Math.cos(yaw) * dir.x + Math.sin(yaw) * dir.z
    this.#keys({
      forward: forward > 0.38,
      back: forward < -0.38,
      left: left > 0.38,
      right: left < -0.38,
      sprint: forward > 0.38 && !this.hands.eating && this.bot.food > 6 && this.tapTicks <= 0,
      jump
    })
  }

  /** Lavda, ateşte ya da ağda kaldıysa rakibi bırakıp en yakın güvenli yere çıkar; yoksa false. */
  escape () {
    const { view } = this
    const [x, y, z] = [this.#feet.x, this.#feet.y + 0.01, this.#feet.z].map(Math.floor)
    if (!view.hazard(x, y, z)) return false
    let best = null
    for (let dx = -4; dx <= 4; dx++) {
      for (let dz = -4; dz <= 4; dz++) {
        for (let dy = -1; dy <= 2; dy++) {
          const [cx, cy, cz] = [x + dx, y + dy, z + dz]
          if (view.top(cx, cy - 1, cz) !== cy || !Number.isNaN(view.top(cx, cy, cz)) || !Number.isNaN(view.top(cx, cy + 1, cz)) || view.hazard(cx, cy, cz)) continue
          const spot = { x: cx + 0.5, y: cy, z: cz + 0.5 }
          if (!best || distance(spot, this.#feet) < distance(best, this.#feet)) best = spot
        }
      }
    }
    if (!best) return false
    this.#press(unit(best.x - this.#feet.x, best.z - this.#feet.z), true)
    return true
  }

  /** Vardığı durağı, saldırırken geçip gittikleriyle birlikte yoldan siler. */
  tick () {
    this.tapTicks--
    if (!this.#standing) return
    const reached = this.path.findLastIndex(stop =>
      flatDistance({ x: stop.x + 0.5, z: stop.z + 0.5 }, this.#feet) < 0.3 && Math.abs(stop.feet - this.#feet.y) < STEP)
    if (reached >= 0) this.path.splice(0, reached + 1)
  }

  /** Yapacak daha iyi bir işi var: yolu aklında tut ama yeni yol arama. */
  busy () {
    this.idleTicks = 0
    this.unreachable = false
  }

  /** Saldırdı, kaçıyor ya da yiyor: yola gerek kalmadı. */
  forget () {
    this.busy()
    this.path.length = 0
  }

  /** Zıplayıp altına blok koyarak yükselecekse bloğun yeri, yoksa null. */
  building () {
    const next = this.path[0]
    if (!next?.built) return null
    const pos = { x: next.x, y: Math.floor(next.feet) - 1, z: next.z }
    const near = flatDistance({ x: next.x + 0.5, z: next.z + 0.5 }, this.#feet) < 0.7 && Math.abs(next.feet - this.#feet.y) < JUMP
    return near && this.view.has(pos.x, pos.y, pos.z, REPLACEABLE) ? pos : null
  }

  /** Sıradaki durağa sığmak için kazılacak blok, yoksa null. */
  digging () {
    const next = this.path[0]
    if (!next || !this.bot.entity.onGround) return null
    for (let y = Math.floor(Math.max(this.#feet.y, next.feet) + 1.7); y >= Math.floor(next.feet + 0.01); y--) {
      if (diggable(this.view, next.x, y, next.z)) return { x: next.x, y, z: next.z }
    }
    return null
  }

  /**
   * Saldıramayan bot rakibe düz yürüyerek de yaklaşamıyorsa yol bulup izler; yol yoksa false.
   * @param options { build, dig }
   */
  approach (foe, options, pitch) {
    const feet = this.#feet
    // başka katta duran ya da önü kapanan bot düz yürüyerek varamaz, beklemeden yol arasın
    const urgent = this.path.length === 0 && this.idleTicks > 3 && (Math.abs(foe.y - feet.y) > JUMP || this.stuckTicks > 3)
    const due = --this.pathTimer <= (urgent ? PATIENCE - 4 : 0)
    if (++this.idleTicks === 1) {
      this.#waitFrom(feet)
    } else if (due && this.#standing) {
      const way = distance(foe, feet) || 1
      const closed = ((feet.x - this.pathFrom.x) * (foe.x - feet.x) + (feet.y - this.pathFrom.y) * (foe.y - feet.y) + (feet.z - this.pathFrom.z) * (foe.z - feet.z)) / way
      if (closed <= 1.5 || this.path.length) {
        this.path = PathFinder.find(this.view, feet, foe, options)
        this.unreachable = this.path.length === 0
      }
      this.#waitFrom(feet)
    }
    const next = this.path[0]
    if (!next) return false
    const x = next.x + 0.5 - feet.x
    const z = next.z + 0.5 - feet.z
    const up = next.feet - feet.y
    const far = Math.hypot(x, z)
    if (far > 2 || up > JUMP) {
      // savrulmuş ya da düşmüş, bu yol artık geçersiz
      this.path.length = 0
      return false
    }
    if (this.digging()) this.stop()
    // ortalandı; aşağı bakınca zıplar, bloğu Brain koyar
    else if (next.built && far < 0.2) this.#keys({ jump: pitch > 80 && this.building() !== null })
    else this.#press(unit(x, z), this.bot.entity.isInWater || (!next.built && up > STEP))
    return true
  }

  #waitFrom ({ x, y, z }) {
    this.pathFrom = { x, y, z }
    this.pathTimer = this.digging() ? DIG_PATIENCE : PATIENCE
  }

  /**
   * @param focus uzaklığı ayarlanacak nokta (rakip)
   * @param ideal korunmak istenen yatay uzaklık
   * @param threats uzak durulacak crystal'lar: [{ center, lethal }]
   */
  around (focus, ideal, threats = []) {
    if (--this.strafeTicks <= 0) {
      this.strafeTicks = 12 + Math.floor(Math.random() * 24)
      this.strafeSign = Math.random() < 0.5 ? 1 : -1
    }
    const feet = this.#feet
    const still = flatDistance(feet, this.last) < 0.05
    this.last = { x: feet.x, y: feet.y, z: feet.z }
    const ahead = unit(focus.x - feet.x, focus.z - feet.z)
    const side = { x: -ahead.z * this.strafeSign, z: ahead.x * this.strafeSign }
    const score = (dir, reach) => {
      const at = { x: feet.x + dir.x * reach, y: feet.y, z: feet.z + dir.z * reach }
      const error = Math.abs(flatDistance(focus, at) - ideal)
      const strafe = error < 1.5 ? 0.35 * (dir.x * side.x + dir.z * side.z) : 0
      const risk = threats.reduce((sum, { center, lethal }) => sum + Math.max(6 - distance(center, at), 0) * (lethal ? 1.2 : 0.6), 0)
      return strafe - error - risk
    }
    let best = null
    let bestScore = score(STILL, 0)
    for (let i = 0; i < 16; i++) {
      const dir = { x: Math.cos(i * Math.PI / 8), z: Math.sin(i * Math.PI / 8) }
      const rise = this.#walkable(dir)
      if (rise < 0) continue
      const value = score(dir, LOOKAHEAD) - 0.15 * rise
      if (value > bestScore) {
        bestScore = value
        best = { dir, rise }
      }
    }
    if (!best) {
      this.stuckTicks = 0
      this.rest()
      return
    }
    this.stuckTicks = still ? this.stuckTicks + 1 : 0
    if (this.stuckTicks > 15) this.strafeTicks = 0
    const { entity } = this.bot
    // koşarken zıplamak daha hızlıdır; uzaktan böyle yaklaşılır
    const hop = entity.onGround && !this.hands.eating && ideal < flatDistance(focus, feet) - 4 && best.dir.x * ahead.x + best.dir.z * ahead.z > 0.9
    this.#press(best.dir, best.rise === 1 || hop || entity.isInWater || (entity.isCollidedHorizontally && entity.onGround) || this.stuckTicks > 8)
  }

  /** -1: gidilemez, 0: düz, 1: bir blok zıplamak gerekir. */
  #walkable (dir) {
    const { view } = this
    const feet = this.#feet
    const body = bodyBox({ x: feet.x, y: feet.y + 0.01, z: feet.z }, 0.58, 1.78)
    let rise = 0
    for (const step of [0.5, 1]) {
      const next = moved(body, dir.x * step, 0, dir.z * step)
      if (view.free(next)) continue
      if (!view.free(moved(next, 0, 1.1, 0)) || !view.free(moved(body, 0, 1.1, 0))) return -1
      rise = 1
      break
    }
    const x = Math.floor(feet.x + dir.x)
    const y = Math.floor(feet.y + 0.1 + rise)
    const z = Math.floor(feet.z + dir.z)
    if (view.has(x, y, z, HAZARD) || view.has(x, y + 1, z, HAZARD)) return -1
    for (let drop = 1; drop <= MAX_SAFE_DROP + 1; drop++) {
      if (view.has(x, y - drop, z, HAZARD | LAVA)) return -1
      if (!Number.isNaN(view.top(x, y - drop, z)) || view.has(x, y - drop, z, WATER)) return rise
    }
    return -1
  }

  /** Bir bloğa gömüldüyse (inci duvar dibine inince olur) boşluğa iter; bkz. LocalPlayer.moveTowardsClosestSpace. */
  pushOut () {
    const { x, z } = this.#feet
    for (const [dx, dz] of [[-0.21, 0.21], [-0.21, -0.21], [0.21, -0.21], [0.21, 0.21]]) this.#pushFrom(x + dx, z + dz)
  }

  #pushFrom (x, z) {
    const cellX = Math.floor(x)
    const cellZ = Math.floor(z)
    if (!this.#blocked(cellX, cellZ)) return
    let closest = null
    for (const [dx, dz] of [[-1, 0], [1, 0], [0, -1], [0, 1]]) {
      const inside = dx !== 0 ? x - cellX : z - cellZ
      const edge = dx + dz > 0 ? 1 - inside : inside
      if (edge < (closest?.edge ?? Infinity) && !this.#blocked(cellX + dx, cellZ + dz)) closest = { edge, dx, dz }
    }
    if (closest?.dx) this.bot.entity.velocity.x = 0.1 * closest.dx
    else if (closest?.dz) this.bot.entity.velocity.z = 0.1 * closest.dz
  }

  #blocked (x, z) {
    for (let y = Math.floor(this.#feet.y + 1e-7); y < this.#feet.y + 1.8 - 1e-7; y++) {
      if (this.view.solid(x, y, z)) return true
    }
    return false
  }
}

module.exports = { Mover }
