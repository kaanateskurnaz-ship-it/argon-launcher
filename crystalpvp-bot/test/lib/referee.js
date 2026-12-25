'use strict'

/**
 * Hakem: botun sunucuya yolladığı paketleri izler, insanın yapamayacağı her tıkı yazar.
 * Karar botun kendi sözüne değil, giden bakış/konum paketlerine ve istemcinin gördüğü dünyaya bakar.
 */

const ENTITY_RANGE = 3.0
const BLOCK_RANGE = 4.5
// float32 bakış ve 0,15 derecelik fare adımı yüzünden oluşan pay
const SLACK = 0.03
const LOOK_SLACK = 0.6
const EAT_TICKS = 32

/** En hızlı izinli değerler: iki tık arası tick, tick başına dönüş (derece), yabancı crystal'e tepki (tick). */
const LIMITS = {
  kolay: { clickTicks: 8, turn: 14, aimError: 4, reaction: 10 },
  orta: { clickTicks: 4, turn: 28, aimError: 2, reaction: 6 },
  zor: { clickTicks: 2, turn: 60, aimError: 0.8, reaction: 3 },
  usta: { clickTicks: 1, turn: 180, aimError: 0, reaction: 1 }
}

const RULES = { range: 'menzil', sight: 'görüş', look: 'bakış', rate: 'tık aralığı', turn: 'dönüş', reaction: 'tepki', eating: 'yemek' }
const FACES = [[0, -1, 0], [0, 1, 0], [0, 0, -1], [0, 0, 1], [-1, 0, 0], [1, 0, 0]]
const FACE_NAMES = ['alt', 'üst', 'kuzey', 'güney', 'batı', 'doğu']
const NO_OUTLINE = new Set(['air', 'cave_air', 'void_air', 'water', 'lava', 'bubble_column', 'light', 'structure_void'])
const EDIBLE = /golden_apple$|^cooked_|^bread$|_stew$|^golden_carrot$|^potion$/
// CAN_BE_PICKED olmayan varlıklar nişangâhı kesmez
const NOT_PICKABLE = /^(item|experience_orb|arrow|spectral_arrow|trident|ender_pearl|snowball|egg|experience_bottle|.*potion|firework_rocket|eye_of_ender|area_effect_cloud|lightning_bolt|marker|.*_display|fishing_bobber|llama_spit|evoker_fangs)$/

const DEG = Math.PI / 180

function direction (yaw, pitch) {
  const y = yaw * DEG
  const p = pitch * DEG
  return [-Math.sin(y) * Math.cos(p), -Math.sin(p), Math.cos(y) * Math.cos(p)]
}

const lookOf = entity => ({ yaw: 180 - entity.yaw / DEG, pitch: -entity.pitch / DEG })
const wrap = angle => ((angle + 180) % 360 + 360) % 360 - 180
const angleBetween = (a, b) => Math.hypot(wrap(a.yaw - b.yaw), a.pitch - b.pitch)

/** Işının kutuya girdiği uzaklık ve yüz; değmiyorsa null. Göz kutunun içindeyse uzaklık 0. */
function rayBox (from, dir, box) {
  let near = 0
  let far = Infinity
  let face = -1
  for (let axis = 0; axis < 3; axis++) {
    const min = box[axis]
    const max = box[axis + 3]
    if (Math.abs(dir[axis]) < 1e-12) {
      if (from[axis] < min || from[axis] > max) return null
      continue
    }
    let enter = (min - from[axis]) / dir[axis]
    let exit = (max - from[axis]) / dir[axis]
    if (enter > exit) [enter, exit] = [exit, enter]
    if (enter > near) {
      near = enter
      face = [[4, 5], [0, 1], [2, 3]][axis][dir[axis] > 0 ? 0 : 1]
    }
    far = Math.min(far, exit)
    if (near > far) return null
  }
  return { distance: near, face }
}

const grow = (box, by) => [box[0] - by, box[1] - by, box[2] - by, box[3] + by, box[4] + by, box[5] + by]

