'use strict'

const SPACING = 400
const COLUMNS = 100
const MARGIN = 8
const CEILING = 12
/** Düz dünyada ayağın bastığı kot. */
const FEET = -60

/**
 * Başka hiçbir testin göremeyeceği uzaklıkta bir alan. Koordinatlar arenanın ortasına göredir; y=0 zeminin üstü.
 * floor: zemin bloğu; radius: ortadan kenara blok sayısı.
 */
async function createArena (cmd, { floor = 'stone', radius = 16 } = {}) {
  // sayaç sunucuda durur: aynı anda koşan süreçler de aynı yeri almaz
  const slot = Number(/now (\d+)/.exec(await cmd('scoreboard players add #slot arena 1'))?.[1])
  if (!slot) throw new Error('Arena numarası alınamadı (scoreboard "arena" yok mu?)')
  const x = 10_000 + SPACING * (slot % COLUMNS)
  const z = 10_000 + SPACING * (Math.floor(slot / COLUMNS) % COLUMNS)
  const reach = radius + MARGIN
  const chunks = `${x - reach} ${z - reach} ${x + reach} ${z + reach}`
  await cmd(`forceload add ${chunks}`)

  const layer = (y1, y2, block) => cmd(`fill ${x - reach} ${y1} ${z - reach} ${x + reach} ${y2} ${z + reach} ${block}`)
  for (let i = 0; /not loaded/i.test(await cmd(`execute if block ${x - reach} -64 ${z - reach} air if block ${x + reach} -64 ${z + reach} air`)); i++) {
    if (i > 100) throw new Error('Arena yüklenmedi')
    await new Promise(resolve => setTimeout(resolve, 50))
  }

  const arena = {
    slot,
    x,
    z,
    y: FEET,
    /** Bloğun dünyadaki koordinatı, komutlara yazılacak biçimde. */
    at: (dx, dy, dz) => `${x + dx} ${FEET + dy} ${z + dz}`,
    async fill (x1, y1, z1, x2, y2, z2, block) {
      const text = await cmd(`fill ${arena.at(x1, y1, z1)} ${arena.at(x2, y2, z2)} ${block}`)
      if (!/filled|No blocks/i.test(text)) throw new Error(`Arena kurulamadı: ${text}`)
    },
    set: (dx, dy, dz, block) => arena.fill(dx, dy, dz, dx, dy, dz, block),
    // tam sayı yazılırsa oyun 0,5 ekler
    tp: (name, dx, dy, dz, yaw = 0, pitch = 0) =>
      cmd(`tp ${name} ${(x + dx).toFixed(3)} ${(FEET + dy).toFixed(3)} ${(z + dz).toFixed(3)} ${yaw} ${pitch}`),
    respawnAt: (name, dx, dy, dz) => cmd(`spawnpoint ${name} ${arena.at(Math.floor(dx), dy, Math.floor(dz))}`),
    /** Dünyadaki konumun arenaya göre hali. */
    rel: position => position.offset(-x, -FEET, -z),
    async clear () {
      await cmd(`kill @e[type=!player,x=${x - reach},y=-64,z=${z - reach},dx=${2 * reach},dy=60,dz=${2 * reach}]`)
      await layer(FEET, FEET + CEILING, 'air')
      await layer(-61, -61, 'grass_block')
      await layer(-63, -62, 'dirt')
      await layer(-64, -64, 'bedrock')
      await cmd(`forceload remove ${chunks}`)
    }
  }
  await layer(-61, -61, floor)
  return arena
}

module.exports = { createArena, FEET }
