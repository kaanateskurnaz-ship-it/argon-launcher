'use strict'
// AĞIRLIK 10
const { test, after } = require('node:test')
const assert = require('node:assert/strict')
const v8 = require('node:v8')
const vm = require('node:vm')
const { monitorEventLoopDelay } = require('node:perf_hooks')
const { closeSession, sleep, until, note } = require('./lib/session')
const { createScene, startBot, caughtErrors, num } = require('./lib/scene')
const { reset, fullKit } = require('./lib/players')

after(closeSession)

/** calistir.js bütün testlerle birlikte kısa koşturur; tek başına 3 dakika. */
const SECONDS = Number(process.env.SOAK_SANIYE ?? 180)
const REFILL = 15_000
const MAX_IDLE = 10
const MAX_STALL = 250
const MAX_GROWTH = 40

v8.setFlagsFromString('--expose-gc')
const collect = vm.runInNewContext('gc')
const heap = () => {
  collect()
  return process.memoryUsage().heapUsed / 1e6
}

test(`soak: ${SECONDS} saniye aralıksız dövüş (bellek, istisna, donma)`, { timeout: (SECONDS + 60) * 1000 }, async t => {
  const scene = await createScene({ skill: 'usta', totems: 20, radius: 20, dummy: false })
  const { server, cmd, arena, names } = scene
  const other = `Rakip${arena.slot}`
  const rival = startBot(server, { username: other, skill: 'zor' })
  t.after(async () => {
    rival.crystal.quit()
    await scene.close()
  })
  const errors = []
  process.on('uncaughtExceptionMonitor', e => errors.push(e))

  await until(() => rival.events.ready, 15_000, 'rakip bot hazır olmadı')
  const refill = () => cmd.all([names.bot, other].flatMap(name => [...reset(name), ...fullKit(name, 20)]))
  await arena.respawnAt(other, 0.5, 0, -5.5)
  await refill()
  await arena.tp(other, 0.5, 0, -5.5, 0)
  await sleep(500)

  const bots = [{ name: 'usta', ...scene }, { name: 'zor', ...rival }]
  const loop = monitorEventLoopDelay({ resolution: 10 })
  scene.crystal.fight(other)
  rival.crystal.fight(names.bot)
  for (const { referee } of bots) referee.reset()
  loop.enable()

  const end = Date.now() + SECONDS * 1000
  // açılışta dolan önbellekler sızıntı sayılmasın
  const warmup = Date.now() + Math.min(30_000, SECONDS * 300)
  let baseline = null
  let nextRefill = Date.now() + REFILL
  while (Date.now() < end) {
    await sleep(500)
    if (baseline === null && Date.now() > warmup) {
      baseline = heap()
      loop.reset()
    }
    if (Date.now() > nextRefill) {
      nextRefill += REFILL
      await refill()
    }
  }
  loop.disable()
  const stall = loop.max / 1e6
  const growth = heap() - baseline

  const lines = bots.map(({ name, crystal, referee }) =>
    `${name}: ${crystal.stats.crystalsBroken} crystal, ${crystal.stats.deaths} ölüm, en uzun donma ${num(referee.longestIdle / 20)} sn, düşünme ort. ${(crystal.stats.thinkMs / crystal.stats.ticks).toFixed(2)} ms, ${referee.summary()}`)
  note(`soak ${SECONDS} sn: bellek ${num(growth)} MB büyüdü, en uzun takılma ${num(stall)} ms; ${lines.join('; ')}`)

  assert.equal(errors.length, 0, `yakalanmayan hata: ${errors[0]?.stack}`)
  for (const { name, crystal, referee, events, logs } of bots) {
    assert.deepEqual(caughtErrors(logs), [], `${name} istisna yuttu`)
    assert.equal(events.end, 0, `${name} sunucudan düştü: ${logs.slice(-3).join(' | ')}`)
    assert.ok(crystal.stats.crystalsBroken > SECONDS / 10, `${name} neredeyse hiç dövüşmedi: ${lines.join('; ')}`)
    assert.ok(referee.longestIdle <= MAX_IDLE * 20, `${name} ${num(referee.longestIdle / 20)} saniye donup kaldı`)
    assert.equal(referee.violations.length, 0, `${name}: ${referee.summary()}`)
  }
  assert.ok(stall < MAX_STALL, `süreç ${num(stall)} ms takıldı`)
  assert.ok(growth < MAX_GROWTH, `bellek ${num(growth)} MB büyüdü`)
})