/** Nişangâhın gördüğü şekil. Çarpışması olmayanlardan yalnız anchor'ın bıraktığı ateş önemli. */
function outline (block) {
  if (!block || NO_OUTLINE.has(block.name)) return []
  if (/^(soul_)?fire$/.test(block.name)) return [[0, 0, 0, 1, 1 / 16, 1]]
  return block.shapes ?? []
}

/** Işının geçtiği ilk blok. */
function firstBlock (bot, from, dir, limit) {
  const cell = from.map(Math.floor)
  const step = dir.map(Math.sign)
  const next = dir.map((d, i) => d === 0 ? Infinity : ((d > 0 ? cell[i] + 1 : cell[i]) - from[i]) / d)
  const delta = dir.map(d => d === 0 ? Infinity : Math.abs(1 / d))
  const Vec3 = bot.entity.position.constructor
  for (let travelled = 0; travelled <= limit;) {
    const block = bot.blockAt(new Vec3(...cell), false)
    let best = null
    for (const shape of outline(block)) {
      const hit = rayBox(from, dir, shape.map((v, i) => v + cell[i % 3]))
      if (hit && hit.distance <= limit && (!best || hit.distance < best.distance)) best = hit
    }
    if (best) return { ...best, block, cell: [...cell] }
    const axis = next.indexOf(Math.min(...next))
    travelled = next[axis]
    cell[axis] += step[axis]
    next[axis] += delta[axis]
  }
  return null
}

function boxOf (entity) {
  const { x, y, z } = entity.position
  const crystal = entity.name === 'end_crystal'
  const half = (crystal ? 2 : entity.width ?? 0.6) / 2
  const height = crystal ? 2 : entity.height ?? 1.8
  return [x - half, y, z - half, x + half, y + height, z + half]
}

function pickable (bot, entity) {
  if (entity === bot.entity || !entity.position || NOT_PICKABLE.test(entity.name ?? '')) return false
  return !(entity.type === 'player' && bot.players[entity.username]?.gamemode === 3)
}

function firstEntity (bot, from, dir, limit, except) {
  let best = null
  for (const entity of Object.values(bot.entities)) {
    if (entity.id === except || !pickable(bot, entity)) continue
    const hit = rayBox(from, dir, grow(boxOf(entity), -SLACK))
    if (hit && hit.distance <= limit && (!best || hit.distance < best.distance)) best = { ...hit, entity }
  }
  return best
}

const nameOf = entity => entity.username ?? entity.name ?? `varlık ${entity.id}`
const num = value => value.toFixed(2).replace('.', ',')

/** Varlığa tık bu göz ve bakışla olur muydu. Sonuç: null (olur) ya da { rule, text }. */
function checkEntity (bot, entity, eye, look) {
  const dir = direction(look.yaw, look.pitch)
  const hit = rayBox(eye, dir, grow(boxOf(entity), SLACK))
  if (!hit) return { rule: 'look', text: `${nameOf(entity)}: bakış ona değmiyor` }
  const wall = firstBlock(bot, eye, dir, hit.distance - SLACK)
  if (wall) return { rule: 'sight', text: `${nameOf(entity)}: arada ${wall.block.name} var` }
  const other = firstEntity(bot, eye, dir, hit.distance - SLACK, entity.id)
  if (other) return { rule: 'sight', text: `${nameOf(entity)}: önünde ${nameOf(other.entity)} var` }
  if (hit.distance > ENTITY_RANGE + SLACK) return { rule: 'range', text: `${nameOf(entity)}: ${num(hit.distance)} blok uzakta` }
  return null
}

