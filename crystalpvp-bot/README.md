# Crystal PvP Botu

Minecraft Java **26.1** için antrenman rakibi. Komutla çağırırsın, seninle crystal PvP yapar: crystal, obsidyen, respawn anchor, kılıç, totem, inci ve altın elma kullanır. Hile değildir; oyunun içinde gerçek oyuncu kurallarıyla dövüşen sahte bir oyuncudur.

## Kurulum

1. 26.1 için [Fabric](https://fabricmc.net/use/) kur (Java 25 gerekir).
2. [Fabric API](https://modrinth.com/mod/fabric-api) ve `crystalpvp-bot-….jar` dosyasını `mods` klasörüne koy.
3. Tek oyunculu bir dünya aç; hile açık olmak zorunda değil. Sunucuda da çalışır: mod yalnız sunucuya kurulur, komutu operatörler kullanır.

## Komutlar

| Komut | Ne yapar |
|---|---|
| `/cbot kit` | Botun kitini sana da verir; eski eşyaların çantanda kalır, sığmayan yere düşer |
| `/cbot baslat [seviye]` | Botu çağırır: `kolay`, `orta`, `zor`, `usta` |
| `/cbot seviye <seviye>` | Zorluğu değiştirir |
| `/cbot dur` / `/cbot devam` | Dövüşü duraklatır / sürdürür |
| `/cbot totem <0-24>` | Botun totem sayısı (sonraki doğuşta) |
| `/cbot canlanma <true/false>` | Ölünce geri gelsin mi |
| `/cbot sil` | Botları kaldırır |

Dövüş blokları kırar; boş bir dünyada oyna.

## Geliştirme

Java 25 ile:

```sh
./gradlew build                  # mod dosyası: build/libs/
./test.sh                        # gerçek 26.1 sunucusunda bütün testler
./test.sh 'fight_tests_*'        # ada göre
./test.sh lab usta orta stone    # 8 ölçüm düellosu: A, B, zemin
```

Sıradaki fikirler: [FIKIRLER.md](FIKIRLER.md)
