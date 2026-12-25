'use strict'
// AĞIRLIK 7
const { describe, after } = require('node:test')
const assert = require('node:assert/strict')
const { closeSession, sleep, until } = require('./lib/session')
const { scenario } = require('./lib/scene')
const { armorKit, replace, ARMOR, HOTBAR } = require('./lib/players')

after(closeSession)

const items = [...HOTBAR.map(([, item]) => item), ...ARMOR.map(([, item]) => item), 'totem_of_undying', 'totem_of_undying', 'totem_of_undying']
const junk = ['dirt 64', 'cobblestone 64', 'stick 64', 'oak_planks 64', 'feather 64', 'bone 64', 'string 64', 'paper 64', 'arrow 64']
const HOTBAR_SLOTS = Array.from({ length: 9 }, (_, i) => `hotbar.${i}`)
const INNER_SLOTS = Array.from({ length: 27 }, (_, i) => `inventory.${i}`)

/** Sıcak çubuk çöple dolu; kit (zırh dahil) iç gözlerde dağınık, sol elde kalkan var. */
const mixed = name => replace(name, [
  ['weapon.offhand', 'shield'],
  ...HOTBAR_SLOTS.map((slot, i) => [slot, junk[i]]),
  ...items.map((item, i) => [`inventory.${(i * 7 + 3) % 27}`, item])
])
/** Tek boş göz yok. */
const packed = name => [...mixed(name), ...replace(name, INNER_SLOTS.filter((_, slot) => !items.some((_, i) => (i * 7 + 3) % 27 === slot)).map((slot, i) => [slot, junk[i % 9]]))]

async function usesKit ({ cmd, crystal, dummy, names }) {
  crystal.fight(names.dummy)
  const worn = async () => {
    const text = await cmd(`data get entity ${names.bot} equipment`)
    return ['netherite_helmet', 'netherite_chestplate', 'netherite_leggings', 'netherite_boots', 'totem_of_undying'].filter(item => !text.includes(item))
  }
  let missing
  await until(async () => (missing = await worn()).length === 0, 20_000, () => `takılmadı: ${missing.join(', ')}`)
  await until(() => crystal.stats.crystalsBroken > 0 && dummy.damage > 0, 20_000, 'iç gözlerdeki crystal ile dövüşmedi')
}

describe('çanta', { concurrency: true }, () => {
  scenario('karışık çantayı düzenler, zırhını giyer, dövüşür', { kit: mixed, dummyTotems: 20 }, usesKit)

  // kukla ölürse kendi kiti de yere saçılır; ölmeyecek kadar canı olsun
  const sturdy = name => [...armorKit(name), `attribute ${name} max_health base set 1000`, `effect give ${name} instant_health 1 20`]
  scenario('dolu çantayla da kitini kullanır, eşya düşürmez', { kit: packed, dummyKit: sturdy }, async scene => {
    await usesKit(scene)
    const { arena, cmd } = scene
    const dropped = await cmd(`execute if entity @e[type=item,x=${arena.x},y=${arena.y},z=${arena.z},distance=..40,nbt=!{Item:{id:"minecraft:stone"}},nbt=!{Item:{id:"minecraft:dirt"}},nbt=!{Item:{id:"minecraft:cobblestone"}}]`)
    assert.match(dropped, /failed/i, `yere eşya düştü: ${dropped}`)
  })

  scenario('boş çantayla çökmez, yumrukla dövüşür', { kit: () => [], dummyKit: () => [] }, async ({ crystal, dummy, events, names }) => {
    crystal.fight(names.dummy)
    await until(() => dummy.damage > 0, 15_000, 'yumrukla vurmadı')
    await sleep(2000)
    assert.equal(events.end, 0)
    assert.equal(events.death, 0)
  })
})
