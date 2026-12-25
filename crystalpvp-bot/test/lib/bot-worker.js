'use strict'
// Crystal botunu kendi sürecinde koşturur; bot-process.js açar.
const { monitorEventLoopDelay } = require('node:perf_hooks')
const { startBot } = require('./scene')

const loop = monitorEventLoopDelay({ resolution: 10 })
let running = null

const report = () => {
  const { crystal, referee, events, logs } = running
  global.gc?.()
  return {
    stats: { ...crystal.stats },
    events: { ...events },
    logs: logs.slice(-10),
    referee: { summary: referee.summary(), violations: referee.violations.length, clicks: referee.clicks, idleTicks: referee.longestIdle },
    health: crystal.bot?.health,
    // olay döngüsünün takılması; ölçücünün kendi 10 ms adımı düşülür
    stallMs: Math.max(0, loop.max / 1e6 - 10),
    heapMb: process.memoryUsage().heapUsed / 1e6
  }
}

const actions = {
  start ({ server, options }) {
    running = startBot(server, options)
    for (const name of ['ready', 'death', 'pop', 'end']) running.crystal.on(name, () => process.send({ event: name }))
    loop.enable()
  },
  call: ({ method, args }) => { running.crystal[method](...args) },
  report,
  /** Ölçümü sıfırlar; açılış ve dünya yüklemesi maça yazılmasın. */
  mark () {
    loop.reset()
    running.referee.reset()
  }
}

process.on('message', async ({ id, action, ...data }) => {
  try {
    process.send({ id, value: await actions[action](data) })
  } catch (e) {
    process.send({ id, error: e.stack })
  }
})
process.on('uncaughtExceptionMonitor', e => process.send({ crash: e.stack ?? String(e) }))
process.on('disconnect', () => process.exit())
