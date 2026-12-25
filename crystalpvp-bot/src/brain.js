'use strict'
const { bodyBox, grown, overlap, distance, distanceSq, wrap, anglesTo, clamp } = require('./geometry')
const { BlockTable, BlockView } = require('./blocks')
const { Predictor } = require('./predict')
const { Fighters } = require('./fighters')
const { Clicker } = require('./clicker')
const { Aim } = require('./aim')
const { Hands } = require('./hands')
const { Digger, PAUSE } = require('./digger')
const { Mover } = require('./mover')
const { pearlPitch } = require('./pearl')
const { Tactics, crystalBox } = require('./tactics')

const SIGHT = 64
const FIGHT_DISTANCE = 3
const SAFE_DISTANCE = 9
/** Dövüşü ilgilendiren varlıklar bu uzaklıkta aranır. */
const NEARBY = 14
/** Patlayan crystal bu uzaklıktaki öteki crystal'ları patlatmadan yok eder. */
const BLAST_REACH = 12
/** Bu kadar tick tıklayamadığı saldırıyı ya da geçmeyen tehlikeyi beklemeyi IGNORE tick bırakır; yoksa yerinde kilitlenir. */
const MAX_WAIT = 40
const IGNORE = 80
const PEARL_PAUSE = 100
const WEAKNESS = 17
const EYE = 1.62
/** Nişangâhı kesmeyen, blok koymaya engel olmayan varlıklar. */
const LOOSE = /^(item|experience_orb|arrow|spectral_arrow|trident|ender_pearl|snowball|egg|experience_bottle|.*potion|firework_rocket|eye_of_ender|area_effect_cloud|lightning_bolt|marker|.*_display|fishing_bobber|llama_spit|evoker_fangs)$/

const keyOf = (x, y, z) => `${x},${y},${z}`

/** Botun her tick çalışan karar döngüsü: gör, seç, nişan al, tıkla, yürü. */
class Brain {
  /** @param self { skill, features, stats, order } order: { fighting, paused, opponent } */
  constructor (bot, self) {
    this.bot = bot
    this.self = self
    this.ticks = 0
    this.clickTimer = 0
    this.pearlTimer = 0
    this.waitTicks = 0
    this.ignoreTicks = 0
    this.refusals = 0
    this.buildPause = 0
    this.anchorMoodTimer = 0
    this.anchorMood = false
    this.retreating = false
    /** Görülen crystal'lar: varlık numarası → { entity, seen, mine, hitAt } */
    this.crystals = new Map()
    /** Konmuş ama henüz görünmemiş crystal'lar: obsidyenin yeri → son bekleme tick'i */
    this.placed = new Map()
    /** Crystal'ı kabul etmeyen yerler: obsidyenin yeri → yeniden denenecek tick */
    this.avoided = new Map()
    this.blown = null
    this.predictor = new Predictor(bot, (entry, accepted) => this.#onAnswer(entry, accepted))
    this.fighters = new Fighters(bot)
    this.hands = new Hands(bot, self.features)
    this.#listen()
  }

  /** @param Block Mineflayer'ın blok sınıfı; ancak dünya yüklenince elde edilir */
  #wake (Block) {
    this.view = new BlockView(BlockTable.of(this.bot.registry, Block), this.bot.world)
    this.clicker = new Clicker(this.bot, this.view, this.predictor)
    this.aim = new Aim(this.bot)
    this.digger = new Digger(this.bot, this.clicker)
    this.mover = new Mover(this.bot, this.view, this.hands)
  }

