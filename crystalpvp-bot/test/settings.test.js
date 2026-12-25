'use strict'
// AĞIRLIK 3
const { describe, test, before, after } = require('node:test')
const assert = require('node:assert/strict')
const { spawn } = require('node:child_process')
const fs = require('node:fs')
const os = require('node:os')
const path = require('node:path')
const { useSession, closeSession, until } = require('./lib/session')
const { joinPlayer } = require('./lib/players')

const ROOT = path.join(__dirname, '..')
const SAMPLE = JSON.parse(fs.readFileSync(path.join(ROOT, 'ayarlar.ornek.json'), 'utf8'))
const CLOSED_PORT = 1

/**
 * bot.js'yi geçici bir kopyada açar: ayarını kendi yanından okur, kullanıcının dosyasına dokunulmasın.
 * @param settings ayarlar.json'un metni ya da değerleri; verilmezse dosya hiç olmaz
 */
function launch (t, settings) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'crystalpvp-ayar-'))
  for (const name of ['bot.js', 'package.json']) fs.copyFileSync(path.join(ROOT, name), path.join(dir, name))
  for (const name of ['src', 'node_modules']) fs.symlinkSync(path.join(ROOT, name), path.join(dir, name), 'junction')
  // örnekteki 25565'te gerçekten bir sunucu açık olabilir
  fs.writeFileSync(path.join(dir, 'ayarlar.ornek.json'), JSON.stringify({ ...SAMPLE, port: CLOSED_PORT }))
  const file = path.join(dir, 'ayarlar.json')
  if (settings !== undefined) fs.writeFileSync(file, typeof settings === 'string' ? settings : JSON.stringify(settings))

  const child = spawn(process.execPath, ['bot.js'], { cwd: dir })
  const run = { file, child, output: '', code: undefined }
  for (const stream of [child.stdout, child.stderr]) stream.on('data', data => { run.output += data })
  child.on('close', code => { run.code = code })
  t.after(() => {
    child.kill('SIGKILL')
    fs.rmSync(dir, { recursive: true, force: true })
  })
  run.says = (pattern, ms = 10_000) => until(() => pattern.test(run.output), ms, () => `çıktıda ${pattern} yok: ${run.output}`)
  run.exits = (ms = 10_000) => until(() => run.code !== undefined, ms, () => `kapanmadı: ${run.output}`)
  return run
}

describe('ayarlar', { concurrency: true }, () => {
  let session
  before(async () => { session = await useSession() })
  after(closeSession)

  test('ayarlar.json yoksa örnekten oluşturur, sunucu kapalıysa söyleyip bekler', async t => {
    const run = launch(t)
    await run.says(/yeniden denenecek/)
    assert.match(run.output, /ayarlar\.json oluşturuldu/)
    assert.match(run.output, /Bağlantı hatası/)
    assert.equal(JSON.parse(fs.readFileSync(run.file, 'utf8')).port, CLOSED_PORT)
    assert.equal(run.code, undefined, 'beklemeden kapandı')
  })

  test('yanlış ayarı Türkçe açıklar ve kapanır', async t => {
    const cases = [
      ['{ "sunucu": "localhost", }', /ayarlar\.json okunamadı/],
      ['', /ayarlar\.json okunamadı/],
      ['null', /ayarlar\.json/],
      [{ port: '25565' }, /"port"/],
      [{ port: 70_000 }, /"port"/],
      [{ sunucu: '' }, /"sunucu"/],
      [{ giris: 'mojang' }, /"giris"/],
      [{ sahipler: 'Ali' }, /"sahipler"/],
      [{ otoKit: 'evet' }, /"otoKit"/],
      [{ seviye: 'imkansiz' }, /imkansiz/]
    ]
    await Promise.all(cases.map(async ([settings, message]) => {
      const run = launch(t, settings)
      await run.exits()
      assert.equal(run.code, 1, `${JSON.stringify(settings)}: çıkış kodu ${run.code}\n${run.output}`)
      assert.match(run.output, message)
      assert.doesNotMatch(run.output, /\n\s+at /, `${JSON.stringify(settings)}: açıklama yerine istisna yazdı`)
    }))
  })

  const online = async (name, extra) => {
    const { server } = await session
    return { sunucu: server.host, port: server.port, kullaniciAdi: name, otoKit: false, ...extra }
  }
  const id = Date.now().toString(36).slice(-6)
  /** Sunucu çıkışı bir sonraki tick'inde işler. */
  const leaves = name => until(async () => !(await (await session).cmd('list')).includes(name), 2000, `${name} oyunda kaldı`)

  test('oyuna girer, sahibinin !cik emriyle temiz çıkar', async t => {
    const [name, chief] = [`Ayar${id}`, `AyarSahip${id}`]
    // Not Defteri'nin görünmez işareti ve artık bir ayar botu durdurmamalı
    const run = launch(t, '\uFEFF' + JSON.stringify(await online(name, { sahipler: [chief], eskiAyar: 1 })))
    await run.says(/Oyundayım/)
    assert.match(run.output, /"eskiAyar" diye bir ayar yok/)
    const player = await joinPlayer((await session).server, chief)
    t.after(() => player.quit())
    player.bot.chat('!cik')
    await run.exits()
    assert.equal(run.code, 0, run.output)
    await leaves(name)
  })

  test('Ctrl+C ile temiz çıkar', { skip: process.platform === 'win32' && 'Windows başka süreçten Ctrl+C yollatmıyor' }, async t => {
    const name = `Kapat${id}`
    const run = launch(t, await online(name))
    await run.says(/sahibim yok/)
    run.child.kill('SIGINT')
    await run.exits(5000)
    assert.equal(run.code, 0, run.output)
    assert.match(run.output, /Çıkılıyor/)
    await leaves(name)
  })
})
