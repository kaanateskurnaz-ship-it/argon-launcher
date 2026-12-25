'use strict'
/**
 * Bütün testler:   node test/calistir.js
 * Ada göre seçme:  node test/calistir.js duvar      (birkaçı: "duvar|lav")
 * Uzun dayanıklılık (3 dk): node test/calistir.js soak
 */
const fs = require('node:fs')
const path = require('node:path')
const { run } = require('node:test')
const { openServer, prepareWorld, rconOf, SetupError } = require('./lib/server')

const PROCESSES = 3
const SHORT_SOAK = 25

const seconds = ms => `${(ms / 1000).toFixed(1).replace('.', ',')} sn`

async function main () {
  // yarıda kalan koşu başarılı görünmesin
  process.exitCode = 1
  const filter = process.argv.slice(2).join(' ').trim()
  const long = /soak/i.test(filter)
  if (!long) process.env.SOAK_SANIYE ??= String(SHORT_SOAK)

  const booted = performance.now()
  const server = await openServer(text => console.log(text))
  await prepareWorld(server)
  console.log(`Sunucu hazır (${seconds(performance.now() - booted)}), testler başlıyor`)
  Object.assign(process.env, {
    SUNUCU: `${server.host}:${server.port}`, RCON: `${server.rconPort}:${server.password}`, TEST_KOSUCUSU: '1'
  })

  const started = performance.now()
  const results = await runTests(filter)
  const took = performance.now() - started
  report(results, { filter, long, took, load: await serverLoad(server) })
  await server.close()
  if (results.pass.length && !results.fail.length) process.exitCode = 0
}

/** Dosyalar en çok 3 süreçte koşar; dosya içindeki testler aynı anda, her biri kendi arenasında. */
async function runTests (filter) {
  const files = fs.readdirSync(__dirname).filter(name => name.endsWith('.test.js')).map(name => path.join(__dirname, name))
  // uzun süren dosya sona kalıp koşuyu uzatmasın
  const weight = name => fs.readFileSync(name, 'utf8').match(/AĞIRLIK (\d+)/)?.[1] ?? 0
  files.sort((a, b) => weight(b) - weight(a))
  const pattern = filter && new RegExp(filter.replace(/[.*+?^${}()[\]\\]/g, '\\$&'), 'i')
  const stream = run({ files, concurrency: PROCESSES, ...(pattern && { testNamePatterns: [pattern] }) })

  const results = { pass: [], fail: [], skip: [], notes: [] }
  // olaylar alttan üste gelir: altında test bitmemiş olan yapraktır
  const below = []
  const collect = kind => data => {
    const { nesting, name, details, skip } = data
    const parent = below[nesting + 1] > 0
    below[nesting + 1] = 0
    below[nesting] = (below[nesting] ?? 0) + 1
    const group = parent || details.type === 'suite'
    if (kind === 'pass' && (group || name.endsWith('.test.js'))) return
    // grubun kendi hatası yoksa altındakiler zaten yazıldı
    if (kind === 'fail' && parent && details.error?.failureType === 'subtestsFailed') return
    results[skip !== undefined ? 'skip' : kind].push(data)
    progress(results)
  }
  // dosya hiç yüklenemezse nedeni yalnız burada görünür
  const stderr = {}
  stream.on('test:stderr', ({ file, message }) => { stderr[file] = ((stderr[file] ?? '') + message).slice(-4000) })
  stream.on('test:pass', collect('pass'))
  stream.on('test:fail', collect('fail'))
  stream.on('test:stdout', ({ message }) => {
    for (const line of message.split('\n')) if (line.startsWith('NOT: ')) results.notes.push(line.slice(5))
  })
  await new Promise((resolve, reject) => {
    stream.on('end', resolve)
    stream.on('error', reject)
    stream.resume()
  })
  for (const data of results.fail) {
    if (data.name.endsWith('.test.js')) data.output = stderr[data.name] ?? stderr[data.file]
  }
  return results
}

function progress ({ pass, fail, skip }) {
  if (process.stdout.isTTY) process.stdout.write(`\r${pass.length} geçti, ${fail.length} kaldı, ${skip.length} atlandı `)
}

async function serverLoad (server) {
  try {
    const cmd = await rconOf(server)
    const text = await cmd('tick query')
    cmd.close()
    return Number(/P95: ([\d.]+)/.exec(text)?.[1])
  } catch {
    return NaN
  }
}

function report ({ pass, fail, skip, notes }, { filter, long, load, took }) {
  if (process.stdout.isTTY) process.stdout.write('\r')
  // aynı nedenle kalanlar (örn. hiç yüklenemeyen dosyalar) tek başlıkta toplanır
  const causes = Map.groupBy(fail, ({ details, output }) => {
    const cause = details.error?.cause
    const text = output ?? (typeof cause === 'object' ? cause.message : cause) ?? details.error?.message ?? 'neden bilinmiyor'
    return String(text).split('\n').filter(line => line.trim() && !/^\s+at |^node:|^\s+throw |^\s+\^/.test(line)).slice(0, 10).map(line => `       ${line}`).join('\n')
  })
  for (const [text, tests] of causes) {
    console.log(`\nKALDI  ${tests.map(({ name, details }) => `${path.basename(name)} (${seconds(details.duration_ms)})`).join('\n       ')}\n${text}`)
  }
  for (const { name, skip: reason } of skip) console.log(`\nATLANDI  ${name}: ${reason || 'nedeni yazılmamış'}`)
  for (const note of notes) console.log(`\nNot: ${note}`)

  const total = pass.length + fail.length + skip.length
  if (!total) {
    console.log(`"${filter}" adına uyan test yok`)
    return
  }
  console.log(`\n${total} test: ${pass.length} geçti, ${fail.length} kaldı, ${skip.length} atlandı. Süre ${seconds(took)}.`)
  if (filter) console.log(`Yalnız "${filter}" adına uyanlar koşuldu.`)
  else if (!long) console.log(`Dayanıklılık testi kısa koşuldu (${process.env.SOAK_SANIYE} sn); 3 dakikalığı: node test/calistir.js soak`)
  if (load > 45) console.log(`Uyarı: sunucu zorlandı (tick ${load} ms); süreye bağlı sonuçlar güvenilmez.`)
}

main().catch(e => {
  console.error(e instanceof SetupError ? e.message : e)
  process.exit(1)
})
