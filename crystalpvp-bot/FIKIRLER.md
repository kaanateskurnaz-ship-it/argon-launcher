# Fikirler: Crystal PvP botu

1–9: oyuncunun dövüşte hemen fark edeceği işler. 10–15: antrenman değeri ve kullanım. 25 Aralık 2026 kodu okunarak yazıldı; kodda zaten olanlar (bağışıklıkta crystal bekletme, W-tap, yol açmak için kazma, gecikme telafisi) burada yok.

Sayılar: **(ölçüm)** 25 Aralık deneme kayıtları; **(hesap)** oyunun formülleriyle, düz zeminde; **(tahmin)** ilk ölçüm tutmazsa birlikte düzeltilir. "Ne" bölümündeki ayarlar öneridir.

## 26.1 mekaniği

| Konu | Değer |
|---|---|
| Görünürlük | Patlamanın gördüğü gövde oranı. Yere konan obsidyenin üstündeki crystal yerdeki hedefi %40 görür (ham hasar ~21); hedefin ayağı 1 blok yukarıdaysa %100 (ham ~65–75) |
| Kit zırhı | Şimdiki kit 4 × Protection IV = 16 puan: ham 21 → net ~2,8 can, ham 65–75 → net ~17–21. Pantolon Blast Protection IV olursa 20 puan (tavan): ~1,5 ve ~9–12 (hesap) |
| Savurma | Görünürlükle çarpılır, siper arkasındaki savrulmaz. Sipersiz oyuncuyu 2–4 bloktaki anchor 5–3 blok atar (hesap); Blast Protection IV bunu %60 azaltır |
| Bağışıklık | Tam hasardan sonraki 10 sunucu tick'inde yalnız önceki ham hasarı aşan kısım geçer, sayaç yenilenmez |
| Koşarak vuruş | Koşmak ve şarj > %90 gerekir. Yerdeki netherite zırhlı hedef 3–8. tick'te 0,9–1,15 blok yukarıda, 1–2,5 blok geridedir; koşusuz vuruş en çok 0,4 blok kaldırır (hesap) |
| Kılıç şarjı | Eldeki eşya değişince ve kol her sallanınca (vuruş, blok koyma) sıfırlanır; %90'a 11 tick'te ulaşır |
| Crystal | Obsidyenin üstü hava ve boş olmalı. Patlama yakındaki crystal'leri patlatmadan siler; obsidyeni ve anchor'ı kırmaz |
| Anchor | Glowstone'la tıklamak onu doldurur; glowstone'u blok olarak koymak için başka yüzeye tıklanmalı |
| Totem | Önce ana eldeki, sonra sol eldeki patlar; geriye 1 can + 8 emilim kalır |

Eski belgelerdeki net ~1,6 ve ~12 değerleri, pantolonu Blast Protection IV olan eski kite aittir.

## Test kuralları

- **Kukla:** `createScene`'in duran, karşı koymayan oyuncusu. Totemini kendisi yenilemez; gerekince test RCON ile verir. "Duran hedef" `fight.test.js`'teki kitli kukladır (1 totem, kolayda 0).
- **Düello:** `createDuel` ya da `node test/lab.js A B stone N`. Ham hasar, hedefin patlama anındaki yerinden `src/explosions.js` ile hesaplanır.
- Her teknik `FEATURES`'ta kendi anahtarını alır; "kapalıyken" ölçümü aynı kurulumla yapılır.
- Her fikirden sonra: hakem ihlali 0, bütün testler geçer, düşünme ortalaması en çok 2 ms (bugün 0,3–1,1; ölçüm).
- Genel gidiş: usta, eski modun orta seviye sunucu botuyla 4–4 berabere kaldı (ölçüm); 1–9 ilerledikçe yinelensin.

