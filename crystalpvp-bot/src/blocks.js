'use strict'
const { FACES, rayBox, cube, overlap } = require('./geometry')

const FULL = 2
/** Yarım blok, çit gibi: şekline ayrıca bakılır. */
const PARTIAL = 1
const EMPTY = 0

const AIR = 1
const REPLACEABLE = 2
const HAZARD = 4
const WATER = 8
const LAVA = 16
/** Üstüne end crystal konur. */
const BASE = 32
/** Sağ tık eşyayı koymaz, bloğu kullanır (sandık, kapı...). */
const USABLE = 64
/** Çarpılmaz ama nişangâhı keser (çimen, meşale, ateş...). */
const THIN = 128

const REPLACEABLES = new Set(`air water lava short_grass fern dead_bush bush short_dry_grass tall_dry_grass seagrass tall_seagrass fire soul_fire
  snow vine glow_lichen resin_clump light tall_grass large_fern structure_void void_air cave_air bubble_column warped_roots nether_sprouts
  crimson_roots leaf_litter hanging_roots`.split(/\s+/))
const HAZARDS = /^(soul_)?fire$|^lava$|^magma_block$|^cactus$|^cobweb$|^sweet_berry_bush$|^wither_rose$|campfire$|^powder_snow$/
const WATERS = /^(water|bubble_column|kelp|kelp_plant|seagrass|tall_seagrass)$/
const UNSEEN = /^(.*air|water|lava|bubble_column|light|structure_void)$/
const USABLES = new RegExp(`chest$|barrel|shulker_box|furnace|smoker|crafting_table|anvil$|door$|fence_gate|button|lever|_bed$|beacon|hopper|dispenser
  |dropper|enchanting_table|grindstone|loom|stonecutter|cartography|smithing|brewing|cake|jukebox|note_block|repeater|comparator|daylight|respawn_anchor
  |lectern|composter|sign$|bell|campfire|candle|flower_pot|^potted|dragon_egg|crafter|decorated_pot|bookshelf|cauldron|vault|spawner|command_block
  |structure_block|jigsaw|beehive|bee_nest|berry_bush|cave_vines|shelf$`.replace(/\s+/g, ''))

const tables = new Map()

/** Her blok durumunun dövüşte gereken bilgisi, durum numarasına göre. Tablo bir kez kurulur; sonrası dizi okumak kadar hızlıdır. */
class BlockTable {
  constructor (registry, Block) {
    const size = registry.blocksArray.reduce((max, b) => Math.max(max, b.maxStateId), 0) + 1
    this.kind = new Uint8Array(size)
    this.flags = new Uint16Array(size)
    /** Üst yüzün blok içindeki yüksekliği; çarpılacak yeri yoksa NaN. */
    this.top = new Float64Array(size).fill(NaN)
    /** Respawn anchor'ın dolusu, başka blokta -1. */
    this.charge = new Int8Array(size).fill(-1)
    this.shapes = new Array(size)
    this.registry = registry
    for (const { name, minStateId, maxStateId } of registry.blocksArray) {
      let flags = 0
      if (/^(cave_|void_)?air$/.test(name)) flags |= AIR
      if (REPLACEABLES.has(name)) flags |= REPLACEABLE
      if (HAZARDS.test(name)) flags |= HAZARD
      if (name === 'lava') flags |= LAVA
      if (name === 'obsidian' || name === 'bedrock') flags |= BASE
      if (USABLES.test(name)) flags |= USABLE
      const wet = WATERS.test(name)
      for (let id = minStateId; id <= maxStateId; id++) {
        const block = Block.fromStateId(id, 0)
        const shapes = block.shapes ?? []
        const full = shapes.length === 1 && shapes[0].every((v, i) => v === (i < 3 ? 0 : 1))
        this.kind[id] = shapes.length === 0 ? EMPTY : full ? FULL : PARTIAL
        this.flags[id] = flags | (wet || block.isWaterlogged ? WATER : 0) | (shapes.length === 0 && !UNSEEN.test(name) ? THIN : 0)
        // kar gibi kat kat bloklar yalnız tek katken yerini yeni bloğa bırakır
        if (name === 'snow' && id !== minStateId) this.flags[id] &= ~REPLACEABLE
        if (shapes.length) this.top[id] = Math.max(...shapes.map(s => s[4]))
        if (name === 'respawn_anchor') this.charge[id] = id - minStateId
        this.shapes[id] = shapes.length || !(this.flags[id] & THIN) ? shapes : [thinShape(name)]
      }
    }
    this.air = this.stateOf('air')
    this.obsidian = this.stateOf('obsidian')
    this.anchor = this.stateOf('respawn_anchor')
    /** Yüklenmemiş yer: içine girilmez, tıklanmaz. */
    this.unknown = this.stateOf('barrier')
    this.flags[this.unknown] |= USABLE
  }

