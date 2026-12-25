'use strict'
const { Vec3 } = require('vec3')

const SAMPLES = 16
/** Onayı gelmeyen tık bu kadar beklenir (ms). */
const PATIENCE = 2000

/**
 * Botun koyduğu ya da kırdığı bloğu gerçek istemci gibi hemen dünyaya işler. Sunucu tıkın sırasını onaylayınca
 * onun bildirdiği hal geçer; reddettiği blok böylece kendiliğinden düzelir. Gecikmeyi de bu onaylardan ölçer.
 */
class Predictor {
  /** @param onAnswer (blok, kabul edildi mi) */
  constructor (bot, onAnswer) {
    this.bot = bot
    this.onAnswer = onAnswer
    this.pending = new Map()
    this.sent = []
    this.samples = []
    const client = bot._client
    client.on('acknowledge_player_digging', ({ sequenceId }) => this.#acknowledged(sequenceId))
    client.on('block_change', ({ location, type }) => this.#verified(location.x, location.y, location.z, type))
    client.on('multi_block_change', ({ chunkCoordinates: chunk, records }) => {
      if (this.pending.size === 0) return
      for (const record of records) {
        this.#verified(chunk.x * 16 + ((record >> 8) & 15), chunk.y * 16 + (record & 15), chunk.z * 16 + ((record >> 4) & 15), Math.floor(record / 4096))
      }
    })
    client.on('respawn', () => this.pending.clear())
  }

  /** Tıkla görünen sonucu arasındaki ortalama süre (tick). */
  get lag () {
    return this.samples.length ? this.samples.reduce((a, b) => a + b) / this.samples.length / 50 : this.ping / 50 + 0.5
  }

  /** Ağın gidiş-dönüş süresi (ms). Onay sunucunun tick'ini de beklediğinden en kısa ölçüm gerçeğe en yakınıdır. */
  get ping () {
    return this.samples.length ? Math.min(...this.samples) : this.bot.player?.ping ?? 0
  }

  /** Sıradaki tıkın numarası. */
  next () {
    const sequence = this.bot._nextSequence()
    this.sent.push({ sequence, at: performance.now() })
    return sequence
  }

  /** Bu tıkla blok şu hale gelecek. */
  set (x, y, z, state, sequence) {
    const pos = new Vec3(x, y, z)
    const key = `${x},${y},${z}`
    const entry = this.pending.get(key) ?? { pos, server: this.bot.world.getBlockStateId(pos) }
    entry.state = state
    entry.sequence = sequence
    entry.at = performance.now()
    this.pending.set(key, entry)
    this.bot.world.setBlockStateId(pos, state)
  }

  tick () {
    const oldest = this.sent[0]
    if (oldest && performance.now() - oldest.at > PATIENCE) this.#settle(oldest.sequence)
  }

  #verified (x, y, z, state) {
    const entry = this.pending.get(`${x},${y},${z}`)
    if (!entry) return
    entry.server = state
    if (state !== entry.state) this.bot.world.setBlockStateId(entry.pos, entry.state)
  }

  #acknowledged (sequence) {
    const click = this.sent.find(s => s.sequence === sequence)
    if (click) {
      this.samples.push(performance.now() - click.at)
      if (this.samples.length > SAMPLES) this.samples.shift()
    }
    this.#settle(sequence)
  }

  #settle (sequence) {
    this.sent = this.sent.filter(s => s.sequence > sequence)
    for (const [key, entry] of this.pending) {
      if (entry.sequence > sequence) continue
      this.pending.delete(key)
      if (this.bot.world.getBlockStateId(entry.pos) !== entry.server) this.bot.world.setBlockStateId(entry.pos, entry.server)
      this.onAnswer(entry, entry.server === entry.state)
    }
  }
}

module.exports = { Predictor }