function checkBlock (bot, { x, y, z }, face, eye, look) {
  const dir = direction(look.yaw, look.pitch)
  const hit = firstBlock(bot, eye, dir, 8)
  const target = bot.blockAt(new bot.entity.position.constructor(x, y, z), false)
  const name = target?.name ?? '?'
  const same = hit && hit.cell[0] === x && hit.cell[1] === y && hit.cell[2] === z
  if (!same) {
    const touches = outline(target).some(s => rayBox(eye, dir, grow(s.map((v, i) => v + [x, y, z][i % 3]), SLACK)))
    if (!touches) return { rule: 'look', text: `${name}: bakış ona değmiyor` }
    // kenarı sıyıran ışında ilk blok yuvarlamaya kalır
    const graze = hit && Math.abs(hit.distance - faceDistance(eye, dir, [x, y, z], face)) < SLACK
    if (!graze) return { rule: 'sight', text: `${name}: önünde ${hit?.block.name ?? '?'} var` }
  }
  const distance = faceDistance(eye, dir, [x, y, z], face)
  if (same && hit.face !== face && !(Math.abs(distance - hit.distance) < SLACK)) {
    return { rule: 'look', text: `${name}: ${FACE_NAMES[face]} yüz tıklandı, bakış ${FACE_NAMES[hit.face] ?? 'iç'} yüzde` }
  }
  const reach = same ? hit.distance : distance
  const blocker = firstEntity(bot, eye, dir, reach - SLACK)
  if (blocker) return { rule: 'sight', text: `${name}: önünde ${nameOf(blocker.entity)} var` }
  if (reach > BLOCK_RANGE + SLACK) return { rule: 'range', text: `${name}: ${num(reach)} blok uzakta` }
  return null
}

/** Işının, bloğun verilen yüz düzlemine uzaklığı (tam küp için). */
function faceDistance (from, dir, cell, face) {
  const axis = FACES[face].findIndex(v => v !== 0)
  const plane = cell[axis] + (FACES[face][axis] > 0 ? 1 : 0)
  return dir[axis] === 0 ? Infinity : (plane - from[axis]) / dir[axis]
}

class Referee {
  constructor (skill = 'orta') {
    this.setSkill(skill)
    this.violations = []
    this.counts = { attack: 0, place: 0, use: 0, dig: 0 }
    /** Oyuncu adı → ona kaç kez vurdu. */
    this.hits = {}
    /** Yalnız henüz gönderilmemiş konumla tutan tıklar: vanilla'da olmaz ama tek başına hile değil. */
    this.unsentReach = 0
    this.maxTurn = 0
    this.minGap = Infinity
    /** Tık atmadan ve 1 bloktan fazla kımıldamadan geçen en uzun süre (tick). */
    this.longestIdle = 0
    this.idleFrom = { tick: 0 }
    this.tick = 0
  }

  /** Buraya kadarki ölçümleri siler; açılış ve bekleme dövüşe yazılmasın. */
  reset () {
    this.violations = []
    this.unsentReach = this.maxTurn = this.longestIdle = 0
    this.minGap = Infinity
    this.idleFrom = { tick: this.tick }
  }

  setSkill (skill) {
    if (!LIMITS[skill]) throw new Error(`Hakem bu seviyeyi bilmiyor: ${skill}`)
    this.limits = LIMITS[skill]
  }

  get clicks () {
    const { attack, place, use, dig } = this.counts
    return attack + place + use + dig
  }