## 1. Koşarak hit-crystal
Durum: bekliyor
- **Ne:** Bugün kılıç vuruşu plansız: koşuya bakılmıyor, arkasından crystal kurulmuyor. Bot kılıcı elinde 11 tick doldurur, koşarak vurur ve hedefin kalktığı yerin yanında 3–9. tick'te crystal patlatır; net hasar ~2,8'den 8–19'a çıkar (hesap). Usta ve zor obsidyenle crystal'i vuruştan sonra koyar; tık aralığı (4–7 tick) buna yetmeyen orta crystal'i önceden hazırlar, vuruştan sonra yalnız patlatır. Kolay yalnız koşarak vurur.
- **Neden:** Crystal PvP'nin temel kombosudur; ortanın yavaşlığını da giderir, çünkü bugünkü küçük hasarın önemli kısmını hedefin can yenilemesi geri alıyor (hesap).
- **Kabul testi:** Kuklaya 20'şer koşarak vuruşta, 3–9. tick'te ham ≥ 40 hasar veren crystal: usta ≥ 14, zor ≥ 10, orta ≥ 8 (tahmin). Orta duran hedefi 20 koşuda ortanca ≤ 10, en kötü ≤ 30 sn'de öldürür (tahmin; bugün 15 ve 52, ölçüm).

## 2. Savrulunca hemen dön
Durum: bekliyor
- **Ne:** Usta duran hedefi öldürürken sürenin yaklaşık yarısını 5 bloktan uzakta, işsiz geçiriyor (ölçüm, 12 koşu); en yavaş koşuda patlamalar onu hep 8–11 bloğa attı, inci eşiği (10) çoğunlukla dolmadığı için yürüyerek döndü. Bot havadayken de hedefe doğru koşar, yere inince koşarak zıplar, 7 bloktan uzaksa inci atar; puanlama, botu hedeften uzağa atacak patlamaya eksi verir. İkinci adım kit: pantolon eski moddaki gibi Blast Protection IV olursa iki taraf %60 az savrulur, patlama hasarı da ~%45 azalır (hesap); öldürme süreleri o zaman yeniden ölçülmeli.
- **Neden:** Baskı kesilmez; oyuncu toparlanma vaktini bedava bulmaz, savunarak kazanır.
- **Kabul testi:** Usta duran hedefi 20 koşuda ortanca ≤ 5, en kötü ≤ 10 sn'de öldürür (tahmin; bugün 6 ve 17, ölçüm); 5 bloktan uzakta saldırısız geçen süre ≤ %25 (tahmin).

## 3. İnsansı nişan
Durum: bekliyor
- **Ne:** `Aim.rotate` sapmayı her tick yeniden çekiyor: kolay botun başı tick başına ~3°, ortanınki ~1,5° titriyor (hesap); usta ise tek tick'te 180° dönebiliyor. Sapma, 10–20 tick'te bir yumuşakça kayan tek bir hataya dönüşür. Dönüş hızlanarak başlar, hedefe yaklaşınca yavaşlar; ustanın sınırı 90°/tick, sapması 0,3° olur.
- **Neden:** Varsayılan seviye orta olduğundan oyuncunun ilk saniyede gördüğü robotluk budur; düzgün bakıştan botun niyeti de okunur.
- **Kabul testi:** Duraklatılmış (`!dur`) kolay ve orta kuklaya 200 tick bakarken tick başına açı değişiminin ortancası ≤ 0,5° (tahmin). Usta hiçbir tick'te 90°'yi aşmaz (hakemin `maxTurn`'ü); dört seviyenin duran hedefi öldürme ortancası en çok %15 uzar (tahmin).

## 4. Güvenli toparlanma
Durum: bekliyor
- **Ne:** Çekilen bot yalnız 9 bloğa yürüyor; sürenin en az %30'unu çekilerek ya da yiyerek geçiren 13 botun 9'u tek elma bitiremedi (ölçüm, 35 kısa düello). Bot çekilince inci hazırsa hedeften en az 12 blok uzağa atar, değilse araya 2 blok yüksek obsidyen koyar; elmaya ancak ondan sonra başlar. Yerken 6 bloktan yakınına crystal konursa bırakıp uzaklaşır.
- **Neden:** Oyuncu boşuna kaçan bir bot yerine, toparlanan rakibi kovalamayı ve siperi aşmayı çalışır.
- **Kabul testi:** Canı 6, totemi 1 olan ustaya zor bot saldırır: usta 20 denemenin en az 12'sinde 100 tick içinde elmasını totem kaybetmeden bitirir; kapalıyken sayı en az 5 düşüktür (tahmin).

## 5. Güvenli anchor
Durum: bekliyor
- **Ne:** Bot anchor'ı sipersiz patlatıyor: 2–4 bloktan 11–6 can kaybedip 5–3 blok savruluyor (hesap; ölçümde ustanın ilk anchor'ı 6 can götürdü). Anchor'ı doldurunca kendi tarafına, zemine tıklayarak glowstone (yoksa obsidyen) koyar ve bu bloğun üstünden anchor'ın üst yüzüne tıklar; hasar da savurma da sıfıra iner (hesap). Kullanma oranı: kolay 0, orta %40, zor %80, usta %100.
- **Neden:** Oyuncu, bedel ödemeden anchor patlatan rakibi karşılamayı ve tekniği kendisi de yapmayı öğrenir.
- **Kabul testi:** Yalnız anchor'ı açık usta, kuklaya 20 patlatmada ortanca ≤ 1 can kaybeder, `explosion` paketindeki savurması ortanca ≤ 0,1'dir; kukla ortanca ham ≥ 35 hasar alır (tahmin).

