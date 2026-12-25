'use strict'
const { spawn, spawnSync } = require('node:child_process')
const crypto = require('node:crypto')
const fs = require('node:fs')
const net = require('node:net')
const os = require('node:os')
const path = require('node:path')
const { connectRcon } = require('./rcon')

const VERSION = '26.1'
const MANIFEST = 'https://piston-meta.mojang.com/mc/game/version_manifest_v2.json'
const FIRST_PORT = 25630
const BOOT_TIMEOUT = 180_000

const HELP = `Testler için bir Minecraft ${VERSION} sunucusu gerekiyor. Üç yol var:
  1) Açık bir düz dünya sunucusu:  SUNUCU=127.0.0.1:25565  (RCON bir üst portta ve şifresi "test" değilse RCON=port:şifre)
  2) Sunucu açan bir betik:        SUNUCU_BETIGI=/yol/ac.sh
  3) Resmî sunucu:                 MOJANG_EULA=kabul
     Mojang EULA'sını okuyup kabul ediyorsan ver: https://aka.ms/MinecraftEULA
     Sunucu dosyası Mojang'dan indirilir, Java 25 gerekir.
Örnek: MOJANG_EULA=kabul node test/calistir.js`

/** Kullanıcının düzeltebileceği sorun; yığın izi göstermeden yazılır. */
class SetupError extends Error {}

/** Sunucuyu bulur ya da açar: { host, port, rconPort, password, close() } */
async function openServer (log = () => {}) {
  const { SUNUCU, RCON, SUNUCU_BETIGI, MOJANG_EULA } = process.env
  if (SUNUCU) {
    const [host, port] = SUNUCU.split(':')
    if (!host || !Number(port)) throw new SetupError(`SUNUCU "adres:port" olmalı, gelen: ${SUNUCU}`)
    const split = RCON ? RCON.indexOf(':') : -1
    if (RCON && split < 1) throw new SetupError('RCON "port:şifre" olmalı')
    return {
      host,
      port: Number(port),
      rconPort: RCON ? Number(RCON.slice(0, split)) : Number(port) + 1,
      password: RCON ? RCON.slice(split + 1) : 'test',
      close: async () => {}
    }
  }
  if (SUNUCU_BETIGI) return prepared(await startScript(SUNUCU_BETIGI, log))
  if (MOJANG_EULA === 'kabul') return prepared(await startOfficial(log))
  throw new SetupError(HELP)
}

/** Kapanış garantisi: süreç nasıl biterse bitsin açtığımız sunucu açık kalmaz. */
function prepared (server) {
  const kill = server.kill
  const onSignal = () => process.exit(130)
  process.on('exit', kill)
  process.once('SIGINT', onSignal)
  process.once('SIGTERM', onSignal)
  server.close = async () => {
    process.off('exit', kill)
    process.off('SIGINT', onSignal)
    process.off('SIGTERM', onSignal)
    kill()
    // zamanlayıcı bilerek süreci ayakta tutar: yoksa Node kapanışı beklemeden çıkar
    let timer
    await Promise.race([server.exited, new Promise(resolve => { timer = setTimeout(resolve, 10_000) })])
    clearTimeout(timer)
  }
  return server
}

async function startScript (script, log) {
  if (!fs.existsSync(script)) throw new SetupError(`SUNUCU_BETIGI bulunamadı: ${script}`)
  const port = await freePort()
  const file = path.join(os.tmpdir(), `crystalpvp-sunucu-${port}.log`)
  fs.rmSync(file, { force: true })
  log(`Sunucu açılıyor (${path.basename(script)}, port ${port})`)
  const server = launch(path.resolve(script), [String(port), file], {})
  const readLog = () => {
    const own = fs.existsSync(file) ? fs.readFileSync(file, 'utf8') : ''
    return own + server.output()
  }
  await waitBoot(server, () => readLog().includes('SUNUCU HAZIR'), readLog, file)
  return { host: '127.0.0.1', port, rconPort: port + 1, password: 'test', ...server }
}

