'use strict'
const { META } = require('./fighters')

/** Zırhını giyen rakibe ve kitini alan bota dövüşten önce tanınan süre (ms). */
const BREAK = 3000
/** En son bu kadar süre (ms) önce dövüştüğü oyuncu hâlâ rakibi sayılır: son patlama ikisini birden öldürebilir. */
const RECENT = 5000
const CHEST = 4
const OWN_CHEST = 6

const armored = item => /_chestplate$/.test(item?.name)

/**
 * Tur düzeni: skoru tutar; ölen rakibe zırhını giyene, ölen bota kitini alana dek mola verir.
 * Oyunculara adlarıyla bakar, bağlantı kopsa da sürer.
 */
class Rounds {
  /**
   * @param stats wins ve losses burada sayılır
   * @param tell (ad, metin) oyuncuya fısıldar
   * @param equip (ad) yetkisi varsa oyuncuya kit verir
   */
  constructor (stats, tell, equip) {
    this.stats = stats
    this.tell = tell
    this.equip = equip
    /** Küçük harfli ad → { name, his, mine, foughtAt, rest }; his: onun, mine: botun aldığı turlar */
    this.rivals = new Map()
    /** Botun kendi molası. */
    this.own = null
    /** !kit isteyenler; dirilince kitleri yenilenir. */
    this.kitted = new Set()
  }

  /** Yeni karşılaşma: skor sıfırlanır. */
  reset () {
    this.rivals.clear()
    this.own = null
    this.stats.wins = this.stats.losses = 0
  }

  /** Beklemeyi bırakır. */
  resume () {
    this.own = null
    for (const rival of this.rivals.values()) rival.rest = null
  }

  /** Bu oyuncuya şimdilik saldırılmaz. */
  waits (name) {
    return this.own !== null || Boolean(this.rivals.get(name.toLowerCase())?.rest)
  }

  /** Bu tick bu oyuncuyla dövüşüyor. */
  fights (name) {
    const key = name.toLowerCase()
    const rival = this.rivals.get(key) ?? { name, his: 0, mine: 0, rest: null }
    rival.foughtAt = performance.now()
    this.rivals.set(key, rival)
  }

  wantsKit (name) {
    this.kitted.add(name.toLowerCase())
    // yazabildiğine göre dirilmiş; bot onu görünce kitini ikinci kez vermesin
    const rest = this.rivals.get(name.toLowerCase())?.rest
    if (rest) rest.back = true
  }

  /** Bir oyuncu öldü. */
  fell (entity) {
    const rival = this.rivals.get(entity.username?.toLowerCase())
    if (!rival) return
    const counts = !rival.rest && performance.now() - rival.foughtAt < RECENT
    rival.rest = { corpse: entity, back: false, since: null }
    if (!counts) return
    rival.mine++
    this.stats.wins++
    this.#report(rival, 'Zırhını giyince')
  }

  /** Bot dövüşürken öldü. */
  died () {
    this.own = { since: null, armored: false }
    const rival = [...this.rivals.values()].sort((a, b) => b.foughtAt - a.foughtAt)[0]
    if (!rival || performance.now() - rival.foughtAt > RECENT) return
    rival.his++
    this.stats.losses++
    this.#report(rival, 'Kitimi alınca')
  }

  #report ({ name, his, mine }, when) {
    this.tell(name, `Skor: sen ${his} - ben ${mine}. ${when} ${BREAK / 1000} saniye sonra başlarım.`)
  }

  /** Bu oyuncu bota vurdu: o hazır, beklemeye gerek yok. */
  hit (name) {
    this.own = null
    const rival = this.rivals.get(name.toLowerCase())
    if (rival?.rest?.back) rival.rest = null
  }

  /** Molaları sürdürür; bot yaşarken her tick çağrılır. */
  tick (bot) {
    const now = performance.now()
    if (this.own) {
      const ready = armored(bot.inventory.slots[OWN_CHEST])
      // kiti hiç gelmezse de süre dirilince başlar
      if (this.own.since === null || (ready && !this.own.armored)) this.own = { since: now, armored: ready }
      if (now - this.own.since >= BREAK) this.own = null
    }
    for (const [key, rival] of this.rivals) {
      const { rest } = rival
      if (!rest) continue
      const entity = bot.players[rival.name]?.entity
      // dirilen oyuncu sunucudan yeni bir varlık olarak gelir
      if (!entity || entity === rest.corpse || entity.metadata[META.health] <= 0) {
        rest.since = null
        continue
      }
      if (!rest.back) {
        rest.back = true
        if (this.kitted.has(key)) this.equip(rival.name)
      }
      rest.since = armored(entity.equipment[CHEST]) ? rest.since ?? now : null
      if (rest.since !== null && now - rest.since >= BREAK) rival.rest = null
    }
  }
}

module.exports = { Rounds }
