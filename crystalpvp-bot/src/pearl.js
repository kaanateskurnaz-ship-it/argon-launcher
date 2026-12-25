'use strict'
const { DEG } = require('./geometry')

const SPEED = 1.5
const GRAVITY = 0.03
const DRAG = 0.99

/**
 * Ender incisi için en düz yörüngenin pitch açısı; menzil dışındaysa null.
 * @param run atan kişinin hedefe doğru hızı (blok/tick); inci onu da taşır
 */
function pearlPitch (from, to, run) {
  const range = Math.hypot(to.x - from.x, to.z - from.z)
  let best = 1
  let bestPitch = null
  for (let pitch = 30; pitch >= -45; pitch -= 0.5) {
    const error = Math.abs(from.y - 0.1 + heightAt(pitch, range, run) - to.y)
    if (error < best) {
      best = error
      bestPitch = pitch
    }
  }
  return bestPitch
}

/** Bu açıyla atılan inci, bu uzaklığa vardığında atıldığı yerin ne kadar üstünde olur. */
function heightAt (pitch, range, run) {
  let vx = SPEED * Math.cos(pitch * DEG) + run
  let vy = -SPEED * Math.sin(pitch * DEG)
  let x = 0
  let y = 0
  for (let t = 0; t < 120; t++) {
    vy = (vy - GRAVITY) * DRAG
    vx *= DRAG
    if (x + vx >= range) return y + vy * (range - x) / vx
    x += vx
    y += vy
  }
  return -Infinity
}

module.exports = { pearlPitch }
