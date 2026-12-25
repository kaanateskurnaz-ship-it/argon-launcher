'use strict'
// AĞIRLIK 17
const { test, describe, after } = require('node:test')
const assert = require('node:assert/strict')
const { closeSession, sleep } = require('./lib/session')
const { createDuel, caughtErrors } = require('./lib/scene')

after(closeSession)

const FIGHT = 15_000

/** Direkli, yarım duvarlı alanda iki seviye birbiriyle dövüşür; ikisini de hakem izler. */
async function judge (skillA, skillB) {
  const duel = await createDuel(skillA, skillB, {
    radius: 18,
    build: async arena => {
      for (const [x, z] of [[-3, 2], [0, 0], [3, 2], [-2, -3], [2, -4]]) await arena.fill(x, 0, z, x, 2, z, 'obsidian')
      await arena.fill(4, 0, -1, 6, 0, -1, 'obsidian')
    }
  })
  try {
    duel.start()
    await sleep(FIGHT)
    assert.deepEqual(caughtErrors(duel.bots.flatMap(({ logs }) => logs)), [])
    return Object.fromEntries(duel.bots.map(({ name, referee }) => [name, referee]))
  } finally {
    await duel.close()
  }
}

describe('adillik', { concurrency: true }, () => {
  for (const pair of [['kolay', 'orta'], ['zor', 'usta']]) {
    let fight = null
    for (const skill of pair) {
      test(`${skill}: menzil, görüş, bakış, tık aralığı, dönüş ve tepki insan sınırında`, { timeout: 60_000 }, async () => {
        fight ??= judge(...pair)
        const referee = (await fight)[skill]
        assert.ok(referee.clicks >= 5, `yeterince tıklamadı: ${referee.summary()}`)
        assert.equal(referee.violations.length, 0, referee.summary())
      })
    }
  }
})
