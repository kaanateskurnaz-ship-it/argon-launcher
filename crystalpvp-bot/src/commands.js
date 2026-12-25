'use strict'
const { SKILLS } = require('./skill')

const LEVELS = Object.keys(SKILLS).join(', ')

/** Sahibin sohbetten verdiği emirler; her biri sahibine yazılacak cevabı döndürür. */
const COMMANDS = {
  baslat (crystal, sender, name) {
    if (!name) {
      crystal.fight()
      return 'Başladım: en yakın oyuncuyla dövüşüyorum.'
    }
    const player = Object.keys(crystal.bot.players).find(p => p.toLowerCase() === name.toLowerCase())
    if (!player) return `${name} adında bir oyuncu görmüyorum.`
    if (player === crystal.bot.username) return 'Kendimle dövüşemem.'
    crystal.fight(player)
    return `Başladım: ${player} ile dövüşüyorum.`
  },
  dur (crystal) {
    crystal.pause()
    return 'Durdum. Sürdürmek için !devam yaz.'
  },
  devam (crystal) {
    crystal.resume()
    return 'Devam ediyorum.'
  },
  seviye (crystal, sender, name) {
    if (!name) return `Seviyem ${crystal.skill}. Seçenekler: ${LEVELS}.`
    return crystal.setSkill(name) ? `Seviyem artık ${crystal.skill}.` : `Böyle bir seviye yok. Seçenekler: ${LEVELS}.`
  },
  kit (crystal, sender) {
    return {
      item: 'Kitler verildi.',
      command: 'Operatör değilim, yalnız kendi kit komutumu yazdım.',
      none: 'Kit veremem: ne operatörüm ne de kit komutum ayarlı.'
    }[crystal.kit(sender)]
  },
  cik (crystal) {
    // cevap gitsin, sonra çık
    setTimeout(() => crystal.quit(), 100)
    return 'Çıkıyorum.'
  }
}

/** Mesaj bir emirse yapıp cevabı döndürür; değilse null. */
function runCommand (crystal, sender, text) {
  const [word, ...args] = text.trim().split(/\s+/)
  if (!word.startsWith('!')) return null
  const name = word.slice(1).toLowerCase().replace('ş', 's').replace('ç', 'c').replace('ı', 'i')
  if (!Object.hasOwn(COMMANDS, name)) return `Bilmediğim komut. Komutlar: ${Object.keys(COMMANDS).map(c => `!${c}`).join(' ')}`
  return COMMANDS[name](crystal, sender, args[0])
}

/**
 * Sohbeti eklentiyle biçimlenen sunucularda satırdan gönderen ve emir: "[Rütbe] Ali » !dur", "[Ali -> ben] !dur".
 * Ad satırın başında olmalı; başkası mesajının içine yazarak emir veremez.
 */
function parseLine (line, owners) {
  const match = /^(?:\[[^\]]*\]\s*)*<?(\w+)>?\s*[:»>›→|]*\s*(!\S.*)$/.exec(line) ?? /^\[?\s*(\w+)\s*(?:->|→|»)\s*\w+\s*\]?\s*:?\s*(!\S.*)$/.exec(line)
  return match && owners.includes(match[1].toLowerCase()) ? { sender: match[1], text: match[2] } : null
}

module.exports = { runCommand, parseLine }
