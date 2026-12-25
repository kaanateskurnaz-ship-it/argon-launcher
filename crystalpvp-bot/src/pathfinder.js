'use strict'
const { WATER } = require('./blocks')

/** Zıplamadan çıkılan en yüksek basamak. */
const STEP = 0.6
const JUMP = 1.2
const BODY = 1.8
const EYE = 1.62
/** Tüy düşüşü 4 ile altı bloktan düşmek yarım kalp bile götürmez. */
const MAX_DROP = 6
const SOFT_DROP = 3
const MAX_STOPS = 400
/** Rakip bu kadar yakındaysa ve görünüyorsa yol biter. */
const CLOSE = 1.5
/** Altına blok koymak ve bir blok kazmak kaç blok yürümeye bedel. */
const BUILD_COST = 6
const DIG_COST = 10
const SIDES = [[1, 0], [-1, 0], [0, 1], [0, -1], [1, 1], [1, -1], [-1, 1], [-1, -1]]

/** Küçükten büyüğe sıra (ikili yığın). */
class Heap {
  constructor () {
    this.items = []
  }

  get size () {
    return this.items.length
  }

  push (item) {
    const { items } = this
    let i = items.push(item) - 1
    while (i > 0) {
      const parent = (i - 1) >> 1
      if (items[parent].rank <= item.rank) break
      items[i] = items[parent]
      i = parent
    }
    items[i] = item
  }

  pop () {
    const { items } = this
    const top = items[0]
    const last = items.pop()
    if (items.length === 0) return top
    let i = 0
    for (;;) {
      let child = 2 * i + 1
      if (child >= items.length) break
      if (child + 1 < items.length && items[child + 1].rank < items[child].rank) child++
      if (items[child].rank >= last.rank) break
      items[i] = items[child]
      i = child
    }
    items[i] = last
    return top
  }
}

/**
 * Rakibe kısa menzilli yol (A*): yürür, bir blok zıplar, düşer; çıkış yoksa altına blok koyup yükselir ya da
 * obsidyeni kazar. Durak: { x, feet, z, built, from, cost, left }; built, oraya zıplayıp alta blok koyarak çıkılır.
 */
class PathFinder {
  /** @param build altına blok koyabilir mi; @param dig obsidyen kazabilir mi */
  constructor (view, foe, { build, dig }) {
    this.view = view
    this.foe = foe
    this.canBuild = build
    this.canDig = dig
    /** Kalan uzaklık iki kat sayılır: yol en kısası olmayabilir ama çok daha az yere bakılarak bulunur. */
    this.open = new Heap()
    this.best = new Map()
  }

  /** Rakibin yanına, oraya varılamıyorsa ona en yakın yere giden duraklar; daha yakını yoksa boş dizi. */
  static find (view, from, foe, options) {
    return new PathFinder(view, foe, options).#search(from)
  }

  #search (from) {
    this.#add(Math.floor(from.x), from.y, Math.floor(from.z), false, null, 0)
    let end = this.open.items[0]
    for (let i = 0; i < MAX_STOPS && this.open.size; i++) {
      const stop = this.open.pop()
      if (stop.cost > this.best.get(key(stop.x, stop.feet, stop.z))) continue
      const arrived = stop.left <= CLOSE &&
        this.view.clear(stop.x + 0.5, stop.feet + EYE, stop.z + 0.5, this.foe.x, this.foe.y + 0.9, this.foe.z)
      if (arrived || stop.left < end.left) end = stop
      if (arrived) break
      for (const [dx, dz] of SIDES) {
        if (!this.#step(stop, dx, dz, false) && this.canDig && (dx === 0 || dz === 0)) this.#step(stop, dx, dz, true)
      }
      if (this.canBuild) this.#build(stop)
    }
    const path = []
    for (let stop = end; stop.from; stop = stop.from) path.unshift(stop)
    return path
  }