## 6. Pop zinciri (d-tap)
Durum: bekliyor
- **Ne:** Zor ve usta ikinci crystal'i bağışıklık bitene dek bekletiyor ama yerini 2 tick sonrasına göre seçiyor; savrulan hedef bu sürede 3–4 blok gidiyor (hesap). Bot crystal'i, patlayacağı tick'te hedefin olacağı yere göre koyar (yatay hız her tick × 0,91; düşey `v = (v − 0,08) × 0,98`) ve bağışıklık biter bitmez patlatır. Hedefin totemi patladıktan sonra 40 tick boyunca, canı 7'nin üstündeyse, yemez, çekilmez, 2 bloğa sokulur.
- **Neden:** Oyuncu yeniden totem takma hızını ve pop sonrası ilk iki saniyede sakin kalmayı gerçek baskı altında çalışır.
- **Kabul testi:** Kuklanın totemi her pop'tan 14 tick sonra yenilenir: usta 20 pop'un en az 8'inde, zor en az 5'inde onu yeni totem gelmeden öldürür; kapalıyken sayı en çok yarısıdır (tahmin).

## 7. Kendi totemini boşa harcama
Durum: bekliyor
- **Ne:** Kolay ara sıra, karşı koymayan hedefte kendi totemini patlatıyor. Nedeni büyük olasılıkla `Tactics.#value`'daki takas: totemsiz rakibi öldürecekse kendi totemini harcamayı kabul ediyor, kendi hasarını en az önemseyen de kolay (`selfWeight` 0,45). Takası yalnız zor ve usta, en az 2 totemi varken ve rakip gerçekten dövüşürken (`idle` değilken) yapar. Kolay ve orta takas yapmaz; kendilerine 4 candan az bırakacak patlamadan da kaçınır.
- **Neden:** Kendini patlatan rakip kazanma duygusunu bozar; ölçülü takas ise oyuncuya totem hesabı yapmayı öğretir.
- **Kabul testi:** Kolay ve orta, totemsiz duran hedefi 40'ar koşuda kendi totemini 0 kez patlatarak öldürür; ortanca süre en çok %15 uzar (tahmin).

