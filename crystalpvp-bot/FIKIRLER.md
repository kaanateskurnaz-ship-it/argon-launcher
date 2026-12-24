# FIKIRLER: Crystal PvP botu

Sıra: önce dövüş kalitesini en çok artıran ve riski düşük olanlar, 15–20 antrenman araçları. 15. fikir öne alınırsa diğer testlerin ölçümü kolaylaşır.

Liste, `src/` altındaki temel kod (24 Aralık 2026 hâli) okunarak yazıldı. Kodda zaten olanlar burada yok: nokta puanlama, bağışıklıkta crystal bekletme, dönüş ve menzil sınırı, yan yürüme, yaklaşma incisi.

**Okurken**
- Oyun sayıları 26.1 jar'ından okundu. "(hesap, doğrulanmalı)": o sayılardan hesapladım, oyunda ölçülmedi.
- Tepki süreleri ve test eşikleri benim tahminim. İlk ölçüm tutmazsa Testçi ölçtüğü değeri yazsın, eşiği birlikte düzeltelim.
- Ham hasar zırhtan önceki, net hasar zırhtan sonraki değerdir. Etkili can = can + emilim. Görünürlük = patlamanın gördüğü gövde oranı (exposure).

## 26.1 mekaniği

| Konu | Değer | Kaynak |
|---|---|---|
| Görünürlük | Aynı kottaki bitişik obsidyenin üstündeki crystal, yerdeki hedefi %40, ayağı 1 blok yukarıdaki hedefi %100 görür: ham ~21'e karşı ~75, kit zırhında net ~1,6'ya karşı ~12 (hesap, doğrulanmalı) | `ServerExplosion` |
| Bağışıklık | Tam hasardan sonraki 10 tick'te yalnız önceki ham hasarı aşan kısım geçer ve sayaç yenilenmez; 10. tick'te yine tam hasar | `LivingEntity.hurtServer` |
| Koşarak vuruş | Ek savurma için koşmak ve şarj > %90 gerekir. Yerdeki netherite zırhlı hedef koşarak vuruşta ~1,15, koşusuz vuruşta ~0,4 blok kalkar (hesap, doğrulanmalı) | `Player`, `LivingEntity.knockback` |
| Kılıç şarjı | Eldeki eşya değişince sıfırlanır, kılıçta %90'a 11 tick'te ulaşır | `Player.tick` |
| Patlama | Yakındaki crystal'leri patlatmadan siler; obsidyen ve anchor'ı kırmaz (direnç 1200); itmesi hasar engellense de uygulanır | `EndCrystal`, `Blocks`, `ServerExplosion` |
| Crystal koyma | Obsidyenin hemen üstündeki blok hava olmalı | `EndCrystalItem` |
| Anchor | Glowstone ile tık 4'e kadar doldurur; glowstone'u blok olarak koymak için başka bir yüzeye tıklanmalı | `RespawnAnchorBlock` |
| Totem | Önce ana el, sonra offhand; geriye can 1 + 8 emilim kalır | `LivingEntity`, `DeathProtection` |
| Kalkan | 5 tick sonra devreye girer, ön 180°'yi korur, crystal ve anchor hasarını tamamen keser; balta vuruşu şarjsız da 100 tick kapatır | `Items`, `BlocksAttacks` |
| Zırh yıpranması | Patlama başına her parçadan ham hasar/4; Unbreaking III bunun ortalama %30'unu siler | `LivingEntity`, `unbreaking.json` |
| Zırh tamiri | XP şişesi 3–11 XP verir, Mending XP başına 2 dayanıklılık onarır; oyuncu 2 tick'te en çok 1 XP küresi toplar | `ExperienceOrb`, `mending.json` |

## Test kuralları

