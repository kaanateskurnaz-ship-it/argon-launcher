'use strict'
// AĞIRLIK 30
const { describe, after } = require('node:test')
const assert = require('node:assert/strict')
const { closeSession, until } = require('./lib/session')
const { scenario } = require('./lib/scene')
const { createProxy } = require('./lib/proxy')

after(closeSession)

/** Tam zırhlı, karşı koymayan hedef en geç kaç saniyede ölmeli. Ölçülen en uzun süreler: kolay 31, orta 52, zor 16, usta 17. */
const LIMITS = [
  { skill: 'kolay', totems: 0, seconds: 45 },
  { skill: 'orta', totems: 1, seconds: 60 },
  { skill: 'zor', totems: 1, seconds: 25 },
  { skill: 'usta', totems: 1, seconds: 25 }
]

async function kills ({ crystal, dummy, events, names }, seconds) {
  crystal.fight(names.dummy)
  await until(() => dummy.deaths > 0, seconds * 1000, 'kukla ölmedi')
  assert.ok(crystal.stats.crystalsBroken + crystal.stats.anchorsBlown > 0, 'hiçbir şey patlatmadan öldürdü')
  assert.equal(events.death, 0, 'dövüşürken kendini öldürdü')
  assert.equal(events.pop, 0, 'karşı koymayan hedefe karşı kendi totemini patlattı')
}

describe('duran hedef', { concurrency: true }, () => {
  for (const { skill, totems, seconds } of LIMITS) {
    scenario(`${skill}: ${totems} totemli duran hedefi ${seconds} saniyede öldürür`, { skill, dummyTotems: totems, timeout: (seconds + 20) * 1000 }, scene => kills(scene, seconds))
  }

  const proxies = []
  scenario('100 ms gecikmede de öldürür ve adil kalır', {
    skill: 'zor',
    dummyTotems: 1,
    via: async server => {
      const proxy = createProxy({ host: server.host, port: server.port, ping: 100 })
      proxies.push(proxy)
      return { host: '127.0.0.1', port: await proxy.listen() }
    }
  }, async scene => {
    try {
      const asked = performance.now()
      await scene.crystal.bot.tabComplete('/m', true, false)
      const ping = performance.now() - asked
      assert.ok(ping >= 100 && ping < 200, `gecikme 100 ms değil: ${ping.toFixed(0)}`)
      await kills(scene, 30)
      assert.equal(scene.referee.violations.length, 0, 'gecikmede hakem ihlali')
    } finally {
      proxies[0].close()
    }
  })
})
