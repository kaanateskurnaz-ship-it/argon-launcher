'use strict'
// AĞIRLIK 13
const { test, describe, after } = require('node:test')
const assert = require('node:assert/strict')
const { useSession, closeSession, sleep, until } = require('./lib/session')
const { scenario, startBot, caughtErrors } = require('./lib/scene')
const { joinPlayer } = require('./lib/players')
const { createProxy } = require('./lib/proxy')

after(closeSession)

const STATS = ['crystalsPlaced', 'crystalsBroken', 'anchorsBlown', 'meleeHits', 'applesEaten', 'pearlsThrown', 'totemsUsed', 'deaths', 'ticks', 'thinkMs']

/** Botun araya giren aracı üzerinden bağlandığı sahne; koparmak ve geciktirmek için. */
function proxied (ping = 0) {
  const proxies = []
  return {
    via: async server => {
      const proxy = createProxy({ host: server.host, port: server.port, ping })
      proxies.push(proxy)
      return { host: '127.0.0.1', port: await proxy.listen() }
    },
    cut: () => proxies[0].cut(),
    close: () => proxies.forEach(proxy => proxy.close())
  }
}

describe('bağlantı', { concurrency: true }, () => {
  scenario('bağlanır, hazır olur, çağrılmadan kimseye saldırmaz', {}, async ({ crystal, referee, dummy, events }) => {
    assert.equal(crystal.skill, 'orta')
    for (const key of STATS) assert.equal(typeof crystal.stats[key], 'number', `stats.${key} sayı değil`)
    await sleep(2500)
    assert.equal(referee.clicks, 0, 'fight() çağrılmadan tıkladı')
    assert.equal(dummy.damage, 0)
    assert.equal(events.ready, 1)
  })

  const wire = proxied()
  scenario('bağlantı kopunca döner ve dövüşü sürdürür', { via: wire.via, dummyTotems: 20 }, async scene => {
    const { crystal, dummy, events, names } = scene
    crystal.fight(names.dummy)
    await until(() => dummy.damage > 0, 15_000, 'kopmadan önce kuklaya vuramadı')
    const old = crystal.bot
    wire.cut()
    await until(() => events.end === 1, 3000, '"end" olayı gelmedi')
    await until(() => events.ready === 2, 15_000, 'yeniden bağlanmadı')
    assert.notEqual(crystal.bot, old, '.bot yenilenmedi')
    dummy.damage = 0
    await until(() => dummy.damage > 0, 15_000, 'döndükten sonra dövüşü sürdürmedi')
    wire.close()
  })

  scenario('sunucu atınca döner', {}, async ({ server, crystal, events, names }) => {
    // aynı adla ikinci giriş: her sunucu eskisini atar (/kick deneme sunucusunda yok)
    const twin = await joinPlayer(server, names.bot)
    await until(() => events.end === 1, 3000, 'atıldığını fark etmedi')
    twin.quit()
    await until(() => events.ready === 2, 15_000, 'yeniden bağlanmadı')
    await sleep(500)
    assert.equal(crystal.bot.username, names.bot)
  })

  test('sunucu kapalıyken çökmez, açılınca bağlanır', { timeout: 60_000 }, async t => {
    const { server, cmd } = await useSession()
    const probe = createProxy({ host: server.host, port: server.port })
    const port = await probe.listen()
    probe.close()
    const { crystal, events, logs } = startBot({ host: '127.0.0.1', port }, { username: `Erken${port}` })
    const proxy = createProxy({ host: server.host, port: server.port })
    t.after(() => {
      crystal.quit()
      proxy.close()
    })
    await until(() => logs.length > 0, 5000, 'bağlanamadığını yazmadı')
    await sleep(500)
    assert.equal(events.ready, 0)
    await proxy.listen(port)
    await until(() => events.ready === 1, 30_000, () => `bağlanmadı; günlük: ${logs.slice(-3).join(' | ')}`)
    assert.match(await cmd('list'), new RegExp(`Erken${port}`))
    assert.deepEqual(caughtErrors(logs), [])
  })

  scenario('quit() sonrası bir daha dönmez', {}, async ({ cmd, crystal, events, names }) => {
    crystal.quit()
    await until(() => events.end === 1, 3000, '"end" olayı gelmedi')
    await sleep(7000)
    assert.equal(events.ready, 1, 'quit() sonrası yeniden bağlandı')
    assert.equal(events.end, 1)
    assert.doesNotMatch(await cmd('list'), new RegExp(names.bot))
  })

  const cut = proxied()
  scenario('reconnect kapalıysa kopunca durur', { via: cut.via, bot: { reconnect: false } }, async ({ events }) => {
    cut.cut()
    await until(() => events.end === 1, 3000, '"end" olayı gelmedi')
    await sleep(7000)
    assert.equal(events.ready, 1, 'reconnect kapalıyken bağlandı')
    cut.close()
  })
})
