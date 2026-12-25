'use strict'
// AĞIRLIK 25
const { describe, after } = require('node:test')
const assert = require('node:assert/strict')
const { closeSession, sleep, until } = require('./lib/session')
const { scenario, owned } = require('./lib/scene')
const { reset, fullKit, armorKit } = require('./lib/players')

after(closeSession)

/** Zırhını giyene ve ölen bota tanınan mola (ms). */
const BREAK = 3000
/** Komut, ağ ve tick payı. */
const SLACK = 250
/** Mola bitince ya da vurulunca ilk saldırı en geç bu kadar sonra. */
const START = 1500

const endure = name => `effect give ${name} resistance infinite 4 true`
const immortal = name => [...armorKit(name), endure(name)]

/** Botun şimdiye dek kaç kez vurduğu, blok ya da crystal koyduğu. */
const offence = ({ referee: { counts } }) => counts.attack + counts.place
const attacks = (scene, before, ms, what) => until(() => offence(scene) > before, ms, what)

/** Botun kuklaya fısıldadıkları. */
function listen ({ dummy, names }) {
  const heard = []
  const start = `${names.bot} whispers to you: `
  dummy.bot.on('messagestr', text => { if (text.startsWith(start)) heard.push(text.slice(start.length)) })
  return heard
}

/** Fısıltıdaki skor: [kuklanın, botun]; skor yazmıyorsa null. */
const scoreIn = text => /sen (\d+)\D+ben (\d+)/i.exec(text)?.slice(1).map(Number) ?? null

/** Oyuncuyu öldürüp dirilmesini bekler. */
async function kill (cmd, player) {
  const { deaths } = player
  await cmd(`kill ${player.username}`)
  await until(() => player.deaths > deaths && player.bot.health > 0, 5000, `${player.username} ölüp dirilmedi`)
}

/** Botla kuklayı, dövüşün bıraktıklarından uzakta, vuruş menzilinde karşı karşıya koyar. */
async function meet ({ arena, names, settled }) {
  const spot = [-9.5, 0, -7]
  await arena.tp(names.bot, ...spot, 180)
  await arena.tp(names.dummy, -9.5, 0, -9.5, 0)
  await until(() => settled(spot), 3000, 'bot kuklanın karşısına geçmedi')
  await sleep(150)
}

/** Dövüş başlar, kukla ölür, kitsiz dirilip botun karşısına gelir. */
async function killAndMeet (scene) {
  const { cmd, crystal, dummy, names } = scene
  crystal.fight(names.dummy)
  await attacks(scene, offence(scene), 10_000, 'dövüşe başlamadı')
  await kill(cmd, dummy)
  await cmd(endure(names.dummy))
  await meet(scene)
}

const strike = ({ dummy, names }) => dummy.bot.attack(dummy.bot.players[names.bot].entity)

