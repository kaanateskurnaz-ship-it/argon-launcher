'use strict'

/**
 * Botun insan sınırları. Süreler tick (1 tick = 50 ms).
 *
 * reaction      rakibin yeni crystal'ına tepki vermeden önce geçen süre
 * clickDelay    iki tık arası en kısa süre; clickJitter buna eklenen rastgele süre
 * turnSpeed     tick başına en fazla dönüş (derece)
 * aimError      nişan sapması (derece)
 * totemDelay    totem patladıktan sonra yenisini takma süresi
 * anchorChance  uygun olduğunda anchor kullanma isteği (0-1)
 * lead          hedefin hareketini gecikmenin üstüne kaç tick önceden hesaplar
 * dtap          hasar bekleme süresinin bitmesini kollayıp tam zamanında patlatır
 * selfWeight    kendine gelecek hasara verdiği önem
 * reserve       kendi patlamasının ona bırakması gereken en az can
 * trade         rakibi kesin öldürecekse kendi totemini de harcar
 */
const SKILLS = {
  kolay: { reaction: 10, clickDelay: 8, clickJitter: 5, turnSpeed: 14, aimError: 4, totemDelay: 26, anchorChance: 0, lead: 0, dtap: false, selfWeight: 0.45, reserve: 4, trade: false },
  orta: { reaction: 6, clickDelay: 4, clickJitter: 3, turnSpeed: 28, aimError: 2, totemDelay: 14, anchorChance: 0.25, lead: 1, dtap: false, selfWeight: 0.6, reserve: 4, trade: false },
  zor: { reaction: 3, clickDelay: 2, clickJitter: 1, turnSpeed: 60, aimError: 0.8, totemDelay: 7, anchorChance: 0.5, lead: 2, dtap: true, selfWeight: 0.75, reserve: 1, trade: true },
  usta: { reaction: 1, clickDelay: 1, clickJitter: 0, turnSpeed: 180, aimError: 0, totemDelay: 2, anchorChance: 0.8, lead: 2, dtap: true, selfWeight: 0.85, reserve: 1, trade: true }
}

/** Seviyenin yazılışını düzeltir; böyle bir seviye yoksa null. */
function skillName (name) {
  const key = String(name).trim().toLowerCase()
  return Object.hasOwn(SKILLS, key) ? key : null
}

module.exports = { SKILLS, skillName }
