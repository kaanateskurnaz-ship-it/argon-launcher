'use strict'
const { test } = require('node:test')
const { createCrystalBot } = require('../..')
const { useSession, sleep, until } = require('./session')
const { createArena } = require('./arena')
const { joinPlayer, reset, fullKit, armorKit } = require('./players')
const { Referee } = require('./referee')

const READY_TIMEOUT = 15_000

/** Bot kendi istisnalarını yakalayıp günlüğe yazar; testte bunlar çökme sayılır. */
const caughtErrors = logs => logs.filter(line => /^Hata \(/.test(line))

const num = value => Number(value).toFixed(1).replace('.', ',')

/** Crystal botunu başlatır: hakem takar, günlüğünü ve olaylarını toplar. */
function startBot (server, options) {
  const events = { ready: 0, death: 0, pop: 0, end: 0 }
  const logs = []
  const crystal = createCrystalBot({
    host: server.host, port: server.port, autoKit: false, log: (...text) => logs.push(text.join(' ')), ...options
  })
  const referee = new Referee(options.skill ?? 'orta')
  const watch = () => { if (crystal.bot) referee.watch(crystal.bot) }
  watch()
  crystal.on('ready', watch)
  for (const name of Object.keys(events)) crystal.on(name, () => { events[name]++ })
  return { crystal, referee, events, logs }
}

/**
 * Arena + kitli duran kukla + crystal botu. Bot (0,5; 5,5)'te kuzeye, kukla (0,5; 0,5)'te güneye bakar.
 * kit: botun eşya komutları (ad → komut dizisi); dummyKit: kuklanınkiler.
 */
async function createScene ({
  skill = 'orta', floor = 'stone', radius = 16, totems = 2, dummyTotems = 0, botAt = [0.5, 0, 5.5], dummyAt = [0.5, 0, 0.5],
  kit = name => fullKit(name, totems), dummyKit = name => armorKit(name, dummyTotems),
  build = async () => {}, bot: botOptions = {}, via = server => server, dummy: wantsDummy = true
} = {}) {
  const { server, cmd } = await useSession()
  const arena = await createArena(cmd, { floor, radius })
  const names = { bot: `Bot${arena.slot}`, dummy: `Kukla${arena.slot}` }
  const scene = { server, cmd, arena, names, extras: [], num }

  scene.close = async () => {
    scene.crystal?.quit()
    for (const extra of [scene.dummy, ...scene.extras]) extra?.quit()
    await sleep(50)
    await arena.clear()
  }
  scene.join = async (name, commands = []) => {
    const player = await joinPlayer(server, name)
    scene.extras.push(player)
    await cmd.all([`gamemode survival ${name}`, ...commands])
    return player
  }
  scene.describe = () => describe(scene)
  /** Bot verilen yerde, zemini yüklü ve kuklayı görüyor mu. */
  scene.settled = ([x, y, z]) => {
    const { bot } = scene.crystal
    if (!bot?.entity?.position || !bot.blockAt(bot.entity.position.offset(0, -1, 0))) return false
    const at = arena.rel(bot.entity.position)
    return Math.hypot(at.x - x, at.y - y, at.z - z) < 1 && (!scene.dummy || Boolean(bot.players[names.dummy]?.entity))
  }

  try {
    await build(arena, cmd)
    Object.assign(scene, startBot(await via(server), { username: names.bot, skill, ...botOptions }))
    await Promise.all([
      wantsDummy && joinPlayer(server, names.dummy).then(player => { scene.dummy = player }),
      until(() => scene.events.ready > 0, READY_TIMEOUT, 'bot hazır olmadı')
    ])
    const list = [...reset(names.bot), ...kit(names.bot)]
    if (wantsDummy) list.push(...reset(names.dummy), ...dummyKit(names.dummy))
    await cmd.all(list)
    await arena.respawnAt(names.bot, ...botAt)
    await arena.tp(names.bot, ...botAt, 180)
    if (wantsDummy) {
      await arena.respawnAt(names.dummy, ...dummyAt)
      await arena.tp(names.dummy, ...dummyAt, 0)
    }
    await until(() => scene.settled(botAt), 5000, 'bot arenaya geçmedi')
    // RCON bot paketlerinden önce işlenebilir; çanta istemciye insin
    await sleep(150)
    if (scene.dummy) scene.dummy.damage = 0
  } catch (e) {
    e.message += `\n${describe(scene)}`
    await scene.close()
    throw e
  }
  return scene

  function describe ({ crystal, dummy, referee, logs }) {
    const lines = []
    const mf = crystal?.bot
    if (mf?.entity?.position) {
      const { stats } = crystal
      lines.push(`bot: can ${num(mf.health ?? 0)}, yer ${place(arena.rel(mf.entity.position))}, elinde ${mf.heldItem?.name ?? 'boş'}, ` +
        `crystal ${stats?.crystalsPlaced}/${stats?.crystalsBroken}, anchor ${stats?.anchorsBlown}, kılıç ${stats?.meleeHits}, elma ${stats?.applesEaten}, totem ${stats?.totemsUsed}, ölüm ${stats?.deaths}`)
    }
    if (dummy) lines.push(`kukla: can ${num(dummy.bot.health ?? 0)}, yer ${place(arena.rel(dummy.bot.entity.position))}, aldığı hasar ${num(dummy.damage)}, totem ${dummy.pops}`)
    if (referee) lines.push(`hakem: ${referee.summary()}`)
    if (logs?.length) lines.push(`günlük: ${logs.slice(-4).join(' | ').slice(0, 400)}`)
    return lines.join('\n')
  }
}

const place = ({ x, y, z }) => `(${num(x)}; ${num(y)}; ${num(z)})`

/**
 * İki bot karşı karşıya, 20'şer totemle. Biri ölünce ikisi de tam kitle yerine döner: kitsiz dirilen dövüşemez,
 * dövüş kaydıysa rakibini göremez bile.
 */
async function createDuel (skillA, skillB, options) {
  const scene = await createScene({ skill: skillA, dummy: false, ...options })
  const { server, cmd, arena, names } = scene
  const other = `Rakip${arena.slot}`
  const rival = startBot(server, { username: other, skill: skillB })
  scene.extras.push({ quit: () => rival.crystal.quit() })
  const bots = [{ name: skillA, ...scene }, { name: skillB, ...rival }]
  const refill = () => cmd.all([names.bot, other].flatMap(name => [...reset(name), ...fullKit(name, 20)]))
  const newRound = async () => {
    await refill()
    await arena.tp(names.bot, 0.5, 0, 5.5, 180)
    await arena.tp(other, 0.5, 0, -5.5, 0)
  }
  try {
    await until(() => rival.events.ready, 15_000, 'rakip bot hazır olmadı')
    await arena.respawnAt(other, 0.5, 0, -5.5)
    await newRound()
    await until(() => scene.crystal.bot.players[other]?.entity, 5000, 'botlar birbirini görmedi')
    await sleep(300)
  } catch (e) {
    await scene.close()
    throw e
  }
  let over = false
  for (const { crystal } of bots) {
    crystal.on('death', async () => {
      await until(() => over || crystal.bot?.health > 0, 5000, 'ölen bot dirilmedi')
      if (!over) await newRound()
    })
  }
  const start = () => {
    for (const { referee } of bots) referee.reset()
    scene.crystal.fight(other)
    rival.crystal.fight(names.bot)
  }
  const close = () => {
    over = true
    return scene.close()
  }
  return { bots, start, refill, close }
}

/** Sahnesi hazır test. Kalırsa hata metnine botun, kuklanın ve hakemin durumu eklenir. */
function scenario (name, options, run) {
  const { timeout = 60_000, ...setup } = options
  test(name, { timeout }, async t => {
    const scene = await createScene(setup)
    try {
      await run(scene, t)
      const errors = caughtErrors(scene.logs)
      if (errors.length) throw new Error(`bot ${errors.length} istisna yuttu: ${errors[0].split('\n').slice(0, 3).join(' ')}`)
      if (scene.referee.violations.length) throw new Error('bot insan sınırını aştı')
    } catch (e) {
      e.message += `\n${scene.describe()}`
      throw e
    } finally {
      await scene.close()
    }
  })
}

/**
 * Botun sahibi olan sahne seçenekleri. Sahibin adı arena numarasını taşır; sahne kurulmadan bilinmediği için sahip listesi
 * canlı bir dizidir.
 */
function owned (options = {}, owner = 'Sahip') {
  const owners = []
  return {
    ...options,
    bot: { ...options.bot, owners },
    build: async (arena, cmd) => {
      owners.push(owner + arena.slot)
      await options.build?.(arena, cmd)
    }
  }
}

module.exports = { scenario, owned, createScene, createDuel, startBot, caughtErrors, num }
