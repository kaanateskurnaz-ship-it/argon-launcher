'use strict'
// AĞIRLIK 10
const { describe, after } = require('node:test')
const assert = require('node:assert/strict')
const { closeSession, sleep, until } = require('./lib/session')
const { scenario } = require('./lib/scene')

after(closeSession)

const WORN = { 5: 'netherite_helmet', 6: 'netherite_chestplate', 7: 'netherite_leggings', 8: 'netherite_boots' }
const CARRIED = ['netherite_sword', 'netherite_pickaxe', 'end_crystal', 'obsidian', 'respawn_anchor', 'glowstone', 'golden_apple', 'ender_pearl', 'totem_of_undying']

/** Oyuncuda kitin eksik parçaları; tamsa boş dizi. */
function missing (bot) {
  const { slots } = bot.inventory
  const worn = Object.entries(WORN).filter(([slot, name]) => slots[slot]?.name !== name).map(([, name]) => name)
  const carried = CARRIED.filter(name => !bot.inventory.items().some(item => item.name === name))
  return [...worn, ...carried, ...(slots[45]?.name === 'totem_of_undying' ? [] : ['sol elde totem'])]
}

/** Sunucu operatöre gerçekten yetki veriyor mu: istemciye 24 + düzey gelir. */
async function makeOperator (cmd, bot) {
  const level = new Promise(resolve => bot._client.on('entity_status', p => { if (p.entityStatus >= 24 && p.entityStatus <= 28) resolve(p.entityStatus - 24) }))
  await cmd(`op ${bot.username}`)
  return await Promise.race([level, sleep(2000).then(() => 0)]) >= 2
}

const NO_OP = 'bu sunucu operatöre komut yetkisi vermiyor (deneme sunucusunun sınırı)'
const empty = () => []
const owned = options => {
  const owners = []
  return { ...options, bot: { ...options.bot, owners }, build: async arena => { owners.push(`Sahip${arena.slot}`) } }
}

describe('kit', { concurrency: true }, () => {
  scenario('operatörse kendine ve !kit isteyen sahibine takar', owned({ kit: empty, bot: { autoKit: true } }), async ({ cmd, join, arena, crystal, dummy, names }, t) => {
    if (!await makeOperator(cmd, crystal.bot)) return t.skip(NO_OP)
    const { bot: chief } = await join(`Sahip${arena.slot}`)
    chief.chat('!kit')
    await until(() => !missing(chief).length, 8000, () => `sahibin kitinde eksik: ${missing(chief).join(', ')}`)
    await until(() => !missing(crystal.bot).length, 8000, () => `botun kitinde eksik: ${missing(crystal.bot).join(', ')}`)
    const armor = await cmd(`data get entity ${names.bot} equipment`)
    for (const enchantment of ['protection": 4', 'unbreaking": 3', 'mending": 1', 'feather_falling": 4']) assert.ok(armor.includes(enchantment), `zırhta ${enchantment} yok`)
    const items = await cmd(`data get entity ${names.bot} Inventory`)
    for (const enchantment of ['sharpness": 5', 'efficiency": 5']) assert.ok(items.includes(enchantment), `çantada ${enchantment} yok`)
    crystal.fight(names.dummy)
    await until(() => dummy.damage > 0, 15_000, 'kendi kitiyle dövüşemedi')
  })

  scenario('operatörken girince kendiliğinden kit takar', { kit: empty, bot: { autoKit: true } }, async ({ cmd, server, crystal, events, names }, t) => {
    if (!await makeOperator(cmd, crystal.bot)) return t.skip(NO_OP)
    await cmd(`clear ${names.bot}`)
    // aynı adla giriş botu düşürür; bu kez operatör olarak döner
    const twin = await require('./lib/players').joinPlayer(server, names.bot)
    twin.quit()
    await until(() => events.ready === 2, 15_000, 'yeniden bağlanmadı')
    await until(() => !missing(crystal.bot).length, 8000, () => `kitte eksik: ${missing(crystal.bot).join(', ')}`)
  })

  scenario('operatör değilse kit komutunu yazar', { kit: empty, bot: { autoKit: true, kitCommand: '/me kit istiyor' } }, async scene => {
    // girişteki istek dirilince de yinelenir; kukla onu sohbette görür
    const { cmd, dummy, names } = scene
    const heard = []
    dummy.bot.on('messagestr', text => heard.push(text))
    await cmd(`kill ${names.bot}`)
    await until(() => heard.some(text => text.includes(`* ${names.bot} kit istiyor`)), 8000, 'dirilince kit komutunu yazmadı')
    await sleep(3000)
    const asked = heard.filter(text => text.includes('kit istiyor')).length
    assert.ok(asked <= 2, `kit komutunu ${asked} kez yazdı`)
  })

  scenario('yetkisi ve komutu yokken sunucuyu komuta boğmaz, elindekiyle dövüşür', { bot: { autoKit: true } }, async ({ crystal, dummy, names }) => {
    let typed = 0
    const { _client: client } = crystal.bot
    const write = client.write
    client.write = (name, params) => {
      if (name.startsWith('chat_')) typed++
      return write.call(client, name, params)
    }
    crystal.fight(names.dummy)
    await until(() => dummy.damage > 0, 15_000, 'elindeki kitle dövüşemedi')
    await sleep(2000)
    assert.ok(typed <= 1, `${typed} komut/sohbet satırı yazdı`)
  })
})