  /** Aynı sürümün tablosu bir kez kurulur. */
  static of (registry, Block) {
    let table = tables.get(registry.version.minecraftVersion)
    if (!table) tables.set(registry.version.minecraftVersion, table = new BlockTable(registry, Block))
    return table
  }

  stateOf (name) {
    return this.registry.blocksByName[name].minStateId
  }
}

/** Çarpışması olmayan bloğun yaklaşık görünür şekli; oyun verisinde bulunmuyor. */
function thinShape (name) {
  if (/fire$/.test(name)) return [0, 0, 0, 1, 1 / 16, 1]
  if (/^tall_|large_fern|vine|cobweb|portal|sugar_cane/.test(name)) return [0, 0, 0, 1, 1, 1]
  return [0.1, 0, 0.1, 0.9, 0.8, 0.9]
}

/** Kopyanın kenarı, 2'nin kuvveti; dışarıda kalan blok her seferinde dünyadan okunur. */
const SIZE = 32

/**
 * Botun çevresinin tek tick'lik kopyası: her bloğa dünyadan en çok bir kez bakılır. Patlama ışınlarını
 * oyunun {@code BlockGetter.clip} yolundan ve aynı yuvarlamayla izler.
 */
class BlockView {
  constructor (table, world) {
    this.table = table
    this.world = world
    this.cells = new Int32Array(SIZE ** 3)
    this.reset({ x: 0, y: 0, z: 0 })
  }

  reset (center) {
    this.minX = Math.floor(center.x) - SIZE / 2
    this.minY = Math.floor(center.y) - SIZE / 2
    this.minZ = Math.floor(center.z) - SIZE / 2
    this.cells.fill(-1)
    this.column = undefined
    this.columnX = NaN
  }

