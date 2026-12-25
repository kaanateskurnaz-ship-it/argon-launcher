'use strict'
const { distance, bodyBox, moved, clamp } = require('./geometry')
const { CRYSTAL, exposure, rawDamage, damageAfterArmor, scaled } = require('./explosions')

/** Hasar aldıktan sonra bu süre içinde yalnız öncekini aşan hasar işler (ms). */
const IMMUNITY = 500
/** Keskinlik V netherite kılıcın zırhtan önceki hasarı; başkasının vuruşu için tahmin. */
const SWORD_DAMAGE = 11
/** Rakibin direnç iksiri yalnız parçacığının renginden anlaşılır. */
const RESISTANCE_COLOR = 0x9146F0
const RESISTANCE = 10
const CROUCHING = 5
/** Bu kadar süre (ms) kolunu sallamayan rakip tehdit sayılmaz. */
const IDLE = 3000
/** Ölmeyen hedefte de crystal bütünüyle bırakılmasın. */
const LEAST_TRUST = 0.5

const META = { flags: 8, health: 9, particles: 10, absorption: 17, pose: 6 }
const EXPLOSIONS = new Set(['explosion', 'player_explosion', 'bad_respawn_point'])

function attribute (entity, name, fallback) {
  const data = entity.attributes?.[`generic.${name}`] ?? entity.attributes?.[`minecraft:${name}`]
  if (!data) return fallback
  const sum = operation => data.modifiers.reduce((total, m) => m.operation === operation ? total + m.amount : total, 0)
  const total = data.modifiers.reduce((value, m) => m.operation === 2 ? value * (1 + m.amount) : value, 1)
  return (data.value + sum(0)) * (1 + sum(1)) * total
}

/** Dövüşen bir oyuncunun istemcinin gördüğü veriden okunan hali. */
class Fighter {
  constructor (entity) {
    this.entity = entity
    this.velocity = { x: 0, y: 0, z: 0 }
    this.trail = []
    this.hurtAt = -Infinity
    /** Bekleme süresini başlatan hasar (zırhtan önce); ancak bunu aşan kısım işler. */
    this.lastHurt = 0
    /** Hesaplanan hasarın gerçekte işleyen oranı: görünmeyen direnci (iksir seviyesi, eklenti) ele verir. */
    this.trust = 1
    this.doubt = null
    this.healthBefore = 20
    /** Son kol sallayışı: vurdu, blok ya da crystal koydu. */
    this.actedAt = -Infinity
  }

  get position () {
    return this.entity.position
  }

  get health () {
    const { metadata } = this.entity
    return (metadata[META.health] ?? 20) + (metadata[META.absorption] ?? 0)
  }

  get height () {
    return this.entity.metadata[META.pose] === CROUCHING ? 1.5 : 1.8
  }

  get box () {
    return bodyBox(this.position, 0.6, this.height)
  }

  /** Bir süredir hiçbir şey yapmıyor: dövüşmüyor ya da dalgın. */
  get idle () {
    return performance.now() - this.actedAt > IDLE
  }

  get hasTotem () {
    return this.entity.equipment.slice(0, 2).some(item => item?.name === 'totem_of_undying')
  }

  /** Konum paketleri iki tick'te bir gelir; hız birkaç tick'lik yoldan çıkarılır. */
  track (tick) {
    const { x, y, z } = this.position
    const last = this.trail.at(-1)
    if (!last || last.x !== x || last.y !== y || last.z !== z) {
      if (last && distance(last, this.position) > 4) this.trail.length = 0
      this.trail.push({ x, y, z, tick })
    } else if (tick - last.tick > 3) {
      this.trail = [last]
    }
    while (this.trail.length > 2 && tick - this.trail[1].tick >= 3) this.trail.shift()
    const from = this.trail[0]
    const to = this.trail.at(-1)
    const ticks = Math.max(to.tick - from.tick, 1)
    this.velocity = { x: (to.x - from.x) / ticks, y: (to.y - from.y) / ticks, z: (to.z - from.z) / ticks }
    this.#learn(tick)
  }

  /** Bu kadar tick sonra olması beklenen yer; duvara giriyorsa şimdiki yeri. */
  ahead (view, ticks) {
    const { x, y, z } = this.position
    const at = { x: x + this.velocity.x * ticks, y, z: z + this.velocity.z * ticks }
    if (this.entity.onGround === false) {
      let speed = this.velocity.y
      for (let i = 0; i < ticks; i++) {
        speed = (speed - 0.08) * 0.98
        const ground = view.floor(at.x, at.y, at.z, at.y + speed)
        at.y = Number.isNaN(ground) ? at.y + speed : ground
        if (at.y === ground) break
      }
    }
    const box = moved(this.box, at.x - x, at.y - y, at.z - z)
    const inside = [box[0] + 0.01, box[1] + 0.01, box[2] + 0.01, box[3] - 0.01, box[4] - 0.01, box[5] - 0.01]
    return view.free(inside) ? { feet: at, box } : { feet: { x, y, z }, box: this.box }
  }

