'use strict'
// AĞIRLIK 15
const { describe, after } = require('node:test')
const assert = require('node:assert/strict')
const { closeSession, sleep, until } = require('./lib/session')
const { scenario } = require('./lib/scene')
const { armorKit } = require('./lib/players')

after(closeSession)

const immortal = name => [...armorKit(name), `effect give ${name} resistance infinite 4 true`]

/** Botun arenadaki yeri ve kuklaya uzaklığı. */
const spot = ({ arena, crystal }) => arena.rel(crystal.bot.entity.position)
const gap = ({ crystal, dummy }) => crystal.bot.entity.position.distanceTo(dummy.bot.entity.position)

/** Bot kuklaya sokulup vurabilmeli. */
async function reaches (scene, seconds, what) {
  const { crystal, names, num, events } = scene
  crystal.fight(names.dummy)
  let nearest = Infinity
  const before = scene.referee.counts.attack
  await until(() => {
    nearest = Math.min(nearest, gap(scene))
    return nearest <= 4.5 && scene.referee.counts.attack > before
  }, seconds * 1000, () => `${what} (en yakın ${num(nearest)} blok)`)
  assert.equal(events.death, 0, 'yolda öldü')
}

/** Botun sıvıda geçirdiği tick'ler. walkedIn: patlama savurmadan, kendi adımıyla kaç kez girdi. */
function watchLiquid ({ crystal: { bot } }, liquid) {
  const seen = { ticks: 0, stay: 0, longest: 0, walkedIn: 0 }
  let thrown = false
  bot._client.on('explosion', ({ playerKnockback }) => { if (playerKnockback) thrown = true })
  bot.on('physicsTick', () => {
    const at = bot.entity.position
    if ([at, at.offset(0, 0.4, 0)].some(pos => bot.blockAt(pos)?.name === liquid)) {
      if (seen.stay === 0 && !thrown) seen.walkedIn++
      seen.ticks++
      seen.longest = Math.max(seen.longest, ++seen.stay)
    } else if (bot.entity.onGround) {
      seen.stay = 0
      thrown = false
    }
  })
  return seen
}

describe('arazi', { concurrency: true }, () => {
  scenario('2 blok yüksek duvarın ötesindeki rakibe ulaşır', {
    botAt: [0.5, 0, 8.5], dummyKit: immortal, build: arena => arena.fill(-14, 0, 4, 14, 1, 4, 'bedrock')
  }, scene => reaches(scene, 25, 'duvarı aşamadı'))

  scenario('ağzı ters yönde kalan cepten çıkar', {
    botAt: [0.5, 0, 6.5],
    dummyKit: immortal,
    build: async arena => {
      await arena.fill(-1, 0, 5, 1, 1, 9, 'bedrock')
      await arena.fill(0, 0, 6, 0, 1, 9, 'air')
    }
  }, scene => reaches(scene, 25, 'cepten çıkamadı'))

  scenario('3 blok derin çukurdan çıkar', {
    botAt: [0.5, -3, 8.5], dummyKit: immortal, build: arena => arena.fill(-1, -3, 7, 1, -1, 9, 'air')
  }, async scene => {
    const { crystal, names, num } = scene
    crystal.fight(names.dummy)
    await until(() => spot(scene).y > -0.1, 20_000, () => `çukurdan çıkamadı (ayağı ${num(-spot(scene).y)} blok aşağıda)`)
    await reaches(scene, 15, 'çıktı ama rakibe ulaşmadı')
  })

  scenario('kraterli arazide dövüşür', {
    skill: 'zor',
    botAt: [0.5, 0, 9.5],
    dummyTotems: 20,
    // patlamaların bıraktığı gibi iç içe, dibi bedrock çukurlar
    build: async arena => {
      for (const [x, z, r, depth] of [[0, 5, 2, 2], [3, 3, 2, 3], [-3, 6, 2, 1], [-2, 2, 1, 3], [4, 8, 1, 2]]) {
        await arena.fill(x - r, -depth, z - r, x + r, -1, z + r, 'air')
      }
    }
  }, async ({ crystal, dummy, events, names, num }) => {
    crystal.fight(names.dummy)
    await until(() => dummy.damage + dummy.pops * 20 >= 20, 30_000, () => `krater arasında yeterince vuramadı (${num(dummy.damage)} hasar)`)
    assert.equal(events.death, 0)
  })

  scenario('dar çukura saklanan rakibe vurur', {
    dummyAt: [0.5, -2, 0.5], dummyTotems: 20, floor: 'obsidian', build: arena => arena.fill(0, -2, 0, 0, -1, 0, 'air')
  }, async ({ crystal, dummy, names, num }) => {
    crystal.fight(names.dummy)
    await until(() => dummy.damage >= 5, 20_000, () => `çukurdaki rakibe vuramadı (${num(dummy.damage)} hasar)`)
  })

  scenario('lavdan sağ çıkar', {
    botAt: [0.5, -1, 8.5], floor: 'obsidian', dummyKit: immortal, build: arena => arena.fill(-1, -1, 7, 1, -1, 9, 'lava')
  }, async scene => {
    const { crystal, events, names, num } = scene
    crystal.fight(names.dummy)
    const free = () => {
      const { y } = spot(scene)
      return y > -0.1 && crystal.bot.entity.onGround
    }
    await until(free, 6000, () => `lavdan çıkamadı (can ${num(crystal.bot.health)})`)
    assert.equal(events.death, 0)
    assert.equal(events.pop, 0, 'lavda totem harcadı')
  })

  scenario('araya giren lavın içine yürümez ama karşıya geçer', {
    botAt: [0.5, 0, 9.5], floor: 'obsidian', dummyKit: immortal, build: arena => arena.fill(-20, -1, 3, 20, -1, 6, 'lava')
  }, async scene => {
    const lava = watchLiquid(scene, 'lava')
    await reaches(scene, 20, 'lavın karşısına geçmedi')
    await sleep(5000)
    assert.equal(lava.walkedIn, 0, 'lava kendi adımıyla girdi')
    assert.ok(lava.longest <= 100, `patlama lava savurdu, ${lava.longest} tick çıkamadı`)
    assert.equal(scene.events.death, 0)
  })

  scenario('sudan çıkar ve sudaki rakiple dövüşür', {
    botAt: [0.5, -2, 6.5], dummyAt: [0.5, -1, 0.5], dummyTotems: 20,
    build: async arena => {
      await arena.fill(-4, -2, 4, 4, -1, 9, 'water')
      await arena.fill(-2, -1, -1, 2, -1, 2, 'water')
    }
  }, async ({ crystal, dummy, events, names, num }) => {
    crystal.fight(names.dummy)
    await until(() => dummy.damage >= 5, 25_000, () => `sudaki rakibe vuramadı (${num(dummy.damage)} hasar)`)
    assert.equal(events.death, 0)
  })

  scenario('blok konamayan yerde kılıçla dövüşür, boşuna blok denemez', { dummyTotems: 20 }, async ({ cmd, crystal, dummy, referee, names, num }) => {
    // korumalı bölge gibi: sunucu her blok ve crystal koymayı geri çevirir
    await cmd(`gamemode adventure ${names.bot}`)
    await sleep(200)
    crystal.fight(names.dummy)
    await until(() => dummy.damage >= 8, 25_000, () => `kılıca dönmedi (${num(dummy.damage)} hasar)`)
    await sleep(3000)
    const { place, attack } = referee.counts
    assert.ok(place <= 5 + 2 * attack, `${place} kez boşuna blok denedi, ${attack} kez vurdu`)
  })
})