async function startOfficial (log) {
  const dir = path.join(os.tmpdir(), 'crystalpvp-bot-sunucu')
  const { jar, java } = await downloadOfficial(dir, log)
  const command = findJava(java)
  const port = await freePort()
  const password = crypto.randomBytes(12).toString('hex')
  for (const name of fs.readdirSync(dir)) {
    if (name.startsWith('dunya')) fs.rmSync(path.join(dir, name), { recursive: true, force: true })
  }
  // yalnız kullanıcı MOJANG_EULA=kabul verdiyse buraya gelinir
  fs.writeFileSync(path.join(dir, 'eula.txt'), 'eula=true\n')
  fs.writeFileSync(path.join(dir, 'server.properties'), Object.entries({
    'server-ip': '127.0.0.1',
    'server-port': port,
    'online-mode': false,
    'enforce-secure-profile': false,
    'enable-rcon': true,
    'rcon.port': port + 1,
    'rcon.password': password,
    'broadcast-rcon-to-ops': false,
    'level-name': `dunya-${port}`,
    'level-type': 'minecraft\\:flat',
    'generate-structures': false,
    'spawn-protection': 0,
    gamemode: 'survival',
    difficulty: 'normal',
    'max-players': 100,
    'view-distance': 8,
    'simulation-distance': 8,
    'pause-when-empty-seconds': 0,
    'sync-chunk-writes': false
  }).map(([key, value]) => `${key}=${value}\n`).join(''))
  log(`Resmî ${VERSION} sunucusu açılıyor (port ${port})`)
  const server = launch(command, ['-Xmx2G', '-jar', jar, 'nogui'], { cwd: dir })
  await waitBoot(server, () => server.output().includes('RCON running on'), server.output, path.join(dir, 'logs', 'latest.log'))
  return { host: '127.0.0.1', port, rconPort: port + 1, password, ...server }
}

/** Mojang'ın sürüm listesinden sunucu dosyasını indirir; daha önce indirdiyse özetini doğrulayıp onu kullanır. */
async function downloadOfficial (dir, log = () => {}, manifestUrl = MANIFEST) {
  const manifest = await fetchOk(manifestUrl).then(r => r.json())
  const entry = manifest.versions.find(v => v.id === VERSION)
  if (!entry) throw new SetupError(`Mojang'ın sürüm listesinde ${VERSION} yok`)
  const info = await fetchOk(entry.url).then(r => r.json())
  const { url, sha1, size } = info.downloads.server
  const jar = path.join(dir, `server-${VERSION}.jar`)
  const java = info.javaVersion?.majorVersion ?? 25
  if (fs.existsSync(jar) && sha1Of(fs.readFileSync(jar)) === sha1) return { jar, java }

  log(`Resmî sunucu indiriliyor (${Math.round(size / 1e6)} MB)`)
  const data = Buffer.from(await fetchOk(url).then(r => r.arrayBuffer()))
  if (sha1Of(data) !== sha1) throw new SetupError('İndirilen sunucu dosyası bozuk (özeti tutmuyor), yeniden dene')
  fs.mkdirSync(dir, { recursive: true })
  fs.writeFileSync(jar, data)
  return { jar, java }
}

async function fetchOk (url) {
  let response
  try {
    response = await fetch(url)
  } catch (e) {
    throw new SetupError(`İndirilemedi: ${url} (${e.cause?.message ?? e.message})`)
  }
  if (!response.ok) throw new SetupError(`İndirilemedi: ${url} (HTTP ${response.status})`)
  return response
}

const sha1Of = data => crypto.createHash('sha1').update(data).digest('hex')

