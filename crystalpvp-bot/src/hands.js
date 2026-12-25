'use strict'

const OFF_HAND = 45
const HOTBAR = 36
const BAG = 9
/** Sol eli işaret eden takas tuşu (F). */
const OFF_HAND_KEY = 40
/** Vuruşun tam sayıldığı (%90) doluluk, tick; kılıç 12,5 tick'te dolar. Yumruk ve ötekiler 5. */
const CHARGES = [['_sword', 11], ['_axe', 18], ['_pickaxe', 15], ['_shovel', 18], ['trident', 16]]
const FIST_CHARGE = 5
const EAT_TICKS = 32

const TIERS = ['wooden', 'golden', 'stone', 'copper', 'iron', 'diamond', 'netherite']
const tier = item => TIERS.findIndex(t => item.name.startsWith(t))
const levels = item => (item.enchants?.enchantments ?? []).reduce((sum, e) => sum + e.level, 0)
/** Aletin ve zırhın iyiliği: büyülü elmas, büyüsüz netherite'ten iyidir. */
const quality = item => tier(item) * 3 + levels(item)
const best = (items, suffix) => items.filter(i => i.name.endsWith(suffix)).sort((a, b) => quality(b) - quality(a))

/** Hızlı çubukta bulunması gerekenler ve kitteki yerleri; önemli olan önce yerleşir. */
const ROLES = {
  weapon: { slot: 0, find: items => [...best(items, '_sword'), ...best(items, '_axe')] },
  crystal: { slot: 1, find: named('end_crystal') },
  obsidian: { slot: 2, find: named('obsidian') },
  anchor: { slot: 3, find: named('respawn_anchor') },
  glowstone: { slot: 4, find: named('glowstone') },
  apple: { slot: 5, find: named('golden_apple', 'enchanted_golden_apple') },
  pearl: { slot: 6, find: named('ender_pearl') },
  pickaxe: { slot: 8, find: items => best(items, '_pickaxe').filter(i => tier(i) >= TIERS.indexOf('diamond')) }
}
const ARMOR = { 5: ['_helmet', 'turtle_helmet'], 6: ['_chestplate'], 7: ['_leggings'], 8: ['_boots'] }

function named (...names) {
  return items => items.filter(i => names.includes(i.name)).sort((a, b) => b.count - a.count)
}

/**
 * Envanter işleri: slot seçme, totem yenileme, hızlı çubuğu ve zırhı düzenleme. Her iş tek paketlik takastır ve
 * sonucu beklenmeden yerel çantaya işlenir; sunucu gerçek hali zaten geri yollar.
 */
class Hands {
  constructor (bot, features) {
    this.bot = bot
    this.features = features
    this.stateId = 0
    this.totemTimer = -1
    this.swapTimer = 0
    this.charge = 0
    this.eating = 0
    this.cooldowns = new Map()
    const client = bot._client
    client.on('window_items', p => { if (p.windowId === 0) this.stateId = p.stateId })
    client.on('set_slot', p => { if (p.windowId === 0) this.stateId = p.stateId })
    client.on('set_cooldown', p => this.cooldowns.set(p.cooldownGroup.replace('minecraft:', ''), p.cooldownTicks))
  }

