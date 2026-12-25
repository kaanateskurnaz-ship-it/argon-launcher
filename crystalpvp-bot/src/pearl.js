'use strict'
const { DEG } = require('./geometry')

const SPEED = 1.5
const GRAVITY = 0.03
const DRAG = 0.99
/** İnci hedefin en çok bu kadar altına ya da üstüne varabilir. */
const MAX_ERROR = 1

/**
 * Ender incisi için, yolu açık en düz yörüngenin pitch açısı; menzil dışındaysa null.
 * @param run atan kişinin hedefe doğru hızı (blok/tick); inci onu da taşır
 */
function pearlPitch (view, eye, to, run) {
  const from = { x: eye.x, y: eye.y - 0.1, z: eye.z }
  const range = Math.hypot(to.x - from.x, to.z - from.z)
  const shots = []
  for (let pitch = 40; pitch >= -60; pitch--) {
    const path = flight(pitch, range, run)
    const error = path ? Math.abs(from.y + path.at(-1).up - to.y) : Infinity
    if (error < MAX_ERROR) shots.push({ pitch, path, error })
  }
  const at = ({ along, up }) => [from.x + (to.x - from.x) * along / range, from.y + up, from.z + (to.z - from.z) * along / range]
  // hedefin yanındaki son adım yere değebilir
  const open = ({ path }) => path.slice(1, -1).every((point, i) => view.clear(...at(path[i]), ...at(point)))
  return shots.sort((a, b) => a.error - b.error).find(open)?.pitch ?? null
}

/** Bu açıyla atılan incinin, bu uzaklığa varana dek izlediği yol: [{ along, up }]; varamıyorsa null. */
function flight (pitch, range, run) {
  let vx = SPEED * Math.cos(pitch * DEG) + run
  let vy = -SPEED * Math.sin(pitch * DEG)
  const path = [{ along: 0, up: 0 }]
  for (let t = 0; t < 120; t++) {
    vy = (vy - GRAVITY) * DRAG
    vx *= DRAG
    const { along, up } = path.at(-1)
    if (along + vx >= range) return [...path, { along: range, up: up + vy * (range - along) / vx }]
    path.push({ along: along + vx, up: up + vy })
  }
  return null
}

module.exports = { pearlPitch }
