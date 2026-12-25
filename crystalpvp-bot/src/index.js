'use strict'
const { EventEmitter } = require('node:events')
const mineflayer = require('mineflayer')
const { Brain } = require('./brain')
const { SKILLS, skillName } = require('./skill')
const { kitCommands } = require('./kit')
const { Rounds } = require('./rounds')
const { runCommand, parseLine } = require('./commands')

/** Yeniden bağlanmadan önceki bekleme (ms); her başarısız denemede iki katına çıkar. */
const FIRST_WAIT = 5_000
const LONGEST_WAIT = 60_000
/** Bundan kısa süren oturum başarılı sayılmaz: aynı adla iki bot birbirini atıp durmasın. */
const STABLE_SESSION = 30_000
/** Dirildikten sonra kit istemeden önce beklenecek süre (ms). */
const RESPAWN_PAUSE = 300

const FEATURES = ['crystal', 'obsidian', 'anchor', 'melee', 'totem', 'apple', 'pearl', 'armor', 'hotbar', 'move', 'path', 'dig', 'tower', 'escape']

class CrystalBot extends EventEmitter {
  #options
  #level
  #order = { fighting: false, paused: false, opponent: null }
  #owners
  #itemCommand = null
  #wait = FIRST_WAIT
  #timer = null
  #closing = false
  #logged = new Set()
  #rounds