## 8. Alçak zemin
Durum: bekliyor
- **Ne:** Obsidyenin konduğu zeminden 1 blok yüksekte duran oyuncu patlamayı bütünüyle görür: 2 bloktan net hasar ~2,4'ten ~17'ye çıkar (hesap), ama `Mover.around` yüksekliğe bakmıyor. Bot hedefle aynı kottaki ya da 1–2 blok alçaktaki yönlere artı, yüksektekilere eksi puan verir; yüksekte kaldıysa 40 tick içinde iner. Kolay bakmaz, orta yarım ağırlıkla bakar.
- **Neden:** Oyuncu konum üstünlüğünü ve krater kenarında yakalanmamayı öğrenir.
- **Kabul testi:** ±2 blok basamaklı arenada zor–zor 10 düello, özellik yalnız birinde açık: açık olan, hedef 6 bloktan yakınken sürenin en çok %20'sinde ondan en az 1 blok yüksektedir ve en az %10 az ham hasar alır (tahmin).

## 9. Çift el totem
Durum: bekliyor
- **Ne:** Kit hızlı çubuğun 8. yuvasına totem koyuyor ama bot onu eline hiç almıyor; pop'tan sonra sol el dolana dek (zor 7–10, orta 14–19 tick) korunmasız. Sol el boşalınca, hedef 6 bloktan yakınsa bot bu totemi eline alır, sol el dolunca silahına döner ve yuvayı çantadan doldurur. Geçiş: usta 1, zor 3, orta 6 tick; kolay yapmaz.
- **Neden:** Oyuncu, basit d-tap'in yetmediği bir rakibe karşı zincir kurmayı öğrenir.
- **Kabul testi:** Kuklanın yanındaki, canı 4 olan zor bota RCON `damage` ile 250 ms arayla iki ölümcül hasar verilir (ikincisi daha büyük): 20 denemenin en az 18'inde, kapalıyken en çok 2'sinde sağ kalır (tahmin).

## 10. Tur düzeni ve düello
Durum: bekliyor
- **Ne:** Bugün bot, yakında dirilen oyuncuya kitsizken hemen saldırıyor. Rakip ölünce bot durur, skoru yazar; oyuncu zırhını takana, ilk vuruşu yapana ya da 10 sn geçene dek bekler. `!duello <tur>`: operatör bot her tur iki tarafı başlangıç yerine ışınlar, kitleri yeniler, 3'ten geri sayar; ilk `<tur>` galibiyete ulaşan kazanır.
- **Neden:** Oyuncu kitsiz ölüp durmaz, gerçek düello düzeninde çalışır ve ilerlemesini skorla görür.
- **Kabul testi:** Ölüp kitsiz dirilen kuklaya 10 sn boyunca 0 vuruş ve 0 crystal, 20 sn dolmadan yeniden saldırı. `!duello 3` iki botla elle müdahalesiz biter; her tur başında iki taraf tam can ve totemle, başlangıcın 1 blok yakınındadır, geri sayımda 0 tık vardır.

## 11. Maç özeti ve anlık geri bildirim
Durum: bekliyor
- **Ne:** Bot sayaç tutuyor (`stats`) ama oyuncu görmüyor. Tur bitince ve `!istatistik` yazılınca fısıldar: iki tarafın pop'u, oyuncunun totemini yenileme süresi (ortalama, en yavaş) ve son ölümünün nedeni ("totemin 14 tick boştu, crystal"). Bot operatörse totem süresini pop'tan hemen sonra ekranın altında gösterir (`/title … actionbar`). Süreyi oyuncunun elindeki eşyayı bildiren paketlerden ölçer.
- **Neden:** Oyuncu neyi geliştirmesi gerektiğini tahminle değil sayıyla görür.
- **Kabul testi:** Kuklanın totemi pop'tan 400–1000 ms sonra yenilenir: 20 pop'ta yazılan süre gerçeğinden en çok 2 tick sapar (tahmin); özetteki pop ve ölüm sayıları kuklanın saydığıyla aynıdır.