  get #slots () {
    return this.bot.inventory.slots
  }

  get held () {
    return this.#slots[HOTBAR + this.bot.quickBarSlot]
  }

  get hasTotemInOffHand () {
    return this.#slots[OFF_HAND]?.name === 'totem_of_undying'
  }

  /** Ölümcül hasar şu an totemle karşılanır mı. */
  get protected () {
    return this.hasTotemInOffHand || this.held?.name === 'totem_of_undying'
  }

  /** Sol eldeki dahil kalan totem. */
  get totems () {
    return this.#slots.slice(BAG).filter(item => item?.name === 'totem_of_undying').length
  }

  /** Eldekinin vuruşu tam güçte mi. Silahı varken başka şeyle vurmaz. */
  get armed () {
    const name = this.held?.name ?? ''
    const [, ticks] = CHARGES.find(([suffix]) => name.endsWith(suffix)) ?? ['', FIST_CHARGE]
    return this.charge >= ticks && (/_(sword|axe)$/.test(name) || !this.has('weapon'))
  }

  /** @param pace iki çanta işi arasındaki tick */
  tick (skill, pace) {
    this.charge++
    for (const [group, left] of this.cooldowns) {
      if (left <= 1) this.cooldowns.delete(group)
      else this.cooldowns.set(group, left - 1)
    }
    // yemeğin bittiğini sunucu haber verir; haber gelmezse kilitlenme
    if (this.eating > 0 && ++this.eating > EAT_TICKS * 2) this.eating = 0
    if (this.swapTimer > 0) this.swapTimer--
    // açık kalan sandık penceresi çanta tıklarını da yürümeyi de engeller
    if (this.bot.currentWindow) {
      this.bot.closeWindow(this.bot.currentWindow)
      return
    }
    if (this.features.totem && this.#tickTotem(skill)) return
    if (this.swapTimer > 0) return
    if ((this.features.hotbar && this.#arrange()) || (this.features.armor && this.#dress())) this.swapTimer = pace
  }

  #tickTotem ({ totemDelay }) {
    const slot = this.hasTotemInOffHand ? -1 : this.#findTotem()
    if (slot < 0) {
      this.totemTimer = -1
      return false
    }
    if (this.totemTimer < 0) {
      this.totemTimer = totemDelay + Math.floor(Math.random() * (1 + totemDelay / 3))
      return false
    }
    if (--this.totemTimer > 0) return false
    this.totemTimer = -1
    this.#swap(slot, OFF_HAND_KEY)
    return true
  }

  /** Önce çantadaki, yoksa hızlı çubuktaki totem. */
  #findTotem () {
    const totems = this.#items().filter(i => i.name === 'totem_of_undying')
    return (totems.find(i => i.slot < HOTBAR) ?? totems[0])?.slot ?? -1
  }

  #items () {
    return this.#slots.slice(BAG, OFF_HAND).filter(Boolean)
  }

  #hotbar () {
    return this.#slots.slice(HOTBAR, OFF_HAND)
  }

  /** Hızlı çubukta eksik olan ya da çantada iyisi bulunan ilk eşyayı getirir; bir şey yaptıysa true. */
  #arrange () {
    const hotbar = this.#hotbar()
    const present = hotbar.filter(Boolean)
    const items = this.#items()
    const used = new Set(Object.values(ROLES).map(({ find }) => (find(present)[0]?.slot ?? NaN) - HOTBAR))
    for (const { slot, find } of Object.values(ROLES)) {
      const current = find(present)[0]
      const item = find(items)[0]
      if (!item || (current && (tier(current) < 0 || quality(item) <= quality(current)))) continue
      const places = current ? [current.slot - HOTBAR] : [slot, ...hotbar.keys()].filter(i => !used.has(i))
      const place = places.find(i => !hotbar[i]) ?? places[0]
      if (place === undefined) return false
      this.#swap(item.slot, place)
      return true
    }
    return false
  }

  /** Boş zırh yuvasını doldurur, kötü zırhı iyisiyle değiştirir; bir şey yaptıysa true. */
  #dress () {
    for (const [place, suffixes] of Object.entries(ARMOR)) {
      const worn = this.#slots[place]
      if (worn && !suffixes.some(s => worn.name.endsWith(s))) continue
      const spare = this.#items().filter(i => suffixes.some(s => i.name.endsWith(s))).sort((a, b) => quality(b) - quality(a))[0]
      if (!spare || (worn && quality(spare) <= quality(worn))) continue
      if (!worn) this.#click(spare.slot, 0, 1, () => this.#exchange(spare.slot, Number(place)))
      else if (spare.slot >= HOTBAR) this.#swap(Number(place), spare.slot - HOTBAR)
      else this.#swap(spare.slot, ROLES.pearl.slot)
      return true
    }
    return false
  }

  /** Fare yuvanın üstündeyken hızlı çubuk (0-8) ya da sol el (40) tuşuna basar. */
  #swap (slot, key) {
    const other = key === OFF_HAND_KEY ? OFF_HAND : HOTBAR + key
    if (slot !== other) this.#click(slot, key, 2, () => this.#exchange(slot, other))
  }

  #exchange (a, b) {
    const { inventory } = this.bot
    const first = inventory.slots[a]
    const second = inventory.slots[b]
    inventory.updateSlot(a, second)
    inventory.updateSlot(b, first)
    if (a === HOTBAR + this.bot.quickBarSlot || b === HOTBAR + this.bot.quickBarSlot) this.charge = 0
  }

  #click (slot, mouseButton, mode, apply) {
    this.bot._client.write('window_click', { windowId: 0, stateId: this.stateId, slot, mouseButton, mode, changedSlots: [], cursorItem: undefined })
    apply()
  }

  /** Hızlı çubukta bu işe yarayan eşyanın yeri; yoksa -1. */
  #slotOf (role) {
    const item = ROLES[role].find(this.#hotbar().filter(Boolean))[0]
    return item ? item.slot - HOTBAR : -1
  }

  has (role) {
    return this.#slotOf(role) >= 0
  }

  /** Eşyayı eline alır; hızlı çubukta yoksa false. */
  hold (role) {
    if (this.held && ROLES[role].find([this.held]).length) return true
    const slot = this.#slotOf(role)
    if (slot < 0) return false
    this.select(slot)
    return true
  }

  select (slot) {
    if (slot === this.bot.quickBarSlot) return
    this.bot.setQuickBarSlot(slot)
    this.charge = 0
  }

  /** Dolu anchor'ı patlatırken elde glowstone olmamalı: olursa doldurur. */
  holdForBlast () {
    if (this.held?.name !== 'glowstone') return true
    if (this.hold('weapon')) return true
    const slot = this.#hotbar().findIndex(i => i?.name !== 'glowstone')
    if (slot >= 0) this.select(slot)
    return slot >= 0
  }

  /** Elini salladı: vuruş gücü yeniden dolmaya başlar. */
  swung () {
    this.charge = 0
  }

  /** Eldeki yığından bir tane harcandı; sunucunun haberi gelene dek yerelde de düşülür. */
  spend () {
    const { held } = this
    if (!held) return
    if (held.count > 1) held.count--
    else this.bot.inventory.updateSlot(held.slot, null)
  }

  /** Yarım kalan yemeği bırakır (tuşu bırakmak tık sayılmaz). */
  stopEating () {
    this.bot._client.write('block_dig', { status: 5, location: { x: 0, y: 0, z: 0 }, face: 0, sequence: 0 })
    this.eating = 0
  }

  ready (name) {
    return !this.cooldowns.has(name)
  }
}

module.exports = { Hands, EAT_TICKS }
