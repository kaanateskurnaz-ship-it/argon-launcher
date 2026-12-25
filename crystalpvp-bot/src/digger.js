'use strict'
const { attribute } = require('./fighters')

/** İstemcinin iki kazı arasında beklediği tick. */
const PAUSE = 5
const SPEEDS = { diamond_pickaxe: 8, netherite_pickaxe: 9 }
const HASTE = 2
const FATIGUE = 3

/** Sol tuşu basılı tutup blok kırar; süresi ve kuralları vanilla istemcininkiyle (MultiPlayerGameMode) aynıdır. */
class Digger {
  constructor (bot, clicker) {
    this.bot = bot
    this.clicker = clicker
    this.target = null
    this.progress = 0
    this.held = false
  }

  /** Tuş geçen tick basılı tutulmadıysa yarım kalan kazı silinir. */
  tick () {
    if (!this.held && this.target) {
      this.clicker.dig(1, { ...this.target, face: 0 })
      this.target = null
    }
    this.held = false
  }

  /** Kazı sürüyor mu; sürüyorsa yeni tık sayılmaz. */
  on ({ x, y, z }) {
    return this.target !== null && this.target.x === x && this.target.y === y && this.target.z === z
  }

  /** Nişangâhtaki bloğu kazmayı sürdürür; blok bu tick'te kırıldıysa tıkın sıra numarası, yoksa 0. */
  dig (seen) {
    this.held = true
    let done = 0
    if (!this.on(seen)) {
      this.target = { x: seen.x, y: seen.y, z: seen.z }
      this.progress = 0
      this.clicker.dig(0, seen)
    } else {
      this.progress += this.#speed(seen)
      if (this.progress >= 1) {
        done = this.clicker.dig(2, seen)
        this.target = null
      }
    }
    this.bot.swingArm()
    return done
  }

  /** Bir tick'te kırılan oran (BlockBehaviour.getDestroyProgress). */
  #speed ({ x, y, z }) {
    const { entity, heldItem, registry, world } = this.bot
    const { hardness } = registry.blocksByStateId[world.getBlockStateId(entity.position.clone().set(x, y, z))]
    if (hardness < 0) return 0
    let speed = SPEEDS[heldItem?.name] ?? 1
    if (speed > 1) speed += attribute(entity, 'mining_efficiency', 0)
    if (entity.effects[HASTE]) speed *= 1 + 0.2 * (entity.effects[HASTE].amplifier + 1)
    if (entity.effects[FATIGUE]) speed *= 0.3 ** Math.min(entity.effects[FATIGUE].amplifier + 1, 4)
    if (!entity.onGround) speed /= 5
    if (entity.isInWater) speed /= 5
    return hardness === 0 ? 1 : speed / hardness / (SPEEDS[heldItem?.name] ? 30 : 100)
  }
}

module.exports = { Digger, PAUSE }
