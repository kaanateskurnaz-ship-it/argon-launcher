'use strict'
// AĞIRLIK 8
const { test, describe, after } = require('node:test')
const assert = require('node:assert/strict')
const { closeSession, sleep, until } = require('./lib/session')
const { createScene, startBot, caughtErrors } = require('./lib/scene')
const { reset, fullKit } = require('./lib/players')

after(closeSession)

const FIGHT = 20_000

/** Direkli, yarım duvarlı alanda iki seviye birbiriyle dövüşür; ikisini de hakem izler. */
async function duel (skillA, skillB) {
  const scene = await createScene({
    skill: skillA,
    totems: 20,
    radius: 18,
    dummy: false,
    build: async arena => {
      for (const [x, z] of [[-3, 2], [0, 0], [3, 2], [-2, -3], [2, -4]]) await arena.fill(x, 0, z, x, 2, z, 'obsidian')
      await arena.fill(4, 0, -1, 6, 0, -1, 'obsidian')
    }
  })
  const { server, cmd, arena, names } = scene
  const rival = startBot(server, { username: `Rakip${arena.slot}`, skill: skillB })
  scene.extras.push({ quit: () => rival.crystal.quit() })
  try {
    await until(() => rival.events.ready, 15_000, 'rakip bot hazır olmadı')
    await cmd.all([...reset(`Rakip${arena.slot}`), ...fullKit(`Rakip${arena.slot}`, 20)])
    await arena.tp(`Rakip${arena.slot}`, 0.5, 0, -5.5, 0)
    await until(() => scene.crystal.bot.players[`Rakip${arena.slot}`]?.entity, 5000, 'botlar birbirini görmedi')
    await sleep(300)
    scene.crystal.fight(`Rakip${arena.slot}`)
    rival.crystal.fight(names.bot)
    await sleep(FIGHT)
    assert.deepEqual(caughtErrors([...scene.logs, ...rival.logs]), [])
    return { [skillA]: scene.referee, [skillB]: rival.referee }
  } finally {
    await scene.close()
  }
}

describe('adillik', { concurrency: true }, () => {
  for (const pair of [['kolay', 'orta'], ['zor', 'usta']]) {
    let fight = null
    for (const skill of pair) {
      test(`${skill}: menzil, görüş, bakış, tık aralığı, dönüş ve tepki insan sınırında`, { timeout: 60_000 }, async () => {
        fight ??= duel(...pair)
        const referee = (await fight)[skill]
        assert.ok(referee.clicks >= 10, `yeterince tıklamadı: ${referee.summary()}`)
        assert.equal(referee.violations.length, 0, referee.summary())
      })
    }
  }
})