- **Kukla:** `Arena.dummy`; duran, saldırmayan usta bot. Yeni totemini seviyesine göre takar (usta 2, zor 7–9, orta 14–18 tick); testte başka seviye yazıyorsa `settings().skill` değiştirilir.
- **Maç:** `./test.sh lab usta usta stone` düellosu (6'şar totem, en çok 3600 tick, zorluk Normal). Bir koşu 8 maçtır; "24 maç" = 3 koşu.
- Her teknik ayrı bir anahtarla kapatılabilsin. "Kapalıya göre" diyen testler aynı kurulumla açık ve kapalı koşulur.
- Her fikirden sonra `Brain.tick` ortalama süresi ölçülsün; önerdiğim sınır bot başına 2 ms.

## 1. Koşarak hit-crystal
Durum: bekliyor

- **Ne:** Bugün vuruşta koşuya bakılmıyor, bu yüzden vuruş hedefi az kaldırıyor. Bot kılıcı şarj olana dek elinde tutar (11 tick), en az 1 tick hedefe doğru koşarken vurur, uçuş yolunun 1–2 blok yanına obsidyen ve crystal koyup vuruştan sonraki 3–9. tick'te, hedef havadayken patlatır. Crystal'in net hasarı ~3,5'ten ~12'ye çıkar; usta ve zor yapar, orta ve kolayın tık aralığı bu pencereye yetmediği için onlar yalnız koşarak vurur (hesap, doğrulanmalı).
- **Neden:** Oyuncu, crystal PvP'nin temel kombosuna karşı savunmayı ve aynı zamanlamayı öğrenir.
- **Kabul testi:** Crystal, kuklaya vuruştan sonraki 3–9. tick'te ve görünürlük ≥ 0,8 iken patlar: 20 denemede usta en az 14, zor en az 10 kez. 24 maçta kılıç vuruşlarının en az %90'ı koşarak atılır.

## 2. D-tap: ikinci crystal'i patlama anına göre koy
Durum: bekliyor

- **Ne:** Zor ve usta crystal'i bağışıklık bitene kadar bekletiyor, ama yerini hedefin 2 tick sonraki düz çizgi konumuna göre seçiyor. Bot bunun yerine patlamanın olacağı tick'i bulur (bağışıklığın bittiği an, bağışıklık yoksa kalan tık × tık arası) ve crystal'i hedefin o anki balistik konumuna göre koyar: düşey `v = (v − 0,08) × 0,98`, yatay × 0,91. Beklerken nişanını crystal'de tutar, ilk vuruştan 10–12 tick sonra patlatır.
- **Neden:** Oyuncu, yeniden totem takma hızını gerçek baskı altında çalışır.
- **Kabul testi:** Canı 6 olan orta seviye kukla: usta 20 denemenin en az 12'sinde ikinci crystal'i yeni totem takılmadan ve ham ≥ 40 hasarla patlatır. İkinci crystal'in ortalama ham hasarı kapalıya göre en az %20 artar.

## 3. Çift el totem
Durum: bekliyor

- **Ne:** Bugün pop'tan sonra yalnız offhand yenileniyor (zor 7–9, orta 14–18 tick) ve bot o arada korunmasız. Offhand boşalınca ya da beklenen hasar (`dangerLoss`) etkili canını aşınca bot hotbar'daki totemi ana eline alır, tehlike geçince silahına döner; harcanan hotbar totemini envanterden yeniler. Geçiş: usta 1, zor 3, orta 6 tick; kolay yapmaz.
- **Neden:** Oyuncu, basit d-tap'in yetmediği bir rakibe karşı zincir kurmayı öğrenir.
- **Kabul testi:** Canı 4 olan zor bota 5 tick arayla iki ölümcül hasar verilir (ikincisi daha büyük): 20 denemenin en az 18'inde, özellik kapalıyken en çok 2'sinde sağ kalır.

## 4. Pop sonrası baskı
Durum: bekliyor

- **Ne:** Hedef pop'layınca (etkili canı 9 kalır) bot 40 tick baskıya geçer: canı 7'nin üstündeyse elma yemez ve çekilmez, 3 yerine 2 blokta durur, inciyi 10 yerine 6 bloktan itibaren atar. Hedef kılıçla pop'layacak kadar düşükse önce kılıçla vurur, crystal'i 2–6 tick sonra patlatır; zayıf vuruştan sonra crystal hasarının çoğu bağışıklığı aşar.
- **Neden:** Oyuncu, pop sonrası ilk iki saniyede sakin kalıp toparlanmayı çalışır.
- **Kabul testi:** 24 maçta hedefin pop'undan sonraki 15 tick içinde hasar veren yeni saldırı oranı en az %70'tir ve kapalıya göre en az 15 puan yüksektir.

## 5. Alçak zemin (low ground)
Durum: bekliyor

- **Ne:** `Mover.score` yükseklik farkına bakmıyor. Bot hedefle aynı kottaki ya da 1–2 blok alçaktaki yönlere artı, en az 1 blok yüksektekilere eksi puan verir; yüksekte kaldıysa 40 tick içinde iner. Zorluk farkı: kolay bakmaz, orta yarım ağırlık, zor ve usta tam ağırlık.
- **Neden:** Oyuncu konum üstünlüğünü ve kenarda (ledge) yakalanmamayı öğrenir.
- **Kabul testi:** ±2 blok kademeli arenada 24 maç: hedef 6 bloktan yakınken bot sürenin en çok %20'sinde hedeften en az 1 blok yüksektedir; aldığı ham hasar kapalıya göre en az %10 azalır.

## 6. İnsansı nişan
Durum: bekliyor

- **Ne:** `Aim.rotate` sapmayı her tick yeniden çekiyor; kolay botun kafası her tick ~4° titriyor (hesap, doğrulanmalı). Sapma, 10–20 tick'te bir yumuşakça değişen tek bir kaymaya dönüşür; dönüş hızlanarak başlar, hedefe yaklaşınca yavaşlar. Ustanın dönüş sınırı 180° yerine 90°/tick, sapması 0,3° olur.
- **Neden:** Oyuncu robot değil insan görür ve botun bakışından niyetini okumayı öğrenir.
- **Kabul testi:** Duran hedefe bakan kolay botun 200 tick'lik kaydında tick'ler arası açı değişiminin medyanı en çok 0,5°'dir ve dönüş sınırı hiç aşılmaz. Ustanın 24 maçta patlattığı crystal sayısı kapalıya göre en çok %15 düşer.

## 7. Güvenli anchor
Durum: bekliyor

- **Ne:** Bot anchor'ı doldurduktan sonra kendine bakan yanına, zemine tıklayarak glowstone (yoksa obsidyen) koyar; sonra bu bloğun üstünden anchor'ın üst yüzüne tıklayıp patlatır. Tek blok, 2 blok mesafedeki botun ham hasarını ~51'den ~1'e indirir (hesap, doğrulanmalı). Kullanma oranı: kolay 0, orta %40, zor %80, usta %100.
- **Neden:** Oyuncu, bedel ödemeden anchor patlatan rakibi tanır ve tekniği kendisi de öğrenir.
- **Kabul testi:** Usta, kuklaya karşı 20 anchor patlatmasında medyan olarak en çok 5 ham hasar alır, kuklaya en az 35 ham hasar verir.

## 8. Crystal engelleme
Durum: bekliyor

- **Ne:** Bugün bot yalnız konmuş crystal'e tepki veriyor. Rakip bota 3 bloktan yakına obsidyen koyunca bot, crystal gelmeden o obsidyenin üstüne blok koyar. Tepki: usta 2–3, zor 4–5, orta 6–8 tick (yarı olasılıkla); kolay yapmaz.
- **Neden:** Oyuncu tek noktaya bağlı kalmamayı, hızlı ve değişken yerleştirmeyi öğrenir.
- **Kabul testi:** Kukla botun 2 blok yanına obsidyen koyar, 8 tick sonra crystal koymayı dener: usta 20 denemenin en az 14'ünde engeller, kolay hiç engellemez.

## 9. Kalkan kırma ve anında crystal
Durum: bekliyor

- **Ne:** Kitte balta yok ve hasar tahmini kalkanı hesaba katmıyor. Hedef kalkanla blokluyorsa bot baltayla vurup kalkanı 100 tick kapatır ve 10 tick içinde crystal patlatır; bloklanan vuruş bağışıklığı 0 hasarla başlattığı için beklemesi gerekmez. Hotbar dolu olduğundan balta envanterde durur, gerekince kazmayla yer değiştirir; vuramıyorsa crystal'i hedefin arkasına koyar.
- **Neden:** Oyuncu kalkana fazla güvenmemeyi ve kalkan düşünce hemen çekilmeyi öğrenir.
- **Kabul testi:** Kalkanı sürekli bota dönük tutan kukla: 20 denemenin en az 17'sinde kalkan 40 tick içinde bekleme süresine girer, en az 13'ünde sonraki 10 tick içinde crystal hasarı alır.

## 10. Siper kırma (kazma)
Durum: bekliyor

- **Ne:** Kitteki kazma hiç kullanılmıyor; oyuncu kendini obsidyenle kapatırsa bot çaresiz kalabilir. Hedef 5 blok içindeyken 30 tick saldırı bulunamazsa bot hedefin baş hizasındaki obsidyeni kazar (yerdeyken ~43 tick; hesap, doğrulanmalı), kalan alt bloğun üstüne crystal koyup patlatır. Kazarken `dangerLoss` 3'ü geçerse bırakır.
- **Neden:** Oyuncu, sipere girmenin süreli bir çözüm olduğunu ve ne zaman çıkması gerektiğini öğrenir.
- **Kabul testi:** 2 blok yüksek obsidyenle dört yandan çevrili kukla: usta 20 denemenin en az 15'inde 160 tick içinde crystal hasarı verir.

## 11. Güvenli toparlanma
Durum: bekliyor

- **Ne:** Bugün çekilme yalnız 9 bloğa yürümek; bot elmayı (32 tick) siper almadan yiyor. Totemi 1'e ya da etkili canı 8'in altına inince inci hazırsa hedeften en az 12 blok uzağa atar, değilse araya 2 blok yüksek obsidyen diker, sonra yer. Yerken yakınına crystal konursa yemeyi bırakıp uzaklaşır.
- **Neden:** Oyuncu, toparlanan rakibi kovalamayı ve siperi aşmayı çalışır.
- **Kabul testi:** Canı 6, totemi 1 olan ustaya zor bir bot saldırır: 20 denemenin en az 12'sinde usta 100 tick içinde elmayı totem kaybetmeden bitirir; bu sayı kapalıya göre en az 5 fazladır.

## 12. Çift anchor
Durum: bekliyor

- **Ne:** Kod, bağışıklık sürerken yeni anchor koymayı sınırlamıyor; bot peş peşe birkaç tane koyabilir (ölçülmedi). Zor ve usta ilk anchor'ı patlatınca hedefin uçuş yoluna en çok 1 yedek anchor koyup doldurur ve ilk patlamadan 10–12 tick sonra onu patlatır.
- **Neden:** Oyuncu, dolu anchor görünce uzaklaşmayı ve crystal dışındaki pop kaynağını tanımayı öğrenir.
- **Kabul testi:** Yalnız anchor kullanan usta 20 denemenin en az 11'inde iki patlamayı 10–13 tick arayla yapar ve ikisi de kuklaya ham ≥ 30 hasar verir. Bekleyen anchor sayısı hiçbir tick'te 1'i geçmez.

## 13. Totem ekonomisi
Durum: bekliyor

- **Ne:** `Tactics.value` kendi pop'unu sabit cezayla tartıyor, kalan totem sayısına bakmıyor. Bot kendi totem sayısını ve rakipte gördüğü pop sayısını takasa katar: öndeyken ceza × 0,6, gerideyken × 1,5, son totemde pop takası yok. Rakibin envanterine bakmaz, yalnız gördüğü pop'ları sayar.
- **Neden:** Oyuncu, duruma göre risk alan bir rakibe karşı takas kararı vermeyi çalışır.
- **Kabul testi:** 24 maçta kendi patlamasıyla ölen bot en çok 1'dir; botun kendi patlamasından yediği pop, rakibine yaptırdığı pop'un %35'ini geçmez.

## 14. XP ile zırh tamiri
Durum: bekliyor

- **Ne:** Kitte 2 deste XP şişesi ve Mending var, bot kullanmıyor. Bir zırh parçası %35 dayanıklılığın altına inince ve hedef 6 bloktan uzaksa bot ayağının dibine 4 tick'te bir şişe atar; daha sık atmak tamiri hızlandırmaz. En düşük parça %60'a çıkınca (~11 sn; hesap, doğrulanmalı) ya da hedef yaklaşınca bırakır.
- **Neden:** Oyuncu uzun maçta tamir anını kollamayı ve tamir eden rakibi cezalandırmayı öğrenir.
- **Kabul testi:** Bütün zırhı %20 dayanıklılıkta, hedefi 12 blok uzakta duran bot 20 denemenin en az 17'sinde 300 tick içinde en düşük parçasını en az %40'a çıkarır; hedef 6 bloktan yakınken 0 şişe atar.

## 15. Maç istatistiği
Durum: bekliyor

- **Ne:** `Brain`'de 5 sayaç var ama oyuncu görmüyor. `/cbot istatistik` ve maç sonu özeti iki taraf için şunları gösterir: pop, patlatma ve boşa patlatma, hit-crystal ve d-tap başarısı, ortalama yeniden totem süresi (tick), verilen ve alınan hasar. Aynı veri sunucudaki dosyaya maç başına 1 satır JSON olarak eklenir.
- **Neden:** Oyuncu hangi beceride geliştiğini sayıyla görür; Testçi de ölçümleri buradan okur.
- **Kabul testi:** 8 maç (1 koşu) sonunda dosyada 8 geçerli JSON satırı vardır; pop ve hasar değerleri, testin sunucu olaylarından saydığıyla aynıdır.

## 16. Antrenman modları
Durum: bekliyor

- **Ne:** `/cbot calis totem`: bot 40–100 tick'te bir tek pop'luk saldırı yapar, arkasını getirmez ve oyuncunun yeniden totem süresini yazar. `/cbot calis hedef`: bot saldırmaz, sınırsız totemle yan yürüyüp zıplar, oyuncunun hit-crystal ve d-tap başarısını sayar.
- **Neden:** Oyuncu tek bir beceriyi maç baskısı olmadan tekrar eder.
- **Kabul testi:** `totem` modunda sınırsız totemli kukla 2000 tick'te ölmez, en az 15 pop alır ve yazılan süre gerçek süreyle ±1 tick uyuşur. `hedef` modunda bot 2000 tick'te 0 saldırı yapar.

## 17. Düello turu
Durum: bekliyor

- **Ne:** `/cbot duello <tur>`: iki taraf başlangıç noktasına döner, can ve kit yenilenir, 60 tick geri sayım yapılır. İlk `<tur>` galibiyete ulaşan kazanır; her turdan sonra skor gösterilir.
- **Neden:** Oyuncu dağınık dövüş yerine gerçek düello düzeninde çalışır ve ilerlemesini skorla görür.
- **Kabul testi:** 3 galibiyetlik bot–bot serisi elle müdahalesiz biter. Her tur başında iki taraf tam canda, tam totemle ve başlangıç noktasının 1 blok yakınındadır; geri sayımda alınan hasar 0'dır.

## 18. Arena kaydı ve sıfırlama
Durum: bekliyor

- **Ne:** Komutla seçilen alan (en çok 65×65×40) kaydedilir. Maç ya da tur bitince bloklar tick başına en çok 5000 blok yazılarak eski hâline döner; kalan crystal, eşya ve ateş silinir.
- **Neden:** Oyuncu, kraterleri elle onarmadan arka arkaya maç yapar.
- **Kabul testi:** 1200 tick'lik bir maçtan sonra blok farkı 0, alanda kalan crystal ve eşya 0'dır; sıfırlama en çok 100 tick sürer.

## 19. Ping simülasyonu
Durum: bekliyor

- **Ne:** `reaction` yalnız crystal'lere uygulanıyor, bot hedefin yerini anında biliyor. `/cbot ping <ms>` (0–250) ile bot hedefin konumunu, elindeki eşyayı ve pop'unu ping/2 geç görür; kendi işlemleri de ping/2 geç uygulanır (50 ms = 1 tick).
- **Neden:** Oyuncu, gerçek sunuculardaki gecikmeli rakibe göre zamanlama çalışır.
- **Kabul testi:** Kukla botun yanına crystal koyar ve botun ilk tepkisi ölçülür: medyan, 0 ms'ye göre 100 ms'de 2±1, 200 ms'de 4±1 tick gecikir.

## 20. Uyarlanan zorluk
Durum: bekliyor

- **Ne:** `/cbot seviye uyarla`: son 5 turun sonucuna göre bot tık arası, totem süresi ve dönüş hızını iki komşu seviye arasında %10'luk adımlarla kaydırır. Hedef, oyuncunun turların yaklaşık yarısını kazanmasıdır.
- **Neden:** Oyuncu ne ezilir ne sıkılır, hep sınırında çalışır.
- **Kabul testi:** Uyarlanan bot sabit orta bota karşı 40 tur oynar; son 20 turun 6–14'ünü kazanır.

---

Teknik adları için kaynaklar (yalnız arama özetleri okunabildi, sayfalar bu ortamdan açılmadı): [Crystal Practice botu](https://modrinth.com/project/dwVY5imH), [MC-259906 (d-tap tarifi)](https://bugs-legacy.mojang.com/browse/MC-259906), [Crystal PvP mekanikleri](https://www.mc-mod.net/crystal-pvp-mechanics-explained/).
