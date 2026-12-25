'use strict'
/**
 * Ölçüm düelloları: node test/lab.js <seviye A> <seviye B> [zemin] [maç sayısı]
 * Örnek:            node test/lab.js usta orta stone 5
 * Her bot kendi sürecinde koşar; ikisi de tam kit ve 6 totemle başlar.
 * donma: tıklamadan, yemeden ve kımıldamadan geçen en uzun süre; takılma: sürecin (olay döngüsünün) durduğu en uzun süre.
 */
const { openServer, prepareWorld, rconOf, SetupError } = require('./lib/server')
const { createArena } = require('./lib/arena')
const { reset, fullKit } = require('./lib/players')
const { BotProcess } = require('./lib/bot-process')
const { LIMITS } = require('./lib/referee')

const TOTEMS = 6
const MATCH_LIMIT = 180_000
const COUNTERS = ['crystalsPlaced', 'crystalsBroken', 'anchorsBlown', 'meleeHits', 'applesEaten', 'pearlsThrown', 'totemsUsed', 'ticks', 'thinkMs']

const sleep = ms => new Promise(resolve => setTimeout(resolve, ms))
const num = (value, digits = 1) => value.toFixed(digits).replace('.', ',')
const secondsOf = ms => `${num(ms / 1000)} sn`

async function main () {
  const [levelA = 'usta', levelB = 'orta', floor = 'stone', count = '3'] = process.argv.slice(2)
  if (!LIMITS[levelA] || !LIMITS[levelB] || !(Number(count) > 0)) {
    throw new SetupError(`Kullanım: node test/lab.js <seviye> <seviye> [zemin] [maç sayısı]\nSeviyeler: ${Object.keys(LIMITS).join(', ')}`)
  }
  const server = await openServer(text => console.log(text))
  await prepareWorld(server)
  const cmd = await rconOf(server)
  const id = Date.now().toString(36).slice(-6)
  const sides = await Promise.all([levelA, levelB].map(async (skill, i) => {
    const side = 'AB'[i]
    const bot = await BotProcess.start(server, { username: `Lab${side}${id}`, skill })
    return { side, skill, bot, wins: 0, idle: 0, stall: 0, maxThink: 0, violations: 0 }
  }))
  let total = 0
  let draws = 0
  try {
    for (let match = 1; match <= Number(count); match++) {
      const result = await duel(cmd, sides, floor)
      total += result.took
      if (result.winner) result.winner.wins++
      else draws++
      console.log(`${match}. maç: ${result.winner ? `${result.winner.side} ${result.winner.skill} kazandı` : 'berabere'}, ${secondsOf(result.took)}`)
      for (const line of result.lines) console.log(`   ${line}`)
    }
  } finally {
    await Promise.all(sides.map(({ bot }) => bot.quit()))
    cmd.close()
    await server.close()
  }
  const [a, b] = sides
  console.log(`\nSONUÇ ${a.skill} - ${b.skill}, ${floor}, ${count} maç: A ${a.wins}, B ${b.wins}, berabere ${draws}; ort. süre ${secondsOf(total / Number(count))}`)
  for (const { side, skill, idle, stall, maxThink, violations } of sides) {
    console.log(`${side} ${skill}: en uzun donma ${num(idle / 20)} sn, en uzun düşünme ${num(maxThink)} ms, en uzun takılma ${num(stall, 0)} ms, hakem ihlali ${violations}`)
  }
}

/** Tek maç: ilk ölen kaybeder. */
async function duel (cmd, sides, floor) {
  const arena = await createArena(cmd, { floor, radius: 20 })
  try {
    for (const [i, { bot }] of sides.entries()) {
      const z = i ? -3.5 : 4.5
      await cmd.all([...reset(bot.username), ...fullKit(bot.username, TOTEMS)])
      await arena.respawnAt(bot.username, 0, 0, z)
      await arena.tp(bot.username, 0.5, 0, z, i ? 0 : 180)
    }
    await sleep(1000)
    const before = await Promise.all(sides.map(async ({ bot }) => {
      await bot.mark()
      return bot.report()
    }))

    const loser = Promise.race([
      ...sides.map(side => new Promise(resolve => side.bot.once('death', () => resolve(side)))),
      ...sides.map(side => new Promise((resolve, reject) => side.bot.once('crash', text => reject(new Error(`${side.bot.username} çöktü: ${text}`))))),
      sleep(MATCH_LIMIT).then(() => null)
    ])
    const started = performance.now()
    await Promise.all(sides.map((side, i) => side.bot.resume().then(() => side.bot.fight(sides[1 - i].bot.username))))
    const lost = await loser
    const took = performance.now() - started
    await Promise.all(sides.map(({ bot }) => bot.pause()))

    const lines = await Promise.all(sides.map(async (side, i) => {
      const { stats, referee, stallMs } = await side.bot.report()
      const used = Object.fromEntries(COUNTERS.map(key => [key, stats[key] - before[i].stats[key]]))
      side.idle = Math.max(side.idle, referee.idleTicks)
      side.stall = Math.max(side.stall, stallMs)
      side.maxThink = Math.max(side.maxThink, stats.maxThinkMs ?? 0)
      side.violations += referee.violations
      return `${side.side} ${side.skill}: crystal ${used.crystalsPlaced} koydu ${used.crystalsBroken} patlattı, anchor ${used.anchorsBlown}, kılıç ${used.meleeHits}, ` +
        `elma ${used.applesEaten}, inci ${used.pearlsThrown}, totem ${used.totemsUsed} | düşünme ort. ${num(used.thinkMs / Math.max(1, used.ticks), 2)} ms | donma ${num(referee.idleTicks / 20)} sn | ${referee.summary}`
    }))
    for (const { bot } of sides) bot.removeAllListeners('death').removeAllListeners('crash')
    // ölen dirilip arenaya dönsün, sonraki maçın kiti ölüye gitmesin
    await sleep(1500)
    return { winner: lost && sides.find(side => side !== lost), took, lines }
  } finally {
    await arena.clear()
  }
}

main().catch(e => {
  console.error(e instanceof SetupError ? e.message : e)
  process.exit(1)
})
