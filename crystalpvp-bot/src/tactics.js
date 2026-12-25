'use strict'
const { FACES, bodyBox, cube, overlap, distanceSq, distanceToBox } = require('./geometry')
const { AIR, REPLACEABLE, BASE, THIN, LAVA } = require('./blocks')
const { CRYSTAL, ANCHOR, exposure, rawDamage } = require('./explosions')

/** Bundan düşük kazançlı işe tık harcanmaz. */
const MIN_SCORE = 0.8
const CLICK_CANDIDATES = 8
const ENTITY_RANGE = 3
/** Rakibin çevresinde bakılacak blokların göze uzaklığı (karesi). */
const SCAN_RANGE = 27
/** Kendi patlamasının lava ya da uçuruma savurmasının bedeli (can). */
const FALL_COST = 10
/** İstemcinin hesabı sunucununkinden bu kadar sapabilir; ölüm kararı buna güvenmesin. */
const DEATH_MARGIN = 1
/** Bundan azını götüren crystal'dan kaçılmaz (can). */
const THREAT = 3
/** Kendi totemini harcayacaksa rakibin öleceği kesin olmalı. */
const KILL_MARGIN = 2

/** Yapılabilecek işler ve patlayana dek gereken tık sayısı. */
const CLICKS = { break: 1, melee: 1, blow: 1, crystal: 2, charge: 2, base: 3, anchor: 3, douse: 3 }

const crystalBox = center => bodyBox(center, 2, 2)

/** O tick'te yapılabilecek saldırıları bulur, verilen/alınan hasara göre puanlar. */
class Tactics {
  /**
   * @param scene { view, clicker, fighters, skill, me, foe, crystals, bodies, spent, ping, trade }
   *   crystals: vurulabilecek end crystal'lar [{ entity, center, box, ready }];
   *   bodies: yer kaplayan varlıklar [{ entity, box, solid }]; spent: şimdilik denenmeyecek obsidyenler;
   *   trade: rakibin canına karşılık kendi totemi verilebilir
   */
  constructor (scene) {
    Object.assign(this, scene)
    const { view, fighters, me, foe, skill, ping } = scene
    this.mine = fighters.defence(me)
    this.his = fighters.defence(foe)
    this.myHealth = me.health
    this.foeHealth = foe.health
    this.foeImmune = foe.immune(ping)
    // kendi hesabında yanılırsa ölür: bekleme süresinin sonuna güvenmez
    this.iAmImmune = me.immune(ping + 100)
    // rakip ekranda göründüğü yerde değil, tık sunucuya varınca olacağı yerde patlamaya yakalanır
    this.now = foe.ahead(view, Math.round(ping / 50))
    this.ahead = foe.ahead(view, Math.round(ping / 50) + skill.lead)
    this.candidates = []
    this.holding = false
    /** Patlarsa botun canını ciddi götürecek crystal'lar: [{ center, lethal }] */
    this.threats = []
    this.#crystals()
  }

  /**
   * Şu an tıklanabilecek en kazançlı iş: { kind, score, kills, entity, pos, click, aim }; yoksa null.
   * @param can yapılabilen işler { break, crystal, base, anchor, charge, blow, douse, melee }
   */
  best (can) {
    this.can = can
    if (!can.break) this.candidates.length = 0
    if (can.crystal || can.base || can.anchor || can.charge || can.blow) this.#spots()
    if (can.melee) this.#melee()
    let tried = 0
    while (tried < CLICK_CANDIDATES) {
      const candidate = this.#pop()
      if (!candidate) return null
      if (!candidate.exact) {
        this.#refine(candidate)
        continue
      }
      tried++
      const option = this.#reach(candidate)
      if (option) return option
    }
    return null
  }