describe('tur arası', { concurrency: true }, () => {
  // düz kalan zemin; kukla yalnız test isteyince ölsün
  const stage = { floor: 'obsidian', dummyKit: immortal }

  scenario('kitsiz dirilen rakibe 15 saniye dokunmaz, skoru bir kez fısıldar', { ...stage, skill: 'zor', dummyKit: () => [] }, async scene => {
    const { cmd, crystal, dummy, names } = scene
    const { stats } = crystal
    const heard = listen(scene)
    crystal.fight(names.dummy)
    await until(() => dummy.deaths === 1 && dummy.bot.health > 0, 20_000, 'zırhsız rakibi öldürmedi')
    await meet(scene)

    const work = () => [stats.meleeHits, stats.crystalsPlaced, stats.crystalsBroken, stats.anchorsBlown]
    const [clicks, before] = [offence(scene), work()]
    dummy.damage = 0
    await sleep(7000)
    await cmd(`item replace entity ${names.dummy} armor.head with netherite_helmet`)
    await sleep(8000)
    assert.equal(offence(scene), clicks, 'kitsiz rakibe saldırdı')
    assert.deepEqual(work(), before, 'kitsiz rakibe vurdu, crystal ya da anchor patlattı')
    assert.equal(dummy.damage, 0)
    assert.equal(heard.length, 1, `tek fısıltı yerine: ${heard.join(' | ')}`)
    assert.deepEqual(scoreIn(heard[0]), [0, 1], heard[0])
    assert.equal(stats.wins, 1)
  })

  scenario('göğüs zırhı 3 saniye üstünde kalınca dövüşür', stage, async scene => {
    const { cmd, names } = scene
    await killAndMeet(scene)
    const chest = item => cmd(`item replace entity ${names.dummy} armor.chest with ${item}`)
    const before = offence(scene)
    await chest('netherite_chestplate')
    await sleep(2000)
    // çıkarınca süre baştan başlar
    await chest('air')
    await sleep(300)
    await chest('diamond_chestplate')
    const worn = performance.now()
    await attacks(scene, before, BREAK + START, 'zırhını giyen rakiple dövüşmedi')
    const waited = performance.now() - worn
    assert.ok(waited > BREAK - SLACK, `zırhı giyeli ${waited.toFixed(0)} ms olmuşken saldırdı`)
  })

  scenario('kitsiz rakip vurunca hemen dövüşür', stage, async scene => {
    await killAndMeet(scene)
    const before = offence(scene)
    await sleep(1000)
    assert.equal(offence(scene), before, 'vurulmadan saldırdı')
    strike(scene)
    await attacks(scene, before, START, 'kendisine vuran rakiple dövüşmedi')
  })

  scenario('!devam ve !baslat kitsiz rakiple de dövüştürür, !baslat skoru sıfırlar', owned(stage, 'Kukla'), async scene => {
    const { crystal, dummy, names } = scene
    const heard = listen(scene)
    const orders = [['!devam', [0, 1]], [`!baslat ${names.dummy}`, [0, 2]], [null, [0, 1]]]
    for (const [i, [order, score]] of orders.entries()) {
      const { wins } = crystal.stats
      if (i === 0) await killAndMeet(scene)
      else {
        await kill(scene.cmd, dummy)
        await scene.cmd(endure(names.dummy))
        await meet(scene)
      }
      const scores = () => heard.map(scoreIn).filter(Boolean)
      await until(() => scores().length === i + 1, 2000, () => `${i + 1}. ölümde skor yazmadı: ${heard.join(' | ')}`)
      assert.deepEqual(scores()[i], score, heard.at(-1))
      assert.equal(crystal.stats.wins, i === 0 ? 1 : wins + 1)
      if (!order) return
      const before = offence(scene)
      dummy.bot.chat(order)
      await attacks(scene, before, START, `${order} kitsiz rakiple dövüştürmedi`)
    }
  })

  scenario('kendi ölünce skoru yazar ve 3 saniye bekler, vurulursa hemen dövüşür', stage, async scene => {
    const { cmd, crystal, events, names } = scene
    const heard = listen(scene)
    /** Botu öldürür, kitini geri verir, kuklanın karşısına koyar. */
    const fall = async () => {
      const deaths = events.death
      await cmd(`kill ${names.bot}`)
      await until(() => events.death > deaths && crystal.bot.health > 0, 5000, 'ölüp dirilmedi')
      const [died, before] = [performance.now(), offence(scene)]
      await cmd.all(fullKit(names.bot, 2))
      await meet(scene)
      return { died, before }
    }
    crystal.fight(names.dummy)
    await attacks(scene, 0, 10_000, 'dövüşe başlamadı')

    const first = await fall()
    await attacks(scene, first.before, BREAK + SLACK + START, 'dirildikten sonra dövüşü sürdürmedi')
    const waited = performance.now() - first.died
    assert.ok(waited > BREAK - SLACK, `dirileli ${waited.toFixed(0)} ms olmuşken saldırdı`)
    assert.deepEqual(heard.map(scoreIn), [[1, 0]], heard.join(' | '))

    const second = await fall()
    assert.equal(offence(scene), second.before, 'dirilir dirilmez saldırdı')
    strike(scene)
    await attacks(scene, second.before, START, 'vurulduğu hâlde beklemeyi sürdürdü')
    assert.ok(performance.now() - second.died < BREAK, 'vurulunca değil, mola bitince dövüştü')
    assert.deepEqual(heard.map(scoreIn), [[1, 0], [2, 0]], heard.join(' | '))
    assert.equal(crystal.stats.losses, 2)
    assert.equal(crystal.stats.deaths, 2)
    assert.equal(events.end, 0)
  })

  scenario('mola yalnız ölen oyuncu için', stage, async scene => {
    const { cmd, arena, join, crystal, dummy, referee, names } = scene
    const second = `Ikinci${arena.slot}`
    // canı bitmeyecek kadar çok, aldığı hasar sayılabilsin
    const other = await join(second, [
      ...reset(second), ...armorKit(second), `attribute ${second} max_health base set 1000`, `effect give ${second} instant_health 1 20`
    ])
    await arena.tp(second, 0.5, 0, -12)
    // ölen, bota ötekinden yakın dirilir ama ötekine atılan patlamalar ona yetişmez
    await arena.respawnAt(names.dummy, 0.5, 0, 6.5)
    crystal.fight()
    await attacks(scene, 0, 10_000, 'en yakındaki oyuncuyla dövüşmedi')
    await kill(cmd, dummy)
    dummy.damage = other.damage = 0
    const hits = referee.hits[names.dummy]
    await until(() => other.damage > 0, 10_000, 'biri moladayken ötekiyle dövüşmedi')
    await sleep(3000)
    assert.equal(referee.hits[names.dummy], hits, 'moladaki oyuncuya vurdu')
    assert.equal(dummy.damage, 0, 'moladaki oyuncuyu yaraladı')
  })
})
