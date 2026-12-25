'use strict'
const mineflayer = require('mineflayer')
const { VERSION } = require('./server')

const JOIN_TIMEOUT = 15_000
const PROTECTION = 'protection:4,unbreaking:3,mending:1'
const TOOL = 'unbreaking:3,mending:1'

/** Düz bir Mineflayer oyuncusu. Kendi kendine bir şey yapmaz; aldığı hasarı, patlayan totemi ve ölümü sayar. */
async function joinPlayer (server, username) {
  const bot = mineflayer.createBot({
    host: server.host, port: server.port, username, auth: 'offline', version: VERSION, viewDistance: 4, checkTimeoutInterval: 60_000
  })
  let leaving = false
  const quit = () => {
    // kapanan bağlantıyı yeniden kapatmak süreci 30 saniye ayakta tutar
    if (!leaving && !bot._client.ended) bot.quit()
    leaving = true
  }
  const player = { bot, username, damage: 0, deaths: 0, pops: 0, lastHurt: 0, quit }
  let health = 20
  bot.on('health', () => {
    if (bot.health < health) {
      player.damage += health - bot.health
      player.lastHurt = Date.now()
    }
    health = bot.health
  })
  bot.on('death', () => { player.deaths++ })
  bot._client.on('entity_status', p => { if (p.entityStatus === 35 && p.entityId === bot.entity?.id) player.pops++ })
  await new Promise((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error(`${username} sunucuya giremedi`)), JOIN_TIMEOUT)
    bot.once('spawn', () => {
      clearTimeout(timer)
      // Mineflayer 26.1'in hazır hızını 8000'e böler, kukla vuruşla savrulmaz; onunkinden sonra düzeltilir
      bot._client.on('entity_velocity', p => {
        if (p.entityId === bot.entity.id) bot.entity.velocity.set(p.velocity.x, p.velocity.y, p.velocity.z)
      })
      resolve()
    })
    bot.once('kicked', reason => reject(new Error(`${username} atıldı: ${JSON.stringify(reason)}`)))
    bot.on('error', e => reject(new Error(`${username}: ${e.message}`)))
  })
  return player
}

/** Bota da kuklaya da verilen zırh ve eşyalar. totems: sol eldeki dahil. */
const ARMOR = [
  ['armor.head', `netherite_helmet[enchantments={${PROTECTION}}]`],
  ['armor.chest', `netherite_chestplate[enchantments={${PROTECTION}}]`],
  ['armor.legs', `netherite_leggings[enchantments={blast_protection:4,${TOOL}}]`],
  ['armor.feet', `netherite_boots[enchantments={${PROTECTION},feather_falling:4}]`]
]
const HOTBAR = [
  ['hotbar.0', `netherite_sword[enchantments={sharpness:5,${TOOL}}]`],
  ['hotbar.1', 'end_crystal 64'],
  ['hotbar.2', 'obsidian 64'],
  ['hotbar.3', 'respawn_anchor 64'],
  ['hotbar.4', 'glowstone 64'],
  ['hotbar.5', 'golden_apple 64'],
  ['hotbar.6', 'ender_pearl 16'],
  ['hotbar.8', `netherite_pickaxe[enchantments={efficiency:5,${TOOL}}]`]
]

function totemSlots (count) {
  return ['weapon.offhand', 'hotbar.7', ...Array.from({ length: 27 }, (_, i) => `inventory.${i}`)]
    .slice(0, count).map(slot => [slot, 'totem_of_undying'])
}

const replace = (name, items) => items.map(([slot, item]) => `item replace entity ${name} ${slot} with ${item}`)

/** Çantayı boşaltır, canı ve açlığı doldurur, hayatta kalma kipine alır. */
const reset = name => [
  `gamemode survival ${name}`, `clear ${name}`, `effect clear ${name}`,
  `effect give ${name} instant_health 1 10`, `effect give ${name} saturation 1 20`
]

const fullKit = (name, totems = 1) => replace(name, [...ARMOR, ...HOTBAR, ...totemSlots(totems)])
const armorKit = (name, totems = 0) => replace(name, [...ARMOR, ...totemSlots(totems)])

/**
 * Komutu gerçek istemci gibi yollar. Mineflayer imzasız yollar; sunucu o zaman /msg'yi gönderenin kimliği olmadan iletir,
 * ikisi alıcıya ayrı paketlerle ulaşır.
 */
function commandLikeVanilla (bot, command) {
  bot._client.write('chat_command_signed', {
    command, timestamp: BigInt(Date.now()), salt: 0n, argumentSignatures: [], messageCount: 0, acknowledged: Buffer.alloc(3), checksum: 0
  })
}

module.exports = { commandLikeVanilla, joinPlayer, reset, replace, fullKit, armorKit, ARMOR, HOTBAR, totemSlots }
