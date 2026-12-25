# Crystal PvP Botu (Mineflayer)

Minecraft **26.1** sunucuna oyuncu olarak girip seninle crystal PvP yapan antrenman botu.
Crystal, anchor, kılıç, totem, altın elma ve inci kullanır. Mod gerekmez.

## Kurulum

1. [Node.js](https://nodejs.org) 22 ya da üstünü kur.
2. Bu klasörde `npm install` çalıştır.
3. `npm start` yaz. İlk açılışta `ayarlar.json` oluşur.
4. Dosyayı doldurup `npm start` ile yeniden başlat. Kapatmak için `Ctrl+C`.

| Ayar | Anlamı |
|---|---|
| `sunucu`, `port` | Sunucunun adresi |
| `kullaniciAdi` | Botun adı (`microsoft` girişinde hesabın e-postası) |
| `giris` | Sunucuda `online-mode=false` ise `offline`, değilse `microsoft` (bota ayrı hesap gerekir) |
| `seviye` | `kolay`, `orta`, `zor`, `usta` |
| `sahipler` | Bota komut verebilen oyuncular: `["SeninAdın"]` |
| `otoKit` | Bot her doğduğunda kitini kendisi alsın (operatör olmalı) |
| `kitKomutu` | Operatör değilse yazacağı komut, örneğin `/kit pvp` |

Bot kitini kendisi alabilsin diye sunucuda `/op <botun adı>` yaz.

## Oyunda

Sohbete ya da bota `/msg` ile yaz:

| Komut | Ne yapar |
|---|---|
| `!kit` | İkinize de crystal kiti verir (**çantandakilerin üstüne yazar**) |
| `!baslat [isim]` | Dövüşe başlar; isim yoksa en yakın oyuncuyla |
| `!dur` / `!devam` | Duraklatır / sürdürür |
| `!seviye <ad>` | Zorluğu değiştirir |
| `!cik` | Bot sunucudan çıkar |

Dövüş blokları kırar. Kendi sunucunda ya da bota izin verilen yerde kullan.

## Geliştirme

```sh
node test/calistir.js                # bütün testler
node test/calistir.js totem          # ada göre
node test/lab.js usta orta stone 5   # ölçüm düellosu
```

Testler 26.1 sunucusu ister: `SUNUCU=adres:port` (RCON bir üst portta) ile var olanı kullanır ya da
`MOJANG_EULA=kabul` verirsen (Mojang'ın [sözleşmesini](https://aka.ms/MinecraftEULA) kabul edersen) resmî sunucuyu indirip açar.
