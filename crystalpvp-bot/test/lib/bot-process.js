'use strict'
const { EventEmitter, once } = require('node:events')
const { fork } = require('node:child_process')
const path = require('node:path')

/**
 * Crystal botu ayrı süreçte: ölçümde botlar birbirinin tick'ini yavaşlatmaz.
 * Olaylar: ready, death, pop, end, crash (yakalanmayan hata metni).
 */
class BotProcess extends EventEmitter {
  #child
  #waiting = new Map()
  #nextId = 1

  static async start (server, options) {
    const bot = new BotProcess()
    bot.username = options.username
    bot.#child = fork(path.join(__dirname, 'bot-worker.js'), [], { execArgv: ['--expose-gc'] })
    bot.#child.on('message', message => bot.#receive(message))
    bot.#child.on('exit', code => {
      bot.exited = true
      for (const { reject } of bot.#waiting.values()) reject(new Error(`${bot.username} süreci kapandı (kod ${code})`))
      bot.#waiting.clear()
      if (code) bot.emit('crash', bot.crash ?? `süreç ${code} koduyla kapandı`)
    })
    const ready = once(bot, 'ready', { signal: AbortSignal.timeout(20_000) })
    const crashed = once(bot, 'crash').then(([text]) => { throw new Error(`${bot.username} çöktü: ${text}`) })
    crashed.catch(() => {})
    const { host, port } = server
    await bot.#ask('start', { server: { host, port }, options })
    await Promise.race([ready, crashed])
    return bot
  }

  #receive ({ id, event, crash, value, error }) {
    if (event) this.emit(event)
    else if (crash) this.crash = crash
    else {
      const { resolve, reject } = this.#waiting.get(id)
      this.#waiting.delete(id)
      if (error) reject(new Error(error))
      else resolve(value)
    }
  }

  #ask (action, data = {}) {
    if (this.exited) return Promise.reject(new Error(`${this.username} süreci kapalı`))
    return new Promise((resolve, reject) => {
      const id = this.#nextId++
      this.#waiting.set(id, { resolve, reject })
      this.#child.send({ id, action, ...data })
    })
  }

  fight (name) { return this.#ask('call', { method: 'fight', args: [name] }) }
  pause () { return this.#ask('call', { method: 'pause', args: [] }) }
  resume () { return this.#ask('call', { method: 'resume', args: [] }) }
  mark () { return this.#ask('mark') }
  report () { return this.#ask('report') }

  async quit () {
    if (this.exited) return
    const exit = once(this.#child, 'exit')
    await this.#ask('call', { method: 'quit', args: [] }).catch(() => {})
    setTimeout(() => this.#child.connected && this.#child.disconnect(), 200)
    await exit
  }
}

module.exports = { BotProcess }