  #index (x, y, z) {
    const i = x - this.minX
    const j = y - this.minY
    const k = z - this.minZ
    return ((i | j | k) & -SIZE) !== 0 ? -1 : (j * SIZE + k) * SIZE + i
  }

  #read (x, y, z) {
    const chunkX = x >> 4
    const chunkZ = z >> 4
    if (this.columnX !== chunkX || this.columnZ !== chunkZ) {
      this.column = this.world.getColumn(chunkX, chunkZ)
      this.columnX = chunkX
      this.columnZ = chunkZ
    }
    return this.column ? this.column.getBlockStateId({ x: x & 15, y, z: z & 15 }) : this.table.unknown
  }

  state (x, y, z) {
    const index = this.#index(x, y, z)
    if (index < 0) return this.#read(x, y, z)
    let state = this.cells[index]
    if (state < 0) {
      state = this.#read(x, y, z)
      this.cells[index] = state
    }
    return state
  }

  /** Tick ortasında değişen blok. */
  put (x, y, z, state) {
    const index = this.#index(x, y, z)
    if (index >= 0) this.cells[index] = state
  }

  /** "Şurada şu blok olsaydı" hesabı: işi yaparken bloğu değiştirir, sonra geri koyar. */
  pretend (x, y, z, state, work) {
    const index = this.#index(x, y, z)
    if (index < 0) return work()
    const old = this.cells[index]
    this.cells[index] = state
    try {
      return work()
    } finally {
      this.cells[index] = old
    }
  }

  has (x, y, z, flags) {
    return (this.table.flags[this.state(x, y, z)] & flags) !== 0
  }

  /** Bloğun üst yüzünün yüksekliği; çarpılacak yeri yoksa NaN. */
  top (x, y, z) {
    return y + this.table.top[this.state(x, y, z)]
  }

  solid (x, y, z) {
    return this.table.kind[this.state(x, y, z)] === FULL
  }

  /** Bu noktadan aşağı inerken `lowest`'ten önce basılacak yükseklik; yoksa NaN. */
  floor (x, y, z, lowest) {
    for (let cell = Math.floor(y - 0.01); cell >= Math.floor(lowest) - 1; cell--) {
      const top = this.top(Math.floor(x), cell, Math.floor(z))
      if (top <= y + 0.01 && top >= lowest) return top
    }
    return NaN
  }

  /** Durulmaması gereken yer mi: ayak, gövde ya da basılan blok yakıyor. */
  hazard (x, y, z) {
    return this.has(x, y, z, HAZARD) || this.has(x, y + 1, z, HAZARD) || this.has(x, y - 1, z, HAZARD)
  }

  /** Kutu hiçbir bloğa değmiyor mu. */
  free (box) {
    const { kind, shapes } = this.table
    const x1 = Math.ceil(box[3])
    const y1 = Math.ceil(box[4])
    const z1 = Math.ceil(box[5])
    // çitin üstü bir üstteki hücreye taşar
    for (let y = Math.floor(box[1]) - 1; y < y1; y++) {
      for (let z = Math.floor(box[2]); z < z1; z++) {
        for (let x = Math.floor(box[0]); x < x1; x++) {
          const state = this.state(x, y, z)
          if (kind[state] === FULL ? overlap(box, cube(x, y, z)) : kind[state] === PARTIAL && shapes[state].some(s => overlap(box, shifted(s, x, y, z)))) return false
        }
      }
    }
    return true
  }

  /** İki nokta arasında çarpılacak blok yok mu (ClipContext.Block.COLLIDER). */
  clear (fx, fy, fz, tx, ty, tz) {
    const dx = tx - fx
    const dy = ty - fy
    const dz = tz - fz
    if (dx * dx + dy * dy + dz * dz < 1e-7) return true
    const { kind, shapes } = this.table
    const startX = fx - 1e-7 * dx
    const startY = fy - 1e-7 * dy
    const startZ = fz - 1e-7 * dz
    const rayX = dx * (1 + 2e-7)
    const rayY = dy * (1 + 2e-7)
    const rayZ = dz * (1 + 2e-7)
    let x = Math.floor(startX)
    let y = Math.floor(startY)
    let z = Math.floor(startZ)
    const signX = Math.sign(rayX)
    const signY = Math.sign(rayY)
    const signZ = Math.sign(rayZ)
    const stepX = signX === 0 ? Infinity : signX / rayX
    const stepY = signY === 0 ? Infinity : signY / rayY
    const stepZ = signZ === 0 ? Infinity : signZ / rayZ
    let nextX = signX === 0 ? Infinity : stepX * (signX > 0 ? 1 - (startX - x) : startX - x)
    let nextY = signY === 0 ? Infinity : stepY * (signY > 0 ? 1 - (startY - y) : startY - y)
    let nextZ = signZ === 0 ? Infinity : stepZ * (signZ > 0 ? 1 - (startZ - z) : startZ - z)
    for (;;) {
      const state = this.state(x, y, z)
      if (kind[state] !== EMPTY) {
        if (kind[state] === FULL) {
          if (hitsBox(fx, fy, fz, dx, dy, dz, x, y, z, x + 1, y + 1, z + 1)) return false
        } else {
          for (const s of shapes[state]) {
            if (hitsBox(fx, fy, fz, dx, dy, dz, x + s[0], y + s[1], z + s[2], x + s[3], y + s[4], z + s[5])) return false
          }
        }
      }
      if (nextX > 1 && nextY > 1 && nextZ > 1) return true
      if (nextX < nextY && nextX < nextZ) {
        x += signX
        nextX += stepX
      } else if (nextX >= nextY && nextY < nextZ) {
        y += signY
        nextY += stepY
      } else {
        z += signZ
        nextZ += stepZ
      }
    }
  }

  /** Nişangâhın yolundaki ilk blok: { x, y, z, face, distance }; yoksa null. */
  look (from, dir, range) {
    const { kind, flags, shapes } = this.table
    let x = Math.floor(from.x)
    let y = Math.floor(from.y)
    let z = Math.floor(from.z)
    const next = [dir.x, dir.y, dir.z].map((d, i) => d === 0 ? Infinity : ((d > 0 ? [x, y, z][i] + 1 : [x, y, z][i]) - [from.x, from.y, from.z][i]) / d)
    for (let travelled = 0; travelled <= range;) {
      const state = this.state(x, y, z)
      if (kind[state] !== EMPTY || (flags[state] & THIN)) {
        let best = null
        for (const shape of shapes[state]) {
          const hit = rayBox(from, dir, shifted(shape, x, y, z))
          if (hit && hit.distance <= range && (!best || hit.distance < best.distance)) best = hit
        }
        // gözün içinde durduğu blokta yüz yok; ona tıklanmaz
        if (best) return { x, y, z, face: best.face, distance: best.distance }
      }
      const axis = next[0] < next[1] ? (next[0] < next[2] ? 0 : 2) : (next[1] < next[2] ? 1 : 2)
      travelled = next[axis]
      if (axis === 0) x += Math.sign(dir.x)
      else if (axis === 1) y += Math.sign(dir.y)
      else z += Math.sign(dir.z)
      next[axis] += Math.abs(1 / [dir.x, dir.y, dir.z][axis])
    }
    return null
  }

  /** Bloğun görünen şeklini saran kutu. */
  outline (x, y, z) {
    const shapes = this.table.shapes[this.state(x, y, z)]
    if (shapes.length === 0) return cube(x, y, z)
    const side = (i, pick) => pick(...shapes.map(s => s[i]))
    // çitin çarpışma şekli görünenden yüksektir
    return shifted([side(0, Math.min), side(1, Math.min), side(2, Math.min), side(3, Math.max), Math.min(side(4, Math.max), 1), side(5, Math.max)], x, y, z)
  }

  /** Bu bloğa dayanarak yanına blok konabilir mi. */
  supports (x, y, z) {
    const state = this.state(x, y, z)
    return this.table.kind[state] !== EMPTY && !(this.table.flags[state] & (REPLACEABLE | USABLE))
  }

  /** Buraya blok koymak için dayanak ya da yerini bırakacak bir şey (çimen, ateş) var mı. */
  supported (x, y, z) {
    return this.has(x, y, z, THIN) || FACES.some(([dx, dy, dz]) => this.supports(x + dx, y + dy, z + dz))
  }
}