  /** Bir Mineflayer botunu izlemeye başlar; yeniden bağlanınca yeni botla tekrar çağrılır. */
  watch (bot) {
    if (this.bot === bot) return this
    this.bot = bot
    // oyuna girmiş botta başlangıç bugünkü bakış; girişte ilk bakışı sunucu verir
    const spawned = bot._client.state === 'play' && bot.entity?.position
    this.sent = spawned ? { ...at(bot.entity.position), ...lookOf(bot.entity) } : null
    this.sneaking = false
    this.freeLook = !spawned
    this.turned = 0
    this.lastClick = null
    this.pending = []
    this.placed = []
    this.crystals = new Map()
    this.eating = null

    const client = bot._client
    const write = client.write
    client.write = (name, params) => {
      if (this.bot === bot && client.state === 'play') this.#onSend(name, params)
      return write.call(client, name, params)
    }
    client.on('spawn_entity', packet => this.#onSpawn(packet))
    client.on('player_rotation', () => { this.freeLook = true })
    client.on('entity_status', packet => {
      if (packet.entityStatus === 9 && packet.entityId === bot.entity?.id) this.eating = null
    })
    return this
  }

  #onSend (name, params) {
    switch (name) {
      case 'teleport_confirm':
        this.freeLook = true
        return
      case 'position':
        this.sent = { ...this.sent, x: params.x, y: params.y, z: params.z }
        return
      case 'position_look':
        this.#onLook(params)
        this.sent = { x: params.x, y: params.y, z: params.z, yaw: params.yaw, pitch: params.pitch }
        return
      case 'look':
        this.#onLook(params)
        this.sent = { ...this.sent, yaw: params.yaw, pitch: params.pitch }
        return
      case 'player_input':
        this.sneaking = Boolean(params.inputs?.shift)
        return
      case 'held_item_slot':
        this.eating = null
        return
      case 'tick_end':
        this.#endTick()
        return
      case 'attack':
      case 'use_entity':
        this.counts[name === 'attack' ? 'attack' : 'use']++
        this.#onEntityClick(name === 'attack' ? 'vurma' : 'sağ tık', params.entityId ?? params.target)
        return
      case 'block_place':
        this.counts.place++
        this.#click('koyma', (eye, look) => checkBlock(this.bot, params.location, params.direction, eye, look))
        if (this.#held(params.hand)?.name === 'end_crystal') this.placed.push({ ...at(params.location), tick: this.tick })
        return
      case 'use_item':
        this.#onUse(params)
        return
      case 'block_dig':
        this.#onDig(params)
    }
  }

  #held (hand) {
    return hand === 1 || hand === 'off_hand' ? this.bot.inventory?.slots[45] : this.bot.heldItem
  }