## 12. Çalışma modları
Durum: bekliyor
- **Ne:** `!calis totem`: bot bir pop yaptırır, 40–100 tick geri durur, yineler; oyuncu her seferinde yenileme süresini görür. `!calis hedef`: bot saldırmaz, kaçınır ve kendi seviyesinin hızıyla totem yeniler; oyuncunun pop'larını ve 15 tick içindeki ikinci pop'larını sayar. `!kapat anchor` / `!ac anchor`: var olan `features` anahtarlarını sohbete açar, oyuncu tek tekniğe karşı çalışır.
- **Neden:** Oyuncu tek bir beceriyi maç baskısı olmadan yineler.
- **Kabul testi:** `totem` modunda totemi yenilenen kukla 2000 tick'te ölmez ve en az 8 pop alır (tahmin). `hedef` modunda hakem 2000 tick'te 0 vuruş ve 0 blok koyma sayar; `!kapat anchor`'dan sonra `anchorsBlown` artmaz.

## 13. Uyarlanan zorluk
Durum: bekliyor
- **Ne:** Seviyelerin arası açık: zor, ortayı 8–0 yendi (ölçüm). `!seviye uyarla`: son 5 turun sonucuna göre bot tepkisini, tık aralığını, totem süresini, dönüş hızını ve sapmasını iki komşu seviye arasında %10'luk adımlarla kaydırır. Hedef, oyuncunun turların yaklaşık yarısını kazanmasıdır.
- **Neden:** Oyuncu ne ezilir ne sıkılır, hep sınırında çalışır.
- **Kabul testi:** Uyarlanan bot sabit ortaya karşı `lab.js`'de 30 maç oynar, son 15'in 5–10'unu kazanır (tahmin); hakem, üst komşu seviyenin sınırlarıyla 0 ihlal bulur.

## 14. Gerçek gecikme: ping taklidi ve sunucu hızı
Durum: bekliyor
- **Ne:** `!ping <ms>` (0–250): yerel sunucuda gecikmesiz oynayan bot, gelen ve giden veriyi ms/2 bekletir (`test/lib/proxy.js`'teki gibi); var olan gecikme telafisi bunu gerçek sayar. Ayrıca bağışıklık bugün sabit 500 ms sayılıyor, yavaşlayan sunucuda ise 10 tick daha uzun sürüyor ve bekletilen crystal erken patlıyor. Bot sunucu hızını 20 tick'te bir gelen `update_time` paketinden ölçer, süreleri sunucu tick'iyle sayar.
- **Neden:** Oyuncu internetteki gecikmeli rakibe göre zamanlama çalışır; bot zayıf sunucuda da bozulmaz.
- **Kabul testi:** `!ping 100`'den sonra `tabComplete` gidiş-dönüşü 100–150 ms'dir ve kuklanın gözünden botun yabancı crystal'e tepkisi 2±1 tick gecikir (tahmin). `tick rate 12` altında (tek başına koşulur) ustanın hedefe vuran ardışık patlamalarının en çok %10'unun arası 833 ms'den (10 sunucu tick'i) kısadır (tahmin).

## 15. Giriş komutları
Durum: bekliyor
- **Ne:** Şifre ya da lobi eklentili sunucuda bot oyuna katılamaz: girişte yalnız `kitKomutu`nu yazıyor. `ayarlar.json`'a `girisKomutlari` eklenir (örneğin `["/login şifre", "/server pvp"]`); bot her bağlanışta bunları 1 sn arayla yazar, sonra kitini ister, komutları günlüğe yazmaz. Oyun içinde gelen kaynak paketi isteğini de kabul eder; bugün yalnız bağlanırken gelen kabul ediliyor.
- **Neden:** Bot, oyuncunun eklentili sunucusunda da elle müdahalesiz çalışır (böyle bir sunucu varsa bu fikir öne alınmalı).
- **Kabul testi:** `girisKomutlari: ["/me bir", "/me iki"]` ve `kitKomutu: "/me kit"` ile gözcü oyuncu, ilk bağlanışta ve `proxy.cut()` sonrasında satırları bu sırayla, en az 500 ms arayla görür; günlükte bu metinler geçmez.

---

Listeye alınmayan eski fikirler: siper kırma (kodda var), arena kaydı (sunucu tarafı ister), çift anchor, kalkan kırma, crystal engelleme ve XP ile tamir (katkısı şimdilik az).