  /** @param dig yoldaki obsidyen kazılacak */
  #step (from, dx, dz, dig) {
    const x = from.x + dx
    const z = from.z + dz
    const feet = this.#landing(x, z, from.feet, dig)
    if (Number.isNaN(feet)) return false
    const high = Math.max(from.feet, feet)
    const digs = dig ? this.#digs(x, z, feet, high + BODY) : 0
    if (dig && digs < 1) return false
    const jump = feet > from.feet + STEP
    const drop = high - feet
    const cost = from.cost + Math.hypot(dx, dz) + (jump ? 0.8 : drop > SOFT_DROP ? 2 * drop : 0.2 * drop) + digs * DIG_COST
    if (this.#known(x, feet, z, cost)) return true
    if (!dig && !this.#free(x, z, feet, high + BODY)) return false
    if (jump && !this.#free(from.x, from.z, from.feet, high + BODY)) return false
    if (dx !== 0 && dz !== 0 && !(this.#free(x, from.z, high, high + BODY) && this.#free(from.x, z, high, high + BODY))) return false
    if (this.view.hazard(x, Math.floor(feet + 0.1), z)) return false
    this.#add(x, feet, z, false, from, cost)
    return true
  }

  #build (from) {
    const feet = from.feet + 1
    const cost = from.cost + BUILD_COST
    if (this.#known(from.x, feet, from.z, cost)) return
    if (!from.built && this.view.top(from.x, Math.floor(from.feet - 0.5), from.z) !== from.feet) return
    const digs = this.#digs(from.x, from.z, feet, feet + BODY)
    if (digs === 0 || (digs > 0 && this.canDig)) this.#add(from.x, feet, from.z, true, from, cost + digs * DIG_COST)
  }

  /** Oraya en az bu kadar kısa bir yol zaten bulundu mu. */
  #known (x, feet, z, cost) {
    return cost >= (this.best.get(key(x, feet, z)) ?? Infinity)
  }

  #add (x, feet, z, built, from, cost) {
    if (this.#known(x, feet, z, cost)) return
    // rakibe yukarıdan bakmak iyidir, altında kalmak değil
    const up = feet - this.foe.y
    const left = Math.hypot(x + 0.5 - this.foe.x, z + 0.5 - this.foe.z) + (up > 0 ? Math.max(up - 3, 0) : -0.5 * up)
    this.best.set(key(x, feet, z), cost)
    this.open.push({ x, feet, z, built, from, cost, left, rank: cost + 2 * left })
  }

  /** Yandaki sütuna geçince ayağın basacağı yükseklik; duvar ya da uçurumsa NaN. */
  #landing (x, z, from, dig) {
    const lowest = Math.floor(from + 0.01) - MAX_DROP - 1
    for (let y = Math.floor(from + JUMP); y >= lowest; y--) {
      const top = this.view.top(x, y, z)
      if (!Number.isNaN(top) && !(dig && y >= from - 0.01 && diggable(this.view, x, y, z))) return top > from + JUMP ? NaN : top
      if (y < from && this.view.has(x, y, z, WATER)) return y
    }
    return NaN
  }

  /** Bu aralığı boşaltmak için kazılacak blok sayısı; kazılamayan bir şey varsa -1. */
  #digs (x, z, low, high) {
    let count = 0
    for (let y = Math.floor(low + 0.01); y < high; y++) {
      if (Number.isNaN(this.view.top(x, y, z))) continue
      if (!diggable(this.view, x, y, z)) return -1
      count++
    }
    return count
  }

  /** Sütun bu aralıkta boş mu; alttaki bloğun (çit gibi) taşan üstü de sayılır. */
  #free (x, z, low, high) {
    for (let y = Math.floor(low + 0.01) - 1; y < high; y++) {
      if (this.view.top(x, y, z) > low + 0.01) return false
    }
    return true
  }
}

const key = (x, feet, z) => `${x},${Math.floor(feet + 0.01)},${z}`

/** Patlamanın kıramadığı, dövüşten geriye kalan engel mi. */
function diggable (view, x, y, z) {
  const state = view.state(x, y, z)
  return state === view.table.obsidian || view.table.charge[state] >= 0
}

module.exports = { PathFinder, diggable, STEP, JUMP }