  #listen () {
    const { bot } = this
    const { stats } = this.self
    // tablo kurmak uzun sürer; ilk tick'e kalmasın
    bot.once('chunkColumnLoad', corner => BlockTable.of(bot.registry, bot.world.getBlock(corner).constructor))
    bot.on('entitySpawn', entity => {
      if (entity.name !== 'end_crystal') return
      const { x, y, z } = entity.position
      const mine = this.placed.delete(keyOf(Math.floor(x), Math.round(y) - 1, Math.floor(z)))
      if (mine) {
        stats.crystalsPlaced++
        this.refusals = 0
      }
      this.crystals.set(entity.id, { entity, seen: this.ticks, mine, hitAt: -Infinity })
    })
    bot.on('entityGone', entity => {
      const crystal = this.crystals.get(entity.id)
      if (crystal?.hit && this.ticks - crystal.hitAt < this.#answerTicks + 5) stats.crystalsBroken++
      this.crystals.delete(entity.id)
    })
    bot._client.on('explosion', ({ center }) => {
      if (this.blown && distance(center, this.blown) < 0.1) {
        stats.anchorsBlown++
        this.blown = null
      }
    })
    bot._client.on('damage_event', ({ entityId, sourceCauseId, sourceTypeId }) => {
      if (entityId !== bot.entity.id && sourceCauseId - 1 === bot.entity.id && this.fighters.damageTypes[sourceTypeId] === 'player_attack') stats.meleeHits++
    })
    // Mineflayer 26.1'in hız biçimini yanlış ölçekler, bot hiç savrulmazdı
    bot._client.on('entity_velocity', ({ entityId, velocity }) => {
      if (entityId === bot.entity?.id) bot.entity.velocity.set(velocity.x, velocity.y, velocity.z)
    })
    bot._client.on('entity_status', ({ entityId, entityStatus }) => {
      if (entityStatus !== 9 || entityId !== bot.entity.id) return
      if (this.hands.eating) stats.applesEaten++
      this.hands.eating = 0
    })
  }

  /** Yerken adımlar beşte bire iner (LocalPlayer.modifyInput). */
  controls (keys) {
    if (!this.hands.eating) return keys
    const slow = key => keys[key] * 0.2
    return { ...keys, forward: slow('forward'), back: slow('back'), left: slow('left'), right: slow('right'), sprint: false }
  }

