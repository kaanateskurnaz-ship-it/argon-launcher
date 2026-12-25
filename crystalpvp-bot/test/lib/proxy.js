'use strict'
const net = require('node:net')

/** Sunucunun önüne geçen TCP aracısı. ping: gidiş-dönüşe eklenen süre (ms). */
function createProxy ({ host = '127.0.0.1', port, ping = 0 }) {
  const pairs = new Set()

  const pipe = (from, to) => {
    const queue = []
    let timer = null
    const flush = () => {
      timer = null
      const now = performance.now()
      while (queue.length && queue[0].at <= now + 0.5) {
        const { data } = queue.shift()
        if (data === null) to.end()
        else if (to.writable) to.write(data)
      }
      if (queue.length) timer = setTimeout(flush, Math.max(1, queue[0].at - now))
    }
    const push = data => {
      queue.push({ at: performance.now() + ping / 2, data })
      if (ping === 0) flush()
      else timer ??= setTimeout(flush, ping / 2)
    }
    from.on('data', push)
    from.on('end', () => push(null))
  }

  const server = net.createServer(client => {
    const upstream = net.connect(port, host)
    const pair = { client, upstream }
    pairs.add(pair)
    for (const socket of [client, upstream]) {
      socket.setNoDelay(true)
      socket.on('error', () => {
        client.destroy()
        upstream.destroy()
      })
      socket.on('close', () => { if (client.destroyed && upstream.destroyed) pairs.delete(pair) })
    }
    pipe(client, upstream)
    pipe(upstream, client)
  })

  return {
    listen: (at = 0) => new Promise((resolve, reject) => {
      server.once('error', reject)
      server.listen(at, '127.0.0.1', () => resolve(server.address().port))
    }),
    /** Bağlantıları koparır; aracı açık kalır. */
    cut () {
      for (const { client, upstream } of [...pairs]) {
        client.destroy()
        upstream.destroy()
      }
    },
    close () {
      this.cut()
      server.close()
    }
  }
}

module.exports = { createProxy }
