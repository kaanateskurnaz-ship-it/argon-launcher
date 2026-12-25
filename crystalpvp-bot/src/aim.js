'use strict'
const { DEG, wrap, clamp, anglesTo } = require('./geometry')

/** Fare bir adımda başı bu kadar çevirir (derece, %100 hassasiyet). */
const MOUSE_STEP = 0.15
/** Elin titremesi bir tick'ten ötekine bu oranda sürer. */
const SWAY_KEPT = 0.6

const gaussian = () => clamp(Math.sqrt(-2 * Math.log(1 - Math.random())) * Math.cos(2 * Math.PI * Math.random()), -3, 3)

/** Başını sınırlı hızla ve seviyeye göre sapmayla çevirir. Bakış, tick'in sonunda sunucuya olduğu gibi gider. */
class Aim {
  constructor (bot) {
    this.bot = bot
    this.swayYaw = 0
    this.swayPitch = 0
    // Mineflayer dönüşü kendi hızıyla sınırlamasın: sınır seviyeden gelir
    bot.physics.yawSpeed = Infinity
    bot.physics.pitchSpeed = Infinity
  }

  /** Sunucuya giden değerler float32'dir. */
  get yaw () {
    return Math.fround((Math.PI - this.bot.entity.yaw) / DEG)
  }

  get pitch () {
    return Math.fround(-this.bot.entity.pitch / DEG)
  }

  at (eye, point, skill) {
    const { yaw, pitch } = anglesTo(eye, point)
    this.rotate(yaw, pitch, skill)
  }

  rotate (yaw, pitch, { turnSpeed, aimError }) {
    const fresh = aimError * Math.sqrt(1 - SWAY_KEPT ** 2)
    this.swayYaw = this.swayYaw * SWAY_KEPT + gaussian() * fresh
    this.swayPitch = this.swayPitch * SWAY_KEPT + gaussian() * fresh * 0.5
    const from = { yaw: (Math.PI - this.bot.entity.yaw) / DEG, pitch: -this.bot.entity.pitch / DEG }
    let turn = wrap(yaw + this.swayYaw - from.yaw)
    let tilt = clamp(pitch + this.swayPitch, -90, 90) - from.pitch
    const length = Math.hypot(turn, tilt)
    if (length > turnSpeed) {
      turn *= turnSpeed / length
      tilt *= turnSpeed / length
    }
    turn = Math.trunc(turn / MOUSE_STEP + Math.sign(turn) * 0.499) * MOUSE_STEP
    tilt = Math.trunc(tilt / MOUSE_STEP + Math.sign(tilt) * 0.499) * MOUSE_STEP
    this.bot.entity.yaw = Math.PI - (from.yaw + turn) * DEG
    this.bot.entity.pitch = -clamp(from.pitch + tilt, -90, 90) * DEG
  }
}

module.exports = { Aim }
