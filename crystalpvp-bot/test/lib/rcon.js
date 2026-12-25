'use strict'
const net = require('node:net')

// vanilla uzun cevabı 4096 karakterlik parçalara böler
const FRAGMENT = 4096

/** RCON bağlantısı: cmd('komut') cevabın metnini döner. */
async function connectRcon ({ host = '127.0.0.1', port, password }) {
  const socket = net.connect(port, host)
  socket.setNoDelay(true)
  await new Promise((resolve, reject) => {
    socket.once('connect', resolve)
    socket.once('error', e => reject(new Error(`RCON'a bağlanılamadı (${host}:${port}): ${e.message}`)))
  })

  let buffer = Buffer.alloc(0)
  let pending = null
  let nextId = 1
  let queue = Promise.resolve()
  let closed = false

  const finish = id => {
    const { resolve, text } = pending
    pending = null
    resolve({ id, text: text.trim() })
  }
  const fail = () => {
    closed = true
    pending?.reject(new Error('RCON bağlantısı kapandı'))
    pending = null
  }
  socket.on('error', fail)
  socket.on('close', fail)
  socket.on('data', data => {
    buffer = Buffer.concat([buffer, data])
    while (buffer.length >= 4 && buffer.length >= 4 + buffer.readInt32LE(0)) {
      const length = buffer.readInt32LE(0)
      const id = buffer.readInt32LE(4)
      const body = buffer.subarray(12, 4 + length - 2)
      buffer = buffer.subarray(4 + length)
      if (!pending) continue
      const text = body.toString('utf8')
      pending.text += text
      clearTimeout(pending.timer)
      if (text.length !== FRAGMENT) finish(id)
      else pending.timer = setTimeout(finish, 200, id)
    }
  })

  const request = (type, text) => new Promise((resolve, reject) => {
    if (closed) return reject(new Error('RCON bağlantısı kapandı'))
    const body = Buffer.from(text)
    const packet = Buffer.alloc(14 + body.length)
    packet.writeInt32LE(10 + body.length, 0)
    packet.writeInt32LE(nextId++, 4)
    packet.writeInt32LE(type, 8)
    body.copy(packet, 12)
    pending = { resolve, reject, text: '', timer: null }
    socket.write(packet)
  })

  const auth = await request(3, password)
  if (auth.id === -1) throw new Error('RCON şifresi yanlış')

  // vanilla RCON bir pakette tek istek okur; komutlar üst üste gitmesin
  const cmd = text => {
    const result = queue.then(() => request(2, text)).then(r => r.text)
    queue = result.catch(() => {})
    return result
  }
  cmd.all = async list => {
    const out = []
    for (const text of list) out.push(await cmd(text))
    return out
  }
  cmd.close = () => socket.destroy()
  return cmd
}

module.exports = { connectRcon }
