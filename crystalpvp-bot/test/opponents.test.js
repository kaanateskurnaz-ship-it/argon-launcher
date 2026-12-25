'use strict'
// AĞIRLIK 13
const { describe, after } = require('node:test')
const assert = require('node:assert/strict')
const { closeSession, sleep, until } = require('./lib/session')
const { scenario } = require('./lib/scene')

after(closeSession)

const hurtAgain = async (dummy, seconds, what) => {
  dummy.damage = 0
  await until(() => dummy.damage > 0, seconds * 1000, what)
}

describe('rakip', { concurrency: true }, () => {
  scenario('yaratıcı ve izleyici rakibe saldırmaz, hayatta kalmaya geçince başlar', { dummyTotems: 20 }, async ({ cmd, crystal, dummy, referee, names }) => {
    for (const mode of ['creative', 'spectator']) {
      await cmd(`gamemode ${mode} ${names.dummy}`)
      await sleep(300)
      const clicks = referee.clicks
      crystal.fight(names.dummy)
      await sleep(3000)
      assert.equal(referee.clicks, clicks, `${mode} kipindeki rakibe tıkladı`)
    }
    await cmd(`gamemode survival ${names.dummy}`)
    await hurtAgain(dummy, 15, 'hayatta kalmaya geçen rakibe saldırmadı')
  })

  scenario('dövüş ortasında yaratıcıya geçeni bırakır', { dummyTotems: 20 }, async ({ cmd, crystal, dummy, referee, names }) => {
    crystal.fight(names.dummy)
    await until(() => dummy.damage > 0, 15_000, 'dövüşe başlamadı')
    await cmd(`gamemode creative ${names.dummy}`)
    await sleep(1000)
    const hits = referee.counts.attack
    await sleep(2500)
    assert.equal(referee.counts.attack, hits, 'yaratıcıya geçen rakibe vurmayı sürdürdü')
  })

  scenario('uzaktaki rakibi bekler, yaklaşınca dövüşür', { dummyTotems: 20 }, async ({ arena, crystal, dummy, referee, names }) => {
    await arena.tp(names.dummy, 0.5, 0, 220)
    await sleep(500)
    crystal.fight(names.dummy)
    await sleep(3000)
    assert.equal(referee.counts.attack, 0)
    const { x, z } = arena.rel(crystal.bot.entity.position)
    await arena.tp(names.dummy, x, 0, z - 5)
    await hurtAgain(dummy, 15, 'yaklaşan rakiple dövüşmedi')
  })

  scenario('olmayan rakipte bozulmaz, başka hedefe geçer', { dummyTotems: 20 }, async ({ crystal, dummy, referee, names }) => {
    crystal.fight('Boyle_Biri_Yok')
    await sleep(2500)
    assert.equal(referee.clicks, 0, 'olmayan rakip için başkasına saldırdı')
    crystal.fight(names.dummy)
    await hurtAgain(dummy, 15, 'gerçek rakibe geçemedi')
  })

  scenario('çıkıp giren rakiple dövüşü sürdürür', { dummyTotems: 20 }, async ({ crystal, dummy, join, events, names }) => {
    crystal.fight(names.dummy)
    await until(() => dummy.damage > 0, 15_000, 'dövüşe başlamadı')
    dummy.quit()
    await sleep(2500)
    const returned = await join(names.dummy)
    await hurtAgain(returned, 20, 'dönen rakiple dövüşmedi')
    assert.equal(events.end, 0)
  })

  scenario('ölüp dirilen rakiple dövüşü sürdürür', { dummyTotems: 0 }, async ({ cmd, crystal, dummy, names }) => {
    crystal.fight(names.dummy)
    await until(() => dummy.damage > 0, 15_000, 'dövüşe başlamadı')
    await cmd(`kill ${names.dummy}`)
    await until(() => dummy.deaths > 0 && dummy.bot.health > 0, 5000, 'kukla dirilmedi')
    await hurtAgain(dummy, 20, 'dirilen rakiple dövüşmedi')
  })
})