  constructor (options) {
    super()
    this.#options = options
    this.#level = skillName(options.skill)
    if (!this.#level) throw new Error(`Bilinmeyen seviye: ${options.skill}. Seçenekler: ${Object.keys(SKILLS).join(', ')}`)
    this.#owners = options.owners.map(name => name.toLowerCase())
    /** Mineflayer botu; yeniden bağlanınca değişir. */
    this.bot = null
    this.features = Object.fromEntries(FEATURES.map(name => [name, true]))
    this.stats = {
      crystalsPlaced: 0,
      crystalsBroken: 0,
      anchorsBlown: 0,
      meleeHits: 0,
      applesEaten: 0,
      pearlsThrown: 0,
      totemsUsed: 0,
      deaths: 0,
      /** Son !baslat'tan beri alınan ve verilen turlar. */
      wins: 0,
      losses: 0,
      ticks: 0,
      /** Düşünmeye giden toplam süre; ortalaması thinkMs / ticks. */
      thinkMs: 0,
      maxThinkMs: 0
    }
    this.#rounds = new Rounds(this.stats, (name, text) => this.bot?.whisper(name, text), name => this.#equip(name))
    this.#connect()
  }

  get skill () {
    return this.#level
  }

  /** Böyle bir seviye yoksa false. */
  setSkill (name) {
    const level = skillName(name)
    if (level) this.#level = level
    return level !== null
  }

  /** Bu oyuncuyla, isim verilmezse hep en yakın oyuncuyla dövüşür; skor sıfırdan başlar. */
  fight (name = null) {
    this.#rounds.reset()
    this.#order.opponent = name
    this.#order.fighting = true
    this.#order.paused = false
  }

  pause () {
    this.#order.paused = true
  }

  /** Durduysa sürdürür, tur arası molayı da bitirir. */
  resume () {
    this.#rounds.resume()
    this.#order.paused = false
  }

  /** Oyundan çıkar ve bir daha bağlanmaz. */
  quit () {
    if (this.#closing) return
    this.#closing = true
    clearTimeout(this.#timer)
    if (this.bot) this.bot.quit()
    else this.emit('end', 'çıkıldı', false)
  }

  /**
   * Operatörse kendine (ve verilen oyunculara) kiti verir, değilse kendi kit komutunu yazar.
   * @returns 'item' | 'command' | 'none'
   */
  kit (...others) {
    const { bot } = this
    for (const name of others) this.#rounds.wantsKit(name)
    if (this.#itemCommand) {
      bot.chat(`/clear ${bot.username}`)
      for (const name of [bot.username, ...others]) this.#equip(name)
      return 'item'
    }
    if (!this.#options.kitCommand) return 'none'
    bot.chat(this.#options.kitCommand)
    return 'command'
  }

  /** Oyuncuya kit takar; operatör değilse bir şey yapmaz. */
  #equip (name) {
    if (!this.#itemCommand) return
    for (const command of kitCommands(name)) this.bot.chat(`/${command.replace(/^item/, this.#itemCommand)}`)
  }

  #log (text) {
    this.#options.log(text)
  }

  /** Aynı hatayı her tick yeniden yazmaz. */
  #complain (where, error) {
    const text = `${where}: ${error?.stack ?? error}`
    if (this.#logged.has(text)) return
    this.#logged.add(text)
    this.#log(`Hata (${text})`)
  }

  #guard (where, work) {
    try {
      return work()
    } catch (error) {
      this.#complain(where, error)
    }
  }

  #connect () {
    const { host, port, username, auth, version } = this.#options
    const startedAt = Date.now()
    let bot
    try {
      bot = mineflayer.createBot({
        host,
        port,
        username,
        auth,
        version,
        viewDistance: 6,
        hideErrors: true,
        logErrors: false,
        onMsaCode: ({ user_code: code, verification_uri: uri }) => this.#log(`Microsoft girişi: ${uri} adresini aç, ${code} kodunu yaz.`)
      })
    } catch (error) {
      this.#ended(null, error.message, startedAt)
      return
    }
    this.bot = bot
    this.#itemCommand = null
    bot.on('error', error => this.#log(`Bağlantı hatası: ${error.code ?? error.message}`))
    bot.on('kicked', reason => this.#log(`Sunucu attı: ${plain(reason)}`))
    bot.once('end', reason => this.#ended(bot, reason, startedAt))
    bot.once('inject_allowed', () => this.#guard('başlangıç', () => this.#play(bot)))
  }

  #ended (bot, reason, startedAt) {
    if (this.bot !== bot) return
    this.bot = null
    const again = this.#options.reconnect && !this.#closing
    this.emit('end', reason, again)
    if (!again) return
    if (Date.now() - startedAt > STABLE_SESSION) this.#wait = FIRST_WAIT
    this.#log(`Bağlantı koptu (${reason}). ${this.#wait / 1000} saniye sonra yeniden denenecek.`)
    this.#timer = setTimeout(() => this.#connect(), this.#wait)
    this.#wait = Math.min(this.#wait * 2, LONGEST_WAIT)
  }

  #play (bot) {
    const { stats, features } = this
    const crystal = this
    const brain = new Brain(bot, {
      features,
      stats,
      order: this.#order,
      rounds: this.#rounds,
      get skill () { return SKILLS[crystal.#level] }
    })
    let ready = false
    let dead = false

    const think = () => {
      const start = performance.now()
      this.#guard('tick', () => brain.tick())
      const spent = performance.now() - start
      stats.ticks++
      stats.thinkMs += spent
      stats.maxThinkMs = Math.max(stats.maxThinkMs, spent)
    }
    this.#beforeEachTick(bot, brain, () => {
      // can bilinmeden başlamaz: ölüyken çıkan oyuncu ölü olarak girer
      if (dead || !(bot.health > 0)) return
      if (!ready) {
        ready = true
        if (this.#options.autoKit) this.#guard('kit', () => this.kit())
        this.emit('ready')
      }
      think()
    })
    bot.on('death', () => {
      dead = true
      if (!ready) return
      stats.deaths++
      if (this.#order.fighting && !this.#order.paused) this.#guard('tur', () => this.#rounds.died())
      this.emit('death')
    })
    bot.on('spawn', () => {
      if (!dead) return
      dead = false
      if (this.#options.autoKit) setTimeout(() => { if (this.bot === bot) this.#guard('kit', () => this.kit()) }, RESPAWN_PAUSE)
    })
    bot._client.on('entity_status', ({ entityId, entityStatus }) => {
      if (entityStatus !== 35 || entityId !== bot.entity?.id) return
      stats.totemsUsed++
      this.emit('pop')
    })
    bot._client.on('declare_commands', ({ nodes, rootIndex }) => {
      const names = nodes[rootIndex].children.map(i => nodes[i].extraNodeData?.name)
      const command = ['item', 'minecraft:item'].find(name => names.includes(name)) ?? null
      const granted = command && !this.#itemCommand
      this.#itemCommand = command
      // operatörlük oyuna girdikten sonra verildi
      if (granted && ready && this.#options.autoKit) this.#guard('kit', () => this.kit())
    })
    this.#listen(bot)
  }

  /**
   * Düşünme, tick'in hareketi hesaplanmadan önce çalışır: vanilla istemcide de tıklar son gönderilen konumdan yapılır,
   * yürüyüş aynı tick'in bakışını kullanır.
   */
  #beforeEachTick (bot, brain, work) {
    const { physics } = bot
    const { simulatePlayer } = physics
    physics.simulatePlayer = (state, world) => {
      this.#guard('tick', work)
      state.yaw = bot.entity.yaw
      state.pitch = bot.entity.pitch
      state.vel = bot.entity.velocity.clone()
      state.control = brain.controls(state.control)
      return simulatePlayer(state, world)
    }
  }

  #listen (bot) {
    const obey = (sender, text) => this.#guard('komut', () => {
      const reply = this.#owners.includes(sender?.toLowerCase()) ? runCommand(this, sender, text) : null
      if (reply && this.bot === bot) bot.whisper(sender, reply)
    })
    bot._client.on('playerChat', ({ sender, plainMessage, senderName, formattedMessage }) => {
      // imzasız mesajda (profileless_chat) gönderen numarası olmaz, ad ve metin hazır biçimlenmiş gelir
      if (sender) obey(bot.uuidToUsername[sender], plainMessage ?? '')
      else this.#guard('sohbet', () => obey(plain(senderName), plain(formattedMessage)))
    })
    bot.on('messagestr', (text, position) => {
      const line = position === 'system' ? parseLine(text, this.#owners) : null
      if (line) obey(line.sender, line.text)
    })
  }
}

/** Sunucunun metin bileşenini (JSON ya da NBT) düz yazıya çevirir. */
function plain (component) {
  let value = component
  if (typeof value === 'string') {
    try {
      value = JSON.parse(value)
    } catch {
      return value
    }
  }
  if (value === null || typeof value !== 'object') return String(value)
  if (value.type === 'compound' || value.type === 'list') return plain(value.type === 'list' ? value.value.value : value.value)
  if (Array.isArray(value)) return value.map(plain).join('')
  const text = typeof value.text === 'object' ? plain(value.text.value) : value.text
  const key = typeof value.translate === 'object' ? value.translate.value : value.translate
  return [text ?? key ?? '', value.extra ? plain(value.extra) : ''].join('')
}

/**
 * Crystal PvP botunu oluşturup hemen bağlar. fight() ya da sahibinin !baslat emri gelene dek kimseye saldırmaz.
 * Olaylar: 'ready' (oyunda, her bağlantıda), 'death', 'pop' (kendi totemi patladı), 'end' (bağlantı bitti; ikinci değer yeniden bağlanıp bağlanmayacağı).
 */
function createCrystalBot ({
  host = 'localhost', port = 25565, username, auth = 'offline', version = '26.1', skill = 'orta', owners = [], autoKit = true, kitCommand = '',
  reconnect = true, log = console.log
}) {
  return new CrystalBot({ host, port, username, auth, version, skill, owners, autoKit, kitCommand, reconnect, log })
}

module.exports = { createCrystalBot }
