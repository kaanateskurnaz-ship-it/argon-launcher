'use strict'
const { clamp, distance } = require('./geometry')

/** 26.1'in patlama hasarı (ServerExplosion, Player.hurtServer, CombatRules). */
const CRYSTAL = 6
const ANCHOR = 5

/** Gövdenin patlamayı gören oranı. */
function exposure (view, center, box) {
  const stepX = 1 / ((box[3] - box[0]) * 2 + 1)
  const stepY = 1 / ((box[4] - box[1]) * 2 + 1)
  const stepZ = 1 / ((box[5] - box[2]) * 2 + 1)
  const offsetX = (1 - Math.floor(1 / stepX) * stepX) / 2
  const offsetZ = (1 - Math.floor(1 / stepZ) * stepZ) / 2
  let seen = 0
  let count = 0
  for (let a = 0; a <= 1; a += stepX) {
    const x = box[0] + a * (box[3] - box[0]) + offsetX
    for (let b = 0; b <= 1; b += stepY) {
      const y = box[1] + b * (box[4] - box[1])
      for (let c = 0; c <= 1; c += stepZ) {
        if (view.clear(x, y, box[2] + c * (box[5] - box[2]) + offsetZ, center.x, center.y, center.z)) seen++
        count++
      }
    }
  }
  return seen / count
}

/** Zırhtan önceki hasar. */
function rawDamage (center, radius, feet, exposed) {
  const far = distance(feet, center) / (2 * radius)
  if (far > 1) return 0
  const power = (1 - far) * exposed
  return (power * power + power) / 2 * 7 * 2 * radius + 1
}

/** Oyuncunun can + absorption'ından ne kadar gideceği. defence: { armor, toughness, protection, resistance }. */
function damageAfterArmor (damage, { armor, toughness, protection, resistance }) {
  const absorbed = clamp(armor - damage / (2 + toughness / 4), armor * 0.2, 20)
  return damage * (1 - absorbed / 25) * Math.max(1 - resistance / 5, 0) * (1 - clamp(protection, 0, 20) / 25)
}

/** Patlama hasarının zorluğa göre hali. */
function scaled (damage, difficulty) {
  switch (difficulty) {
    case 'peaceful': return 0
    case 'easy': return Math.min(damage / 2 + 1, damage)
    case 'hard': return damage * 1.5
    default: return damage
  }
}

module.exports = { CRYSTAL, ANCHOR, exposure, rawDamage, damageAfterArmor, scaled }