function findJava (needed) {
  const candidates = [process.env.JAVA_HOME && path.join(process.env.JAVA_HOME, 'bin', 'java'), 'java'].filter(Boolean)
  const found = []
  for (const command of candidates) {
    const { stderr } = spawnSync(command, ['-version'], { encoding: 'utf8' })
    const major = Number(/version "(\d+)/.exec(stderr ?? '')?.[1])
    if (major >= needed) return command
    if (major) found.push(major)
  }
  throw new SetupError(`Minecraft ${VERSION} sunucusu Java ${needed} ister, ${found.length ? `bulunan: Java ${found.join(', ')}` : 'Java bulunamadı'}. JAVA_HOME ile yolunu gösterebilirsin.`)
}

function launch (command, args, options) {
  const windows = process.platform === 'win32'
  // ayrı süreç grubu: betik java'yı alt süreç olarak açsa da birlikte kapanır
  const child = spawn(command, args, { ...options, detached: !windows, stdio: ['ignore', 'pipe', 'pipe'] })
  let output = ''
  const collect = data => { output = (output + data).slice(-200_000) }
  child.stdout.on('data', collect)
  child.stderr.on('data', collect)
  let alive = true
  const exited = new Promise(resolve => {
    child.once('error', e => {
      output += e.message
      alive = false
      resolve()
    })
    child.once('exit', () => {
      alive = false
      resolve()
    })
  })
  const kill = () => {
    if (!alive || !child.pid) return
    try {
      if (windows) child.kill()
      else process.kill(-child.pid, 'SIGTERM')
    } catch {}
  }
  child.unref()
  child.stdout.unref()
  child.stderr.unref()
  return { exited, kill, output: () => output, alive: () => alive }
}

async function waitBoot (server, ready, readLog, file) {
  const end = Date.now() + BOOT_TIMEOUT
  while (!ready()) {
    if (!server.alive() || Date.now() > end) {
      server.kill()
      const tail = readLog().trim().split('\n').slice(-12).join('\n')
      throw new SetupError(`Sunucu açılamadı. Günlük: ${file}\n${tail}`)
    }
    await new Promise(resolve => setTimeout(resolve, 100))
  }
}

/** Kendisi ve bir üstü (RCON) boş olan ilk port. */
async function freePort () {
  for (let port = FIRST_PORT; port < FIRST_PORT + 200; port += 2) {
    if (await isFree(port) && await isFree(port + 1)) return port
  }
  throw new SetupError('Boş port bulunamadı')
}

function isFree (port) {
  return new Promise(resolve => {
    const probe = net.createServer()
    probe.once('error', () => resolve(false))
    probe.listen(port, '127.0.0.1', () => probe.close(() => resolve(true)))
  })
}

const rconOf = server => connectRcon({ host: server.host, port: server.rconPort, password: server.password }).catch(e => {
  throw new SetupError(`${e.message}\nserver.properties içinde enable-rcon=true, rcon.port ve rcon.password olmalı; testlere RCON=port:şifre ile bildir.`)
})

/** Testlerin dayandığı dünya kurallarını koyar; düz dünya değilse durur. */
async function prepareWorld (server) {
  const cmd = await rconOf(server)
  try {
    await cmd('forceload add 0 0')
    let ground
    for (let i = 0; i < 100; i++) {
      ground = await cmd('execute if block 0 -64 0 bedrock if block 0 -62 0 dirt if block 0 -60 0 air')
      if (!/not loaded/i.test(ground)) break
      await new Promise(resolve => setTimeout(resolve, 100))
    }
    await cmd('forceload remove 0 0')
    if (!/passed/i.test(ground)) {
      throw new SetupError('Bu sunucu düz (superflat) dünya değil. Testler araziyi değiştirir, yalnız düz dünyada çalışır.')
    }
    await cmd.all([
      'gamerule spawn_mobs false',
      'gamerule advance_weather false',
      'gamerule show_advancement_messages false',
      'gamerule keep_inventory false',
      'gamerule pvp true',
      'difficulty normal',
      'scoreboard objectives add arena dummy'
    ])
  } finally {
    cmd.close()
  }
}

module.exports = { openServer, prepareWorld, rconOf, downloadOfficial, SetupError, VERSION }
