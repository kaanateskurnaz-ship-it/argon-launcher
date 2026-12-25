'use strict'
const fs = require('node:fs')
const path = require('node:path')

const SETTINGS = path.join(__dirname, 'ayarlar.json')
const SAMPLE = path.join(__dirname, 'ayarlar.ornek.json')

/** Ayarın adı → [bot seçeneği, beklenen tür, tür açıklaması] */
const FIELDS = {
  sunucu: ['host', value => typeof value === 'string' && value.trim() !== '', 'bir adres olmalı, örneğin "localhost"'],
  port: ['port', value => Number.isInteger(value) && value > 0 && value < 65536, '1 ile 65535 arasında bir sayı olmalı'],
  kullaniciAdi: ['username', value => typeof value === 'string' && value.trim() !== '', 'botun adı olmalı (microsoft girişinde e-postan)'],
  giris: ['auth', value => ['offline', 'microsoft'].includes(value), '"offline" ya da "microsoft" olmalı'],
  surum: ['version', value => typeof value === 'string', 'tırnak içinde bir sürüm olmalı, örneğin "26.1"'],
  seviye: ['skill', value => typeof value === 'string', '"kolay", "orta", "zor" ya da "usta" olmalı'],
  sahipler: ['owners', value => Array.isArray(value) && value.every(name => typeof name === 'string'), 'oyuncu adları listesi olmalı, örneğin ["Ali"]'],
  otoKit: ['autoKit', value => typeof value === 'boolean', 'true ya da false olmalı'],
  kitKomutu: ['kitCommand', value => typeof value === 'string', 'tırnak içinde bir komut olmalı, örneğin "/kit pvp"']
}

const log = text => console.log(`[${new Date().toLocaleTimeString('tr-TR')}] ${text}`)

function fail (text) {
  log(text)
  process.exit(1)
}

function readSettings () {
  if (!fs.existsSync(SETTINGS)) {
    fs.copyFileSync(SAMPLE, SETTINGS)
    log('ayarlar.json oluşturuldu. Sunucuyu ve adını oraya yaz, sonra botu yeniden başlat; şimdilik örnek ayarlar kullanılıyor.')
  }
  let settings
  try {
    // Not Defteri dosyanın başına görünmez bir işaret (BOM) koyabilir
    settings = JSON.parse(fs.readFileSync(SETTINGS, 'utf8').replace(/^\uFEFF/, ''))
  } catch (error) {
    fail(`ayarlar.json okunamadı, virgülleri ve tırnakları kontrol et: ${error.message}`)
  }
  if (settings === null || typeof settings !== 'object' || Array.isArray(settings)) fail('ayarlar.json { ile başlayıp } ile biten bir ayar listesi olmalı; ayarlar.ornek.json dosyasına bak.')
  const sample = JSON.parse(fs.readFileSync(SAMPLE, 'utf8'))
  const options = {}
  for (const [name, [option, valid, rule]] of Object.entries(FIELDS)) {
    const value = settings[name] ?? sample[name]
    if (!valid(value)) fail(`ayarlar.json: "${name}" ${rule}.`)
    options[option] = value
  }
  for (const name of Object.keys(settings)) if (!FIELDS[name]) log(`ayarlar.json: "${name}" diye bir ayar yok, yok sayıldı.`)
  return options
}

function start () {
  const options = readSettings()
  // modüller yüklenmeden önce ayar hatası görünsün diye burada
  const { createCrystalBot } = require('./src')
  let crystal
  try {
    crystal = createCrystalBot({ ...options, log })
  } catch (error) {
    fail(error.message)
  }
  log(`${options.host}:${options.port} sunucusuna ${options.username} adıyla bağlanılıyor (seviye: ${crystal.skill}).`)
  crystal.on('ready', () => log(options.owners.length
    ? `Oyundayım. Komutlar (sohbet ya da /msg): !baslat [isim] !dur !devam !seviye <ad> !kit !cik. Sahipler: ${options.owners.join(', ')}`
    : 'Oyundayım ama sahibim yok: ayarlar.json içindeki "sahipler" listesine oyundaki adını yaz.'))
  crystal.on('death', () => log('Öldüm, dirilip sürdürüyorum.'))

  let leaving = false
  crystal.on('end', (reason, again) => { if (!again) process.exit(0) })
  const leave = () => {
    // ikinci Ctrl+C beklemeden kapatır
    if (leaving) process.exit(1)
    leaving = true
    log('Çıkılıyor...')
    setTimeout(() => process.exit(0), 3000).unref()
    crystal.quit()
  }
  process.on('SIGINT', leave)
  process.on('SIGTERM', leave)

  // Mineflayer'ın içinde beklenmedik bir paket botu düşürmesin
  const seen = new Set()
  const survive = error => {
    const text = String(error?.stack ?? error)
    if (!seen.has(text)) log(`Beklenmeyen hata: ${text}`)
    seen.add(text)
  }
  process.on('uncaughtException', survive)
  process.on('unhandledRejection', survive)
}

start()