  /** Bir tıkın sonucu en geç bu kadar tick içinde görünmeli. */
  get #answerTicks () {
    return Math.ceil(this.predictor.lag) + 3
  }

  tick () {
    const { bot, self } = this
    if (!this.view) this.#wake(bot.blockAt(bot.entity.position).constructor)
    this.ticks++
    this.view.reset(bot.entity.position)
    this.predictor.tick()
    this.me = this.fighters.of(bot.entity)
    this.fighters.tick(this.view, this.ticks)
    for (const timer of ['clickTimer', 'pearlTimer', 'buildPause']) if (this[timer] > 0) this[timer]--
    this.#expire()
    this.hands.tick(self.skill, Math.max(self.skill.clickDelay, 2))
    this.digger.tick()
    this.mover.tick()
    this.mover.pushOut()
    this.#readSpeed()

    const eye = { x: bot.entity.position.x, y: bot.entity.position.y + EYE, z: bot.entity.position.z }
    const foe = self.order.fighting ? this.#findFoe() : null
    if (!foe || self.order.paused) {
      if (!this.mover.escape()) this.mover.rest()
      if (foe) this.aim.at(eye, this.#faceOf(foe), self.skill)
      return
    }
    this.bodies = this.#bodies()
    this.clicker.begin(eye, this.bodies.filter(b => b.solid && b.entity && b.entity !== bot.entity))
    this.bodies = this.bodies.filter(b => !b.leaving)
    this.#fight(foe)
  }

  /** Fizik, hız iksirinin değiştirdiği yürüme hızını başka adla arar; koşmayı kendisi ekler. */
  #readSpeed () {
    const { attributes } = this.bot.entity
    const speed = attributes?.['generic.movement_speed']
    if (speed) attributes['minecraft:movement_speed'] = { value: speed.value, modifiers: speed.modifiers.filter(m => m.uuid !== 'minecraft:sprinting') }
  }

  #expire () {
    for (const [key, until] of this.placed) {
      if (this.ticks <= until) continue
      // görünmeyen bir eşya ya da korumalı bölge; başka yer dene
      this.placed.delete(key)
      this.avoided.set(key, this.ticks + 20)
      this.#answered(false)
    }
    for (const [key, until] of this.avoided) if (this.ticks > until) this.avoided.delete(key)
  }

  #findFoe () {
    const { bot } = this
    const wanted = this.self.order.opponent?.toLowerCase()
    let nearest = null
    for (const { entity, username, gamemode } of Object.values(bot.players)) {
      if (!entity || entity === bot.entity || gamemode === 1 || gamemode === 3) continue
      if (wanted && username.toLowerCase() !== wanted) continue
      if (entity.metadata[9] <= 0 || distanceSq(entity.position, bot.entity.position) > SIGHT ** 2) continue
      if (!nearest || distanceSq(entity.position, bot.entity.position) < distanceSq(nearest.position, bot.entity.position)) nearest = entity
    }
    return nearest && this.fighters.of(nearest)
  }

  #faceOf (foe) {
    const { x, y, z } = foe.position
    return { x, y: y + foe.height - 0.18, z }
  }

  /** Çevrede yer kaplayan her şey; konmuş ama daha görünmemiş crystal'lar da sayılır. */
  #bodies () {
    const { bot } = this
    const bodies = []
    for (const entity of Object.values(bot.entities)) {
      if (!entity.position || distanceSq(entity.position, bot.entity.position) > NEARBY ** 2) continue
      if (entity.type === 'player' && bot.players[entity.username]?.gamemode === 3) continue
      const crystal = this.crystals.get(entity.id)
      const box = crystal ? crystalBox(entity.position)
        : entity.type === 'player' ? this.fighters.of(entity).box
          : bodyBox(entity.position, entity.width ?? 0.6, entity.height ?? 1.8)
      bodies.push({ entity, box, crystal, solid: !LOOSE.test(entity.name ?? ''), leaving: crystal !== undefined && this.#dying(crystal) })
    }
    for (const key of this.placed.keys()) {
      const [x, y, z] = key.split(',').map(Number)
      bodies.push({ box: crystalBox({ x: x + 0.5, y: y + 1, z: z + 0.5 }), solid: true })
    }
    return bodies
  }

  /** Vuruldu, sunucunun yok ettiğini bildirmesi bekleniyor: yerine yenisi konabilir ama o ana dek nişangâhı keser. */
  #dying (crystal) {
    return this.ticks - crystal.hitAt <= this.#answerTicks
  }

  #fight (foe) {
    const { bot, hands, mover, self } = this
    const { skill, features } = self
    if (--this.anchorMoodTimer <= 0) {
      this.anchorMoodTimer = 40 + Math.floor(Math.random() * 40)
      this.anchorMood = Math.random() < skill.anchorChance
    }
    const totem = hands.protected
    const tactics = new Tactics({
      view: this.view,
      clicker: this.clicker,
      fighters: this.fighters,
      skill,
      me: this.me,
      foe,
      crystals: this.bodies.filter(b => b.crystal).map(({ entity, box, crystal }) =>
        ({ entity, box, center: entity.position, ready: crystal.mine || this.ticks - crystal.seen >= skill.reaction })),
      bodies: this.bodies,
      spent: this.avoided,
      ping: this.predictor.ping,
      protected: totem
    })
    // yerken tıklayamaz; altına blok koymak için zıpladıysa önce onu bitirsin
    const rising = mover.building() !== null && !bot.entity.onGround
    let option = hands.eating || rising ? null : tactics.best(this.#abilities())
    const danger = tactics.dangerLoss > 3 ? tactics.danger : null
    const far = distance(foe.position, bot.entity.position)

    const health = this.me.health
    const weak = (!totem && health < 14) || health < 7
    this.retreating = hands.has('apple') && (weak || (this.retreating && health < 14 && !totem))

    const free = !this.retreating && !hands.eating
    if (!free) {
      this.waitTicks = 0
      this.ignoreTicks = 0
    } else if (this.ignoreTicks > 0) {
      this.ignoreTicks--
    } else if ((option || danger) && ++this.waitTicks > MAX_WAIT) {
      this.waitTicks = 0
      this.ignoreTicks = IGNORE
    }
    const stalled = this.ignoreTicks > 0
    if (stalled) option = null

    let clicked = false
    let block
    let pitch
    if (hands.eating) {
      this.aim.at(this.clicker.eye, this.#faceOf(foe), skill)
    } else if (option && (!this.retreating || option.score > 6 || option.kind === 'break')) {
      clicked = this.#perform(option)
      if (clicked) this.waitTicks = 0
    } else if (this.#wantsApple(health) && this.clickTimer === 0 && hands.hold('apple')) {
      this.#eat()
    } else if ((block = mover.digging())) {
      this.#dig(block)
    } else if ((block = mover.building())) {
      this.#raise(block)
    } else if (!this.retreating && far > 10 && (pitch = this.#pearlPitch(foe)) !== null) {
      this.#throwPearl(foe, pitch)
    } else {
      this.aim.at(this.clicker.eye, this.#faceOf(foe), skill)
      if (this.clickTimer === 0) hands.hold('weapon')
    }

    if (features.escape && mover.escape()) return
    if (!features.move) {
      mover.rest()
      return
    }
    if (clicked || !free) {
      mover.forget()
    } else if (option || (danger && !stalled)) {
      mover.busy()
    } else if (features.path && mover.approach(foe.position, this.#earthworks(), this.aim.pitch)) {
      return
    }
    mover.around(foe.position, this.retreating ? SAFE_DISTANCE : FIGHT_DISTANCE, danger)
  }

  /** Eldeki eşyaya, izinlere ve boyuta göre denenebilecek işler. */
  #abilities () {
    const { hands } = this
    const { features } = this.self
    const build = this.buildPause === 0
    const explosive = features.anchor && !/nether/.test(this.bot.game.dimension)
    const anchors = build && explosive && this.anchorMood && hands.has('glowstone')
    return {
      break: features.crystal,
      crystal: build && features.crystal && hands.has('crystal') && this.placed.size === 0,
      base: features.obsidian && hands.has('obsidian'),
      douse: true,
      anchor: anchors && hands.has('anchor'),
      charge: anchors,
      blow: build && explosive,
      melee: features.melee && hands.armed
    }
  }

  /** Yol açmak için yapılabilecek işler. */
  #earthworks () {
    const build = this.buildPause === 0
    const { features } = this.self
    return { build: build && features.tower && this.hands.has('obsidian'), dig: build && features.dig && this.hands.has('pickaxe') }
  }

  /** Nişan alır, nişangâh hedefteyse tıklar; tıkladıysa true. */
  #perform (option) {
    this.aim.at(this.clicker.eye, option.aim, this.self.skill)
    if (this.clickTimer > 0) return false
    const seen = this.clicker.crosshair(this.aim.yaw, this.aim.pitch)
    if (!seen) return false
    const done = option.entity ? seen.entity === option.entity && this.#hit(option) : this.#use(option, seen)
    if (done) this.#clicked()
    return done
  }

  #hit ({ kind, entity }) {
    const { bot, hands } = this
    // zayıflık iksiri altında çıplak el crystal'ı kıramaz
    if (kind === 'break' && bot.entity.effects[WEAKNESS] && !hands.hold('weapon')) return false
    this.clicker.attack(entity)
    hands.swung()
    if (kind === 'melee') {
      this.mover.recoil()
      return true
    }
    this.crystals.get(entity.id).hit = true
    for (const crystal of this.crystals.values()) {
      if (distance(crystal.entity.position, entity.position) <= BLAST_REACH) crystal.hitAt = this.ticks
    }
    return true
  }

  /** Planlanan yüzeye sağ tıklar (ateşi söndürürken sol). */
  #use ({ kind, pos, click }, seen) {
    if (seen.entity || seen.x !== click.x || seen.y !== click.y || seen.z !== click.z) return false
    const { hands, view } = this
    const { table } = view
    const { x, y, z } = pos
    switch (kind) {
      case 'crystal':
        if (!hands.hold('crystal')) return false
        this.#useOn(seen)
        this.placed.set(keyOf(x, y, z), this.ticks + this.#answerTicks)
        return true
      case 'base':
        return seen.face === click.face && hands.hold('obsidian') && this.#change(x, y, z, table.obsidian, this.#useOn(seen))
      case 'anchor':
        return seen.face === click.face && hands.hold('anchor') && this.#change(x, y, z, table.anchor, this.#useOn(seen))
      case 'charge':
        return hands.hold('glowstone') && this.#change(x, y, z, view.state(x, y, z) + 1, this.#useOn(seen))
      case 'blow':
        if (!hands.holdForBlast()) return false
        this.blown = { x: x + 0.5, y: y + 0.5, z: z + 0.5 }
        return this.#change(x, y, z, table.air, this.#useOn(seen, false))
      case 'douse':
        this.bot.swingArm()
        hands.swung()
        return this.#change(x, y + 1, z, table.air, this.clicker.dig(0, seen))
    }
  }

  /** @param spend eldeki eşya harcanıyor mu */
  #useOn (seen, spend = true) {
    const sequence = this.clicker.useOn(seen, this.aim.yaw, this.aim.pitch)
    this.hands.swung()
    if (spend) this.hands.spend()
    return sequence
  }

  /** Tıkın sonucunu sunucuyu beklemeden dünyaya işler. */
  #change (x, y, z, state, sequence) {
    this.predictor.set(x, y, z, state, sequence)
    this.view.put(x, y, z, state)
    return true
  }

  #clicked () {
    const { clickDelay, clickJitter } = this.self.skill
    this.clickTimer = clickDelay + Math.floor(Math.random() * (clickJitter + 1))
  }

  #onAnswer ({ pos }, accepted) {
    // hedefin üstüne yürüyen oyuncu da bloğu engeller; bu bir yasak sayılmaz
    const space = grown([pos.x, pos.y, pos.z, pos.x + 1, pos.y + 1, pos.z + 1], 0.5)
    if (!accepted && this.bodies?.some(b => b.solid && overlap(b.box, space))) return
    this.#answered(accepted)
  }

  /** Sunucu blok koymayı ya da kırmayı art arda reddediyorsa (korumalı bölge, arsa) 1, 2, 4... saniye denemez. */
  #answered (accepted) {
    this.refusals = accepted ? 0 : Math.min(this.refusals + 1, 6)
    if (this.refusals > 2) {
      this.buildPause = 5 << this.refusals
      this.mover.forget()
    }
  }

  #wantsApple (health) {
    return this.self.features.apple && (health < 14 || this.bot.food <= 6) && this.hands.ready('golden_apple')
  }

  #eat () {
    this.clicker.use(this.aim.yaw, this.aim.pitch)
    this.hands.eating = 1
    this.#clicked()
  }

  /** Yolunu kapatan obsidyeni kazmayla kırar; nişangâh üstündeyken fareyi oynatmaz. */
  #dig ({ x, y, z }) {
    const seen = this.clicker.crosshair(this.aim.yaw, this.aim.pitch)
    if (!seen || seen.entity || seen.x !== x || seen.y !== y || seen.z !== z) {
      const point = this.clicker.face(x, y, z)?.point ?? { x: x + 0.5, y: y + 0.5, z: z + 0.5 }
      this.aim.at(this.clicker.eye, point, this.self.skill)
      return
    }
    // basılı tutulan tuş yeni tık sayılmaz
    const fresh = !this.digger.on(seen)
    if ((fresh && this.clickTimer > 0) || !this.hands.hold('pickaxe')) return
    const sequence = this.digger.dig(seen)
    this.hands.swung()
    if (fresh) this.#clicked()
    if (sequence) {
      this.clickTimer = Math.max(PAUSE, this.self.skill.clickDelay)
      this.#change(x, y, z, this.view.table.air, sequence)
    }
  }

  /** Zıplarken ayağının altına obsidyen koyar. */
  #raise ({ x, y, z }) {
    this.aim.rotate(this.aim.yaw, 90, this.self.skill)
    if (this.clickTimer > 0 || this.bot.entity.position.y < y + 1) return
    const seen = this.clicker.crosshair(this.aim.yaw, this.aim.pitch)
    if (!seen || seen.entity || seen.x !== x || seen.y !== y - 1 || seen.z !== z || seen.face !== 1 || !this.hands.hold('obsidian')) return
    this.#change(x, y, z, this.view.table.obsidian, this.#useOn(seen))
    this.#clicked()
  }

  /** Rakibe inci atılabiliyorsa bakılacak dikey açı, yoksa null. */
  #pearlPitch (foe) {
    const { entity } = this.bot
    if (!this.self.features.pearl || this.pearlTimer > 0 || this.clickTimer > 0 || !this.hands.has('pearl') || !this.hands.ready('ender_pearl') || !entity.onGround) return null
    const way = distance(foe.position, entity.position)
    const run = (this.me.velocity.x * (foe.position.x - entity.position.x) + this.me.velocity.z * (foe.position.z - entity.position.z)) / way
    return pearlPitch(this.clicker.eye, foe.position, clamp(run, -0.3, 0.3))
  }

  #throwPearl (foe, pitch) {
    const { yaw } = anglesTo(this.clicker.eye, foe.position)
    this.aim.rotate(yaw, pitch, this.self.skill)
    if (Math.abs(wrap(yaw - this.aim.yaw)) > 3 || Math.abs(pitch - this.aim.pitch) > 2 || !this.hands.hold('pearl')) return
    this.clicker.use(this.aim.yaw, this.aim.pitch)
    this.bot.swingArm()
    this.hands.swung()
    this.hands.spend()
    this.self.stats.pearlsThrown++
    this.pearlTimer = PEARL_PAUSE
    this.#clicked()
  }
}

module.exports = { Brain }