  /** Patlamadan beklenen kaybı, sonraki birkaç tick'te görülen en düşük canla karşılaştırır. */
  #learn (tick) {
    if (this.doubt) {
      this.doubt.least = Math.min(this.doubt.least, this.health)
      if (tick >= this.doubt.until) {
        const real = (this.doubt.before - this.doubt.least) / this.doubt.expected
        this.trust = (this.trust + clamp(real, LEAST_TRUST, 1)) / 2
        this.doubt = null
      }
    }
    this.healthBefore = this.health
  }

  /** Bu patlama can + absorption'dan şu kadar götürmeliydi. */
  expect (loss, tick) {
    if (loss > 3 && !this.doubt) this.doubt = { expected: Math.min(loss, this.healthBefore), before: this.healthBefore, least: Infinity, until: tick + 4 }
  }

  /** @param delay vuruşun sunucuya varmasına kalan süre (ms) */
  immune (delay) {
    return performance.now() - this.hurtAt + delay < IMMUNITY
  }
}

/** Botla rakiplerinin savunmasını ve hasar bekleme süresini paketlerden izler. */
class Fighters {
  constructor (bot) {
    this.bot = bot
    this.known = new Map()
    this.blasts = []
    this.enchantments = []
    this.damageTypes = []
    this.difficulty = 'normal'
    const client = bot._client
    client.on('registry_data', ({ id, entries }) => {
      const names = () => entries.map(e => e.key.replace('minecraft:', ''))
      if (id === 'minecraft:enchantment') this.enchantments = names()
      else if (id === 'minecraft:damage_type') this.damageTypes = names()
    })
    client.on('difficulty', ({ difficulty }) => {
      this.difficulty = ['peaceful', 'easy', 'normal', 'hard'][difficulty] ?? difficulty
    })
    client.on('damage_event', packet => {
      const fighter = this.known.get(packet.entityId)
      if (!fighter) return
      const type = this.damageTypes[packet.sourceTypeId]
      fighter.hurtAt = performance.now()
      fighter.lastHurt = type === 'player_attack' ? SWORD_DAMAGE : 1
      fighter.exploded = EXPLOSIONS.has(type)
    })
    client.on('animation', ({ entityId }) => {
      const fighter = this.known.get(entityId)
      if (fighter) fighter.actedAt = performance.now()
    })
    client.on('explosion', ({ center, radius }) => this.blasts.push({ center, radius: radius ?? CRYSTAL }))
    // Mineflayer oyuncuların yerde olup olmadığını saklamıyor
    for (const name of ['rel_entity_move', 'entity_move_look', 'entity_look', 'sync_entity_position']) {
      client.on(name, ({ entityId, onGround }) => {
        const entity = bot.entities[entityId]
        if (entity && entityId !== bot.entity?.id) entity.onGround = onGround
      })
    }
    bot.on('entityGone', entity => this.known.delete(entity.id))
  }

  of (entity) {
    let fighter = this.known.get(entity.id)
    if (fighter?.entity !== entity) {
      fighter = new Fighter(entity)
      this.known.set(entity.id, fighter)
    }
    return fighter
  }

  /** Geçen tick'ten beri gelen patlamaların kime ne kadar vurduğunu işler. */
  tick (view, tick) {
    for (const fighter of this.known.values()) {
      for (const { center, radius } of this.blasts) {
        if (!fighter.immune(0)) continue
        const raw = rawDamage(center, radius, fighter.position, exposure(view, center, fighter.box))
        if (fighter.exploded) fighter.expect(this.loss(fighter, this.defence(fighter), raw, false), tick)
        fighter.lastHurt = fighter.exploded ? scaled(raw, this.difficulty) : Math.max(fighter.lastHurt, scaled(raw, this.difficulty))
        fighter.exploded = false
      }
      fighter.track(tick)
    }
    this.blasts.length = 0
  }

  /** O anki savunma; aday noktalar için yüzlerce kez sorulduğundan tick başında bir kez okunur. */
  defence (fighter) {
    const { entity } = fighter
    const self = entity === this.bot.entity
    const armor = self ? this.bot.inventory.slots.slice(5, 9) : entity.equipment.slice(2, 6)
    let protection = 0
    for (const item of armor) {
      if (item) protection += this.enchantment(item, 'protection') + 2 * this.enchantment(item, 'blast_protection')
    }
    const effect = self ? entity.effects[RESISTANCE] : undefined
    const glowing = (entity.metadata[META.particles] ?? []).some(p => (p.data & 0xFFFFFF) === RESISTANCE_COLOR)
    return {
      armor: attribute(entity, 'armor', 0),
      toughness: attribute(entity, 'armor_toughness', 0),
      protection,
      resistance: effect ? effect.amplifier + 1 : glowing ? 1 : 0
    }
  }

  /**
   * Patlamanın can + absorption'dan götüreceği. Bekleme süresindeki oyuncuda yalnız önceki hasarı aşan kısım işler.
   */
  loss (fighter, defence, raw, immune) {
    if (raw <= 0) return 0
    const damage = scaled(raw, this.difficulty) - (immune ? fighter.lastHurt : 0)
    return damage > 0 ? damageAfterArmor(damage, defence) : 0
  }

  enchantment (item, name) {
    const list = item.enchants?.enchantments ?? item.enchants ?? []
    const found = Array.isArray(list) ? list.find(e => (e.name ?? this.enchantments[e.id]) === name) : undefined
    return found ? found.level ?? found.lvl : 0
  }
}

module.exports = { Fighters, attribute, META }
