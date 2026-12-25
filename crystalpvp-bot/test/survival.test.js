'use strict'
// AĞIRLIK 20
const { describe, after } = require('node:test')
const assert = require('node:assert/strict')
const { closeSession, sleep, until } = require('./lib/session')
const { scenario } = require('./lib/scene')
const { fullKit, armorKit, replace, ARMOR, HOTBAR } = require('./lib/players')

after(closeSession)

/** Hiç hasar almayan kukla: bot dövüşür ama ölçüm dövüşün gidişine kalmaz. */
const immortal = name => [...armorKit(name), `effect give ${name} resistance infinite 4 true`]
/** Zırhtan ve büyüden geçmeyen, tam istenen kadar hasar. */
const hurt = (cmd, name, amount) => cmd(`damage ${name} ${amount} generic_kill`)
const count = async (cmd, name, item) => Number(/Found (\d+)/.exec(await cmd(`clear ${name} ${item} 0`))?.[1] ?? 0)

describe('hayatta kalma', { concurrency: true }, () => {
  scenario('patlayan totemin yerine yenisini takar', {
    dummyKit: immortal,
    kit: name => [...fullKit(name, 1), ...replace(name, [['hotbar.7', 'totem_of_undying'], ['inventory.4', 'totem_of_undying'], ['inventory.20', 'totem_of_undying']])]
  }, async ({ cmd, crystal, events, names }) => {
    crystal.fight(names.dummy)
    const offhand = async () => (await cmd(`data get entity ${names.bot} equipment.offhand.id`)).includes('totem_of_undying')
    for (let pops = 1; pops <= 3; pops++) {
      await cmd(`damage ${names.bot} 1000 generic`)
      await until(() => events.pop >= pops, 1500, `${pops}. totemde "pop" olayı gelmedi`)
      await until(offhand, 4000, `${pops}. totemden sonra yenisi takılmadı`)
      await sleep(700)
    }
    assert.equal(events.death, 0)
    assert.equal(crystal.stats.totemsUsed, events.pop)
  })

  scenario('canı azalınca altın elma yer', { dummyKit: immortal }, async ({ cmd, crystal, events, names }) => {
    crystal.fight(names.dummy)
    await sleep(500)
    // 7 canda beklemek de makul olurdu: tok oyuncunun canı kendiliğinden dolar
    await hurt(cmd, names.bot, 17)
    await until(() => crystal.stats.applesEaten > 0, 10_000, 'elma yemedi')
    assert.ok(await count(cmd, names.bot, 'golden_apple') < 64, 'yedim dedi ama elma eksilmedi')
    assert.equal(events.death, 0)
  })

  scenario('ölünce dirilir ve dövüşü sürdürür', { dummyKit: immortal }, async ({ cmd, crystal, referee, events, names }) => {
    crystal.fight(names.dummy)
    await until(() => referee.clicks > 0, 10_000, 'dövüşe başlamadı')
    await cmd(`kill ${names.bot}`)
    await until(() => events.death === 1, 2000, '"death" olayı gelmedi')
    await until(() => crystal.bot.health > 0, 5000, 'dirilmedi')
    assert.equal(crystal.stats.deaths, 1)
    await sleep(500)
    await cmd.all(fullKit(names.bot, 2))
    const hits = referee.counts.attack
    await until(() => referee.counts.attack > hits, 15_000, 'dirildikten sonra dövüşü sürdürmedi')
    assert.equal(events.end, 0)
  })

  for (const skill of ['kolay', 'orta', 'zor', 'usta']) {
    scenario(`${skill}: totemsizken kendi patlamasıyla ölmez`, { skill, floor: 'obsidian', totems: 0, dummyKit: immortal }, async ({ crystal, events, names, num }) => {
      let lowest = 20
      crystal.bot.on('health', () => { lowest = Math.min(lowest, crystal.bot.health) })
      crystal.fight(names.dummy)
      await sleep(12_000)
      assert.equal(events.death, 0, `kendini öldürdü (en düşük can ${num(lowest)})`)
      assert.ok(crystal.stats.crystalsBroken + crystal.stats.anchorsBlown > 0, 'hiç dövüşmedi')
    })
  }

  scenario('az canla, elmasız ve totemsizken de kendini patlatmaz', {
    skill: 'zor',
    floor: 'obsidian',
    dummyKit: immortal,
    kit: name => replace(name, [...ARMOR, ...HOTBAR.filter(([, item]) => !item.startsWith('golden_apple'))])
  }, async ({ cmd, crystal, events, names }) => {
    await hurt(cmd, names.bot, 13)
    crystal.fight(names.dummy)
    await sleep(12_000)
    assert.equal(events.death, 0, 'kendini öldürdü')
  })

  scenario('totemi bitip canı azalınca geri çekilir', { totems: 0, dummyKit: immortal, botAt: [0.5, 0, 3] }, async ({ cmd, arena, crystal, dummy, events, names, num }) => {
    crystal.fight(names.dummy)
    await sleep(300)
    await hurt(cmd, names.bot, 13)
    const distance = () => crystal.bot.entity.position.distanceTo(dummy.bot.entity.position)
    let farthest = 0
    await until(() => (farthest = Math.max(farthest, distance())) > 6, 6000, () => `uzaklaşmadı (en çok ${num(farthest)} blok)`)
    assert.equal(events.death, 0)
  })
})