  #onLook ({ yaw, pitch }) {
    if (this.freeLook || this.sent?.yaw === undefined) {
      this.freeLook = false
      return
    }
    this.turned += angleBetween({ yaw, pitch }, this.sent)
  }

  #endTick () {
    const { turn, aimError } = this.limits
    const most = turn + 3.5 * aimError + 1
    if (this.turned > most) this.#report('turn', `bir tick'te ${num(this.turned)} derece döndü (en çok ${num(most)})`)
    this.maxTurn = Math.max(this.maxTurn, this.turned)
    this.turned = 0
    for (const { label, look } of this.pending) {
      const off = angleBetween(look, this.sent)
      if (off > LOOK_SLACK) this.#report('look', `${label}: tıktaki bakış sunucuya gitmedi (${num(off)} derece fark)`)
    }
    this.pending = []
    this.tick++
    this.#trackIdle()
    this.placed = this.placed.filter(p => this.tick - p.tick < 40)
  }

  #trackIdle () {
    const { idleFrom, sent } = this
    // yemek yerken yerinde durmak donma değildir
    const busy = this.eating !== null && this.tick - this.eating < EAT_TICKS
    const moved = busy || !sent || idleFrom.x === undefined || Math.hypot(sent.x - idleFrom.x, sent.y - idleFrom.y, sent.z - idleFrom.z) > 1
    if (moved || this.clicks !== idleFrom.clicks) this.idleFrom = { tick: this.tick, clicks: this.clicks, ...(sent && at(sent)) }
    else this.longestIdle = Math.max(this.longestIdle, this.tick - idleFrom.tick)
  }

  #onSpawn (packet) {
    const entity = this.bot.entities[packet.entityId]
    const name = entity?.name ?? this.bot.registry.entities[packet.type]?.name
    if (name !== 'end_crystal') return
    const own = this.placed.some(p => Math.abs(p.x + 0.5 - packet.x) < 0.1 && Math.abs(p.y + 1 - packet.y) < 0.1 && Math.abs(p.z + 0.5 - packet.z) < 0.1)
    this.crystals.set(packet.entityId, { tick: this.tick, own, hit: false })
  }

  #onEntityClick (kind, id) {
    const entity = this.bot.entities[id]
    if (!entity) {
      this.#pace(kind)
      this.#report('look', `${kind}: artık olmayan varlığa (${id})`)
      return
    }
    if (kind === 'vurma' && entity.username) this.hits[entity.username] = (this.hits[entity.username] ?? 0) + 1
    this.#click(`${kind} ${nameOf(entity)}`, (eye, look) => checkEntity(this.bot, entity, eye, look))
    const crystal = this.crystals.get(id)
    if (kind === 'vurma' && crystal && !crystal.hit) {
      crystal.hit = true
      const age = this.tick - crystal.tick
      // sayım farkı için 1 tick pay
      if (!crystal.own && age < this.limits.reaction - 1) {
        this.#report('reaction', `yabancı crystal'e ${age} tick'te vurdu (en erken ${this.limits.reaction})`)
      }
    }
  }

  #onUse (params) {
    this.counts.use++
    this.#pace('kullanma')
    const look = { yaw: params.rotation.x, pitch: params.rotation.y }
    if (this.sent && angleBetween(look, this.sent) > LOOK_SLACK) this.pending.push({ label: 'kullanma', look })
    const item = this.#held(params.hand)
    if (item && EDIBLE.test(item.name)) this.eating = this.tick
  }

  #onDig ({ status, location, face }) {
    if (status === 5) this.eating = null
    if (status !== 0) return
    this.counts.dig++
    this.#click('kazma', (eye, look) => checkBlock(this.bot, location, face, eye, look), true)
  }

  /** Vanilla'nın kullandığı (giden konum, tıktaki bakış) önce; ardından Mineflayer'ın bir tick kayık halleri. */
  #click (kind, check, dig = false) {
    this.#pace(kind, dig)
    const { entity } = this.bot
    const now = lookOf(entity)
    const sentLook = this.sent?.yaw === undefined ? now : this.sent
    const own = entity.position
    const sentAt = this.sent?.x === undefined ? own : this.sent
    let worst = null
    for (const [from, late] of [[sentAt, false], [own, true]]) {
      for (const height of this.sneaking ? [1.27, 1.62] : [1.62]) {
        for (const look of [now, sentLook]) {
          const problem = check([from.x, from.y + height, from.z], look)
          if (!problem) {
            if (late) this.unsentReach++
            if (look === now && angleBetween(now, sentLook) > LOOK_SLACK) this.pending.push({ label: kind, look: { ...now } })
            return
          }
          // en az eksiği olan açıklama yazılsın: menzil > görüş > bakış
          const order = ['look', 'sight', 'range']
          if (!worst || order.indexOf(problem.rule) > order.indexOf(worst.rule)) worst = problem
        }
      }
    }
    this.#report(worst.rule, `${kind}: ${worst.text}`)
  }

  #pace (kind, dig = false) {
    if (this.eating !== null && this.tick - this.eating < EAT_TICKS) this.#report('eating', `yerken ${kind}`)
    if (this.lastClick) {
      const gap = this.tick - this.lastClick.tick
      // basılı tutulan sol tuş sıradaki bloğa 5 tick'te geçer, yeni tık sayılmaz
      const least = dig && this.lastClick.dig ? Math.min(5, this.limits.clickTicks) : this.limits.clickTicks
      this.minGap = Math.min(this.minGap, gap)
      if (gap < least) this.#report('rate', `${this.lastClick.kind} → ${kind}: ${gap} tick arayla (en az ${least})`)
    }
    this.lastClick = { tick: this.tick, dig, kind }
  }

  #report (rule, text) {
    this.violations.push({ rule, tick: this.tick, text })
  }

  /** Kısa özet: "120 tık, 2 ihlal: menzil 1, dönüş 1 | ilk örnek" */
  summary () {
    const head = `${this.clicks} tık`
    if (!this.violations.length) return `${head}, ihlal yok`
    const byRule = Object.groupBy(this.violations, v => v.rule)
    const parts = Object.entries(byRule).sort((a, b) => b[1].length - a[1].length)
      .map(([rule, list]) => `${RULES[rule]} ${list.length} (örn. tick ${list[0].tick}: ${list[0].text})`)
    return `${head}, ${this.violations.length} ihlal: ${parts.join('; ')}`
  }
}

const at = ({ x, y, z }) => ({ x, y, z })

module.exports = { Referee, LIMITS, direction, rayBox }
