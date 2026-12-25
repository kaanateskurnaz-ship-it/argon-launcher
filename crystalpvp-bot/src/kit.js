'use strict'

const TOOL = 'unbreaking:3,mending:1'
const PROTECTION = `protection:4,${TOOL}`
/** /item'ın yuva adı → eşya. Hızlı çubuğun sırası botun da beklediği sıradır. */
const EQUIPMENT = {
  'armor.head': `netherite_helmet[enchantments={${PROTECTION}}]`,
  'armor.chest': `netherite_chestplate[enchantments={${PROTECTION}}]`,
  // patlama savurması %60 azalır, korumaların toplamı da tavana (20) ulaşır
  'armor.legs': `netherite_leggings[enchantments={blast_protection:4,${TOOL}}]`,
  'armor.feet': `netherite_boots[enchantments={${PROTECTION},feather_falling:4}]`,
  'hotbar.0': `netherite_sword[enchantments={sharpness:5,${TOOL}}]`,
  'hotbar.1': 'end_crystal 64',
  'hotbar.2': 'obsidian 64',
  'hotbar.3': 'respawn_anchor 64',
  'hotbar.4': 'glowstone 64',
  'hotbar.5': 'golden_apple 64',
  'hotbar.6': 'ender_pearl 16',
  'hotbar.8': `netherite_pickaxe[enchantments={efficiency:5,${TOOL}}]`
}
const SPARES = ['end_crystal 64', 'end_crystal 64', 'obsidian 64', 'ender_pearl 16', 'golden_apple 64']
const BAG_SIZE = 27

/**
 * Oyuncuya Crystal PvP kitini veren komutlar (başında / yok). Can, açlık ve iksirler de sıfırlanır.
 * @param totems sol eldeki dahil totem sayısı
 */
function kitCommands (name, { totems = 10 } = {}) {
  const slots = { ...EQUIPMENT }
  const bag = SPARES.slice(0, Math.max(BAG_SIZE + 2 - totems, 0))
  const totemSlots = ['weapon.offhand', 'hotbar.7', ...Array.from({ length: BAG_SIZE - bag.length }, (_, i) => `inventory.${bag.length + i}`)]
  bag.forEach((item, i) => { slots[`inventory.${i}`] = item })
  totemSlots.slice(0, totems).forEach(slot => { slots[slot] = 'totem_of_undying' })
  return [
    ...Object.entries(slots).map(([slot, item]) => `item replace entity ${name} ${slot} with ${item}`),
    `effect clear ${name}`,
    `effect give ${name} instant_health 1 10 true`,
    `effect give ${name} saturation 1 20 true`
  ]
}

module.exports = { kitCommands }