  #crystals () {
    for (const { entity, center, box, ready } of this.crystals) {
      const cost = this.#lossOf(this.me, this.mine, this.me.position, this.me.box, center, CRYSTAL, this.iAmImmune)
      if (cost > THREAT) this.threats.push({ center, lethal: cost >= this.myHealth - DEATH_MARGIN })
      if (!ready || distanceToBox(this.clicker.eye, box) >= ENTITY_RANGE) continue
      const raw = this.#rawOn(this.now.feet, this.now.box, center, CRYSTAL)
      const gain = this.#gain(raw, this.foeImmune)
      if (this.skill.dtap && this.foeImmune && gain < this.foeHealth) {
        const full = this.#gain(raw, false)
        if (full > 2 && gain < full * 0.75) {
          // hasar bekleme süresi bitince tam vurur; crystal'ı elde tut
          this.holding = true
          continue
        }
      }
      this.#add({ kind: 'break', entity, box, exact: true }, gain, cost + (cost > 0 ? this.#throwCost(center) : 0))
    }
  }

  #spots () {
    const { view, can } = this
    const { eye } = this.clicker
    const [ox, oy, oz] = [this.ahead.feet.x, this.ahead.feet.y + 0.01, this.ahead.feet.z].map(Math.floor)
    for (let y = oy - 3; y <= oy + 2; y++) {
      for (let z = oz - 3; z <= oz + 3; z++) {
        for (let x = ox - 3; x <= ox + 3; x++) {
          const middle = { x: x + 0.5, y: y + 0.5, z: z + 0.5 }
          if (distanceSq(middle, eye) > SCAN_RANGE) continue
          const charge = view.table.charge[view.state(x, y, z)]
          if (charge >= 0) {
            const kind = charge > 0 ? 'blow' : 'charge'
            if (can[kind]) this.#blast(kind, x, y, z, middle, ANCHOR, view.table.air)
            continue
          }
          const base = view.has(x, y, z, BASE)
          if (!base && !(view.has(x, y, z, REPLACEABLE) && view.supported(x, y, z) && !this.#occupied(cube(x, y, z)))) continue
          if (!base && can.anchor) this.#blast('anchor', x, y, z, middle, ANCHOR, view.table.air)
          if (this.holding || !can.crystal || !(base || can.base)) continue
          const center = { x: x + 0.5, y: y + 1, z: z + 0.5 }
          if (distanceToBox(eye, crystalBox(center)) >= ENTITY_RANGE || this.spent.has(`${x},${y},${z}`)) continue
          const burning = !view.has(x, y + 1, z, AIR)
          if (burning && !(base && can.douse && view.has(x, y + 1, z, THIN))) continue
          if (this.#crowded(cube(x, y + 1, z, 2))) continue
          this.#blast(burning ? 'douse' : base ? 'crystal' : 'base', x, y, z, center, CRYSTAL, view.table.obsidian)
        }
      }
    }
  }

  /** @param pretend patlama anında blokta duracak olan */
  #blast (kind, x, y, z, center, radius, pretend) {
    const open = rawDamage(center, radius, this.ahead.feet, 1)
    if (this.#gain(open, false) < 1.5) return
    const now = kind === 'blow'
    // ışın hesabı pahalı: aday önce en iyi ihtimaldeki puanıyla (rakip açıkta, bana zarar yok) sıraya girer
    this.#add({ kind, x, y, z, center, radius, pretend, exact: false }, this.#gain(open, now && this.foeImmune), 0)
  }

  /** Önce rakibin, aday hâlâ öndeyse kendimin gördüğü patlama oranını hesaplayıp adayı yeni puanıyla sıraya geri koyar. */
  #refine (candidate) {
    const { kind, x, y, z, center, radius, pretend } = candidate
    const now = kind === 'blow'
    this.view.pretend(x, y, z, pretend, () => {
      if (candidate.gain === undefined) {
        const { feet, box } = now ? this.now : this.ahead
        candidate.gain = this.#gain(this.#rawOn(feet, box, center, radius), now && this.foeImmune)
        if (candidate.gain >= MIN_SCORE) this.#add(candidate, candidate.gain, 0)
      } else {
        candidate.exact = true
        const cost = this.#lossOf(this.me, this.mine, this.me.position, this.me.box, center, radius, now && this.iAmImmune)
        this.#add(candidate, candidate.gain, cost + (cost > 0 ? this.#throwCost(center) : 0))
      }
    })
  }

  /** Savurup havaya kaldırmak crystal'ın yolunu açar; vuruşun kendi hasarı azdır. */
  #melee () {
    const { entity, box } = this.foe
    if (distanceToBox(this.clicker.eye, box) >= ENTITY_RANGE) return
    this.candidates.push({ kind: 'melee', entity, box, exact: true, score: entity.onGround === false ? 1.5 : 2.5 })
  }

  #add (candidate, gain, cost) {
    candidate.kills = gain >= this.foeHealth && !this.foe.hasTotem
    candidate.score = this.#value(gain, cost) * 0.9 ** (CLICKS[candidate.kind] - 1)
    if (candidate.score >= MIN_SCORE) this.candidates.push(candidate)
  }

  /** En yüksek puanlı aday; eşitlikte önce bulunan. */
  #pop () {
    const { candidates } = this
    if (candidates.length === 0) return null
    let top = 0
    for (let i = 1; i < candidates.length; i++) {
      if (candidates[i].score > candidates[top].score) top = i
    }
    return candidates.splice(top, 1)[0]
  }

  /** Rakibin kaybı eksi kendi kaybım. Kendi totemini ancak izin varsa ve rakibi gerçekten öldürecekse harcar. */
  #value (gain, cost) {
    const lethal = gain >= this.foeHealth
    const kill = lethal && !this.foe.hasTotem
    const value = Math.min(gain, this.foeHealth) + (kill ? 10 : lethal ? 6 : 0)
    // canı azaldıkça kaybedeceği her can daha değerli
    if (cost === 0 || cost < this.myHealth - this.skill.reserve) return value - this.skill.selfWeight * cost * (1 + cost / this.myHealth)
    return this.trade && kill && gain > this.foeHealth + KILL_MARGIN ? value - this.skill.selfWeight * (this.myHealth + 12) : -Infinity
  }

  /** Rakibin kaybı, şimdiye dek hesabın ne kadar tuttuğuna göre. */
  #gain (raw, immune) {
    return this.fighters.loss(this.foe, this.his, raw, immune) * this.foe.trust
  }

  /** Patlama botu lava ya da uçuruma savurur mu. */
  #throwCost (center) {
    const { x, y, z } = this.me.position
    const length = Math.hypot(x - center.x, z - center.z) || 1
    for (let step = 1; step <= 4; step++) {
      const [cx, cz] = [x + (x - center.x) / length * step, z + (z - center.z) / length * step].map(Math.floor)
      for (let drop = 0; ; drop++) {
        const cy = Math.floor(y + 0.01) - drop
        if (this.view.has(cx, cy, cz, LAVA) || drop > 8) return FALL_COST
        if (!Number.isNaN(this.view.top(cx, cy, cz))) break
      }
    }
    return 0
  }

  #lossOf (fighter, defence, feet, box, center, radius, immune) {
    return this.fighters.loss(fighter, defence, this.#rawOn(feet, box, center, radius), immune)
  }

  #rawOn (feet, box, center, radius) {
    if (distanceSq(feet, center) > 4 * radius * radius) return 0
    return rawDamage(center, radius, feet, exposure(this.view, center, box))
  }

  /** Crystal'ın konacağı yerde herhangi bir varlık var mı. */
  #crowded (space) {
    return overlap(this.ahead.box, space) || this.bodies.some(({ box }) => overlap(box, space))
  }

  /** Bloğun yerinde yapıyı engelleyen biri var mı. */
  #occupied (space) {
    return overlap(this.ahead.box, space) || this.bodies.some(({ box, solid }) => solid && overlap(box, space))
  }

  /** Adayın şu an tıklanabilecek noktasını bulur; yoksa null. */
  #reach (candidate) {
    const { kind, score, kills, entity, box, x, y, z } = candidate
    if (entity) {
      const aim = this.clicker.body(entity, box)
      return aim && { kind, score, kills, entity, aim }
    }
    const click = this.#surface(kind, x, y, z)
    return click && { kind, score, kills, pos: { x, y, z }, click, aim: click.point }
  }

  #surface (kind, x, y, z) {
    if (kind === 'douse') return this.clicker.face(x, y + 1, z)
    // çimenin, ateşin yerine blok koymak için kendisine tıklanır
    if ((kind !== 'base' && kind !== 'anchor') || this.view.has(x, y, z, THIN)) return this.clicker.face(x, y, z)
    for (let side = 0; side < 6; side++) {
      const [dx, dy, dz] = FACES[side]
      if (!this.view.supports(x + dx, y + dy, z + dz)) continue
      const click = this.clicker.face(x + dx, y + dy, z + dz, face => face === (side ^ 1))
      if (click) return click
    }
    return null
  }
}

module.exports = { Tactics, crystalBox }
