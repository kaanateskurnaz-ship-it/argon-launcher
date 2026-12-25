'use strict'
// AĞIRLIK 10
const { describe, after } = require('node:test')
const assert = require('node:assert/strict')
const { closeSession, until } = require('./lib/session')
const { scenario } = require('./lib/scene')
const { createProxy } = require('./lib/proxy')

after(closeSession)

/** Tam zırhlı, bir totemli, karşı koymayan hedef en geç kaç saniyede ölmeli. */
const LIMITS = { kolay: 45, orta: 30, zor: 20, usta: 15 }

async function kills ({ crystal, dummy, events, names }, seconds) {
  crystal.fight(names.dummy)
  await until(() => dummy.deaths > 0, seconds * 1000, 'kukla ölmedi')
  assert.ok(crystal.stats.crystalsBroken > 0, 'hiç crystal patlatmadan öldürdü')
  assert.equal(events.death, 0, 'dövüşürken kendini öldürdü')
  assert.equal(events.pop, 0, 'karşı koymayan hedefe karşı kendi totemini patlattı')
}

describe('duran hedef', { concurrency: true }, () => {
  for (const [skill, seconds] of Object.entries(LIMITS)) {
    scenario(`${skill}: duran hedefi ${seconds} saniyede öldürür`, { skill, dummyTotems: 1 }, scene => kills(scene, seconds))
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
