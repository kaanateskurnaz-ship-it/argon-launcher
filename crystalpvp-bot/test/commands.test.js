'use strict'
// AĞIRLIK 16
const { describe, after } = require('node:test')
const assert = require('node:assert/strict')
const { closeSession, sleep, until } = require('./lib/session')
const { scenario } = require('./lib/scene')
const { commandLikeVanilla } = require('./lib/players')

after(closeSession)

const owner = slot => `Sahip${slot}`

/** Sahibi belli bir bot; sahne kurulmadan adı bilinmediği için sahip listesi canlı bir dizidir. */
function owned (options = {}) {
  const owners = []
  return { ...options, bot: { owners, ...options.bot }, build: async arena => { owners.push(owner(arena.slot)) } }
}

describe('komutlar', { concurrency: true }, () => {
  scenario('sahibinin komutlarını dinler', owned({ dummyTotems: 20 }), async ({ join, arena, crystal, dummy, referee, events, names }) => {
    const { bot: chief } = await join(owner(arena.slot))

    chief.chat('!seviye zor')
    await until(() => crystal.skill === 'zor', 3000, '!seviye zor çalışmadı')
    chief.chat('!seviye imkansiz')
    await sleep(500)
    assert.equal(crystal.skill, 'zor', 'olmayan seviye kabul edildi')
    referee.setSkill('zor')

    commandLikeVanilla(chief, `msg ${names.bot} !baslat ${names.dummy}`)
    await until(() => dummy.damage > 0, 15_000, '/msg ile !baslat çalışmadı')

    chief.chat('!dur')
    await sleep(1000)
    const clicks = referee.clicks
    await sleep(1500)
    assert.equal(referee.clicks, clicks, '!dur sonrası tıklamaya devam etti')

    chief.chat('!devam')
    await until(() => referee.clicks > clicks, 10_000, '!devam çalışmadı')

    chief.chat('!cik')
    await until(() => events.end === 1, 3000, '!cik çalışmadı')
    await sleep(6000)
    assert.equal(events.ready, 1, '!cik sonrası geri geldi')
  })

  scenario('imzasız gelen /msg de dinlenir', owned(), async ({ join, arena, crystal, names }) => {
    const { bot: chief } = await join(owner(arena.slot))
    // imzaları söken sunucularda sahibin fısıltısı böyle görünür
    chief.chat(`/msg ${names.bot} !seviye zor`)
    await until(() => crystal.skill === 'zor', 3000, 'imzasız /msg işlenmedi')
  })

  scenario('sahibi olmayan komut veremez', owned(), async ({ join, arena, crystal, referee, dummy, events, names }) => {
    const { bot: stranger } = await join(`Yabanci${arena.slot}`)
    const chief = owner(arena.slot)
    const tries = [
      '!seviye usta', `!baslat ${names.dummy}`, `/msg ${names.bot} !baslat ${names.dummy}`, `/msg ${names.bot} !seviye usta`,
      // sahibin ağzından yazılmış gibi görünen satırlar
      `<${chief}> !baslat ${names.dummy}`, `/me <${chief}> !seviye usta`, `/msg ${names.bot} ${chief} whispers to you: !seviye usta`,
      `${chief}: !cik`, '!kit', '!cik', `/msg ${names.bot} !cik`
    ]
    for (const text of tries) {
      stranger.chat(text)
      // vanilla hızlı yazanı atar
      await sleep(350)
    }
    commandLikeVanilla(stranger, `msg ${names.bot} !seviye usta`)
    await sleep(1000)
    assert.equal(crystal.skill, 'orta', 'yabancı seviyeyi değiştirdi')
    assert.equal(referee.clicks, 0, 'yabancı dövüş başlattı')
    assert.equal(dummy.damage, 0)
    assert.equal(events.end, 0, 'yabancı botu çıkardı')
    assert.equal(stranger.inventory.items().length, 0, 'yabancıya kit verildi')
  })

  scenario('!baslat isimsizken en yakına saldırır, anlamsız komut botu bozmaz', owned({ dummyTotems: 20 }), async ({ join, arena, dummy, crystal, events }) => {
    const { bot: chief } = await join(owner(arena.slot))
    for (const text of ['!', '!!!', '!baslat ' + 'a'.repeat(60), '!seviye', '!dur dur dur', '!devam', '!bilinmeyen']) {
      chief.chat(text)
      await sleep(350)
    }
    await arena.tp(chief.username, 0.5, 0, 200)
    await sleep(300)
    chief.chat('!baslat')
    await until(() => dummy.damage > 0, 15_000, 'isimsiz !baslat en yakındaki kuklaya saldırmadı')
    assert.equal(events.end, 0)
    assert.ok(crystal.bot.entity)
  })
})
