'use strict'
// AĞIRLIK 7
const { test, after } = require('node:test')
const assert = require('node:assert/strict')
const { Vec3 } = require('vec3')
const { useSession, closeSession, sleep, until } = require('./lib/session')
const { createArena } = require('./lib/arena')
const { joinPlayer, reset, replace } = require('./lib/players')
const { Referee } = require('./lib/referee')

after(closeSession)

test('hakem: temiz tık geçer, her hile yakalanır', { timeout: 40_000 }, async t => {
  const { server, cmd } = await useSession()
  const arena = await createArena(cmd, { floor: 'obsidian', radius: 8 })
  const name = `Hile${arena.slot}`
  const other = await joinPlayer(server, `Hedef${arena.slot}`)
  const player = await joinPlayer(server, name)
  t.after(async () => {
    player.quit()
    other.quit()
    await arena.clear()
  })
  const { bot } = player
  bot._client.setMaxListeners(0)
  await cmd.all([
    ...reset(name), ...reset(other.username),
    `effect give ${name} resistance infinite 4 true`,
    `effect give ${other.username} resistance infinite 4 true`,
    ...replace(name, [['hotbar.0', 'netherite_sword'], ['hotbar.1', 'end_crystal 64'], ['hotbar.2', 'obsidian 64'], ['hotbar.3', 'golden_apple 8']])
  ])
  const block = (x, y, z) => bot.blockAt(new Vec3(arena.x + x, arena.y + y, arena.z + z))
  const target = () => bot.players[other.username].entity
  const chest = () => target().position.offset(0, 1.2, 0)
  const nextTick = () => new Promise(resolve => bot.once('physicsTick', resolve))
  const hold = slot => bot.setQuickBarSlot(slot)

  /** Orta seviyenin dönüş hızıyla noktaya bakar. */
  async function turnTo (x, y, z) {
    const to = new Vec3(arena.x + x, arena.y + y, arena.z + z).minus(bot.entity.position.offset(0, 1.62, 0))
    const yaw = Math.atan2(-to.x, -to.z)
    const pitch = Math.atan2(to.y, Math.hypot(to.x, to.z))
    for (let left = 1; left > 0; left--) {
      const dYaw = Math.atan2(Math.sin(yaw - bot.entity.yaw), Math.cos(yaw - bot.entity.yaw))
      const dPitch = pitch - bot.entity.pitch
      const steps = Math.max(1, Math.ceil(Math.hypot(dYaw, dPitch) / 0.4))
      bot.look(bot.entity.yaw + dYaw / steps, bot.entity.pitch + dPitch / steps, true)
      await nextTick()
      if (steps > 1) left++
    }
  }

  /** Botu z kadar güneye koyup hakemi temiz sayfayla başlatır, işi yaptırır, ihlalleri döner. */
  async function check (skill, z, act) {
    // önceki vuruş hedefi savurmuş olabilir
    await arena.tp(other.username, 0.5, 0, 0.5)
    await arena.tp(name, 0.5, 0, z, 180, 0)
    const placed = () => Math.abs(arena.rel(bot.entity.position).z - z) < 0.01 && target() && Math.abs(arena.rel(target().position).z - 0.5) < 0.01
    await until(placed, 3000, 'bot ya da hedef yerine geçmedi')
    await sleep(150)
    const referee = new Referee(skill).watch(bot)
    await nextTick()
    await act()
    await bot.waitForTicks(2)
    return referee
  }
  const rules = referee => [...new Set(referee.violations.map(v => v.rule))].sort()
  const caught = (referee, ...expected) => assert.deepEqual(rules(referee), expected.sort(), referee.summary())

  await t.test('temiz vuruş, blok, crystal ve elma', async () => {
    const referee = await check('orta', 3.2, async () => {
      hold(0)
      bot.lookAt(chest(), true)
      bot.attack(target())
      await bot.waitForTicks(5)
      hold(2)
      await turnTo(1.5, 0, 2.5)
      await bot._genericPlace(block(1, -1, 2), new Vec3(0, 1, 0), { forceLook: 'ignore', swingArm: 'right' })
      await until(() => block(1, 0, 2).name === 'obsidian', 1000, 'obsidyen konmadı')
      await bot.waitForTicks(4)
      hold(1)
      await turnTo(1.5, 1, 2.5)
      const crystal = await bot._placeEntityWithOptions(block(1, 0, 2), new Vec3(0, 1, 0), { forceLook: 'ignore' })
      await bot.waitForTicks(5)
      hold(3)
      bot.activateItem()
      await bot.waitForTicks(4)
      bot.deactivateItem()
      await bot.waitForTicks(4)
      hold(0)
      await turnTo(1.5, 2, 2.5)
      bot.attack(crystal)
    })
    caught(referee)
    assert.equal(referee.clicks, 5, referee.summary())
  })

  await arena.set(1, 0, 2, 'air')

  await t.test('menzil dışı vuruş ve blok', async () => {
    caught(await check('usta', 4.3, () => {
      bot.lookAt(chest(), true)
      bot.attack(target())
    }), 'range')
    caught(await check('usta', 6.5, async () => {
      hold(2)
      await bot._genericPlace(block(0, -1, 1), new Vec3(0, 1, 0), { forceLook: true })
    }), 'range')
  })

  await t.test('duvar ve başka varlık arkası', async () => {
    await arena.fill(-1, 0, 2, 1, 2, 2, 'stone')
    caught(await check('usta', 3.4, () => {
      bot.lookAt(chest(), true)
      bot.attack(target())
    }), 'sight')
    await arena.fill(-1, 0, 2, 1, 2, 2, 'air')
    await cmd(`summon end_crystal ${arena.at(0.5, 0, 2.1)}`)
    caught(await check('usta', 3.45, async () => {
      bot.lookAt(chest(), true)
      bot.attack(target())
    }), 'sight')
    await cmd(`kill @e[type=end_crystal,x=${arena.x},y=${arena.y},z=${arena.z},distance=..12]`)
  })

  await t.test('bakmadan ya da bakışı yollamadan tıklama', async () => {
    const lookAway = () => bot.look(Math.PI, 0, true)
    caught(await check('usta', 3, async () => {
      lookAway()
      await bot.waitForTicks(2)
      bot.attack(target())
    }), 'look')
    caught(await check('usta', 3, async () => {
      lookAway()
      await bot.waitForTicks(2)
      bot.lookAt(chest(), true)
      bot.attack(target())
      lookAway()
    }), 'look')
  })

  await t.test('hızlı tık, hızlı dönüş, yerken vurma', async () => {
    caught(await check('orta', 3, async () => {
      bot.lookAt(chest(), true)
      bot.attack(target())
      await nextTick()
      bot.attack(target())
    }), 'rate')
    caught(await check('orta', 3, () => { bot.look(Math.PI, 0, true) }), 'turn')
    caught(await check('usta', 3, async () => {
      hold(3)
      bot.lookAt(chest(), true)
      bot.activateItem()
      await bot.waitForTicks(4)
      bot.attack(target())
      bot.deactivateItem()
    }), 'eating')
  })

  await t.test('rakibin crystal\'ine insanüstü tepki', async () => {
    caught(await check('kolay', 3, async () => {
      await turnTo(2.5, 1, 1.5)
      const spawned = new Promise(resolve => bot.once('entitySpawn', resolve))
      cmd(`summon end_crystal ${arena.at(2.5, 0, 1.5)}`)
      const crystal = await spawned
      await nextTick()
      bot.attack(crystal)
    }), 'reaction')
  })
})