const shifted = (s, x, y, z) => [s[0] + x, s[1] + y, s[2] + z, s[3] + x, s[4] + y, s[5] + z]

/** VoxelShape.clip: başlangıcı içerideyse ya da bir yüzünden giriyorsa değmiştir; köşeyi sıyıran ışın değmemiş sayılabilir. */
function hitsBox (fx, fy, fz, dx, dy, dz, x0, y0, z0, x1, y1, z1) {
  const sx = fx + dx * 0.001
  const sy = fy + dy * 0.001
  const sz = fz + dz * 0.001
  return (sx >= x0 && sx < x1 && sy >= y0 && sy < y1 && sz >= z0 && sz < z1) ||
    entersFace(dx, dy, dz, fx, fy, fz, dx > 0 ? x0 : x1, y0, y1, z0, z1) ||
    entersFace(dy, dz, dx, fy, fz, fx, dy > 0 ? y0 : y1, z0, z1, x0, x1) ||
    entersFace(dz, dx, dy, fz, fx, fy, dz > 0 ? z0 : z1, x0, x1, y0, y1)
}

function entersFace (da, db, dc, fromA, fromB, fromC, plane, b0, b1, c0, c1) {
  if (Math.abs(da) <= 1e-7) return false
  const s = (plane - fromA) / da
  const b = fromB + s * db
  const c = fromC + s * dc
  return s > 0 && s < 1 && b > b0 - 1e-7 && b < b1 + 1e-7 && c > c0 - 1e-7 && c < c1 + 1e-7
}

module.exports = { BlockTable, BlockView, AIR, REPLACEABLE, HAZARD, WATER, LAVA, BASE, USABLE, THIN }
