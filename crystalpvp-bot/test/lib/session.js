'use strict'
const path = require('node:path')
const { monitorEventLoopDelay } = require('node:perf_hooks')
const { openServer, prepareWorld, rconOf } = require('./server')

const sleep = ms => new Promise(resolve => setTimeout(resolve, ms))

/** Koşul sağlanana dek bekler; süre dolarsa neyin beklendiğini yazan hata verir. */
async function until (condition, ms, what) {
  const end = Date.now() + ms
  for (;;) {
    const value = await condition()
    if (value) return value
    if (Date.now() > end) throw new Error(`${(ms / 1000).toFixed(0)} sn içinde olmadı: ${typeof what === 'function' ? what() : what}`)
    await sleep(25)
  }
}

/** calistir.js bu satırları özete koyar. */
const note = text => console.log(`NOT: ${text}`)

const HEAVY_STALL = 200
const loop = monitorEventLoopDelay({ resolution: 10 })

let session = null

/** Test dosyasının sunucusu. calistir.js açtıysa ona bağlanır, dosya tek başına koşuluyorsa kendisi açar. */
function useSession () {
  session ??= (async () => {
    const server = await openServer(console.log)
    if (!process.env.TEST_KOSUCUSU) await prepareWorld(server)
    const cmd = await rconOf(server)
    loop.enable()
    return {
      server,
      cmd,
      async close () {
        cmd.close()
        await server.close()
      }
    }
  })()
  return session
}

async function closeSession () {
  const slow = loop.percentile(99) / 1e6
  if (slow > HEAVY_STALL) note(`${path.basename(process.argv[1])} süreci yük altında takıldı (${slow.toFixed(0)} ms); bu dosyanın süreye bağlı sonuçları güvenilmez`)
  await (await session)?.close()
}

module.exports = { useSession, closeSession, sleep, until, note }
