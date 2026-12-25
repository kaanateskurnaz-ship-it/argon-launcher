#!/bin/sh
# Oyun içi testleri gerçek 26.1 sunucusunda çalıştırır, yalnızca sonucu yazar.
#   ./test.sh                      tüm testler
#   ./test.sh 'fight_tests_*'      adı uyan testler (sınıf_metot, yılan_yazımı)
#   ./test.sh lab usta orta stone  8 ölçüm düellosu: A seviyesi, B seviyesi, zemin bloğu
#   ./test.sh soak 5               uzun koşu: 8 bot 5 oyun dakikası dövüşür, bellek ve varlık sayılır
#   ./test.sh yeniden              sıradan sunucuyu dövüş ortasında kapatıp açar, bot izi arar
#                                  (Mojang sözleşmesini kabul etmeni ister)
# Aynı anda birkaç tane çalıştırılabilir; önce bir kez ./gradlew testLaunch derler.
cd "$(dirname "$0")" || exit 1
work=$(mktemp -d /tmp/cbot-test.XXXXXX)
log=$work/log.txt
if [ -z "$SKIP_BUILD" ] && ! ./gradlew -q testLaunch >"$log" 2>&1; then
	grep -E "error:|\.java:[0-9]+: |What went wrong" -A3 "$log" | cut -c1-300 | head -60
	echo "DERLENMEDİ (tam günlük: $log)"
	exit 1
fi
launch=$PWD/build/test-launch.args
java=${JAVA_HOME:+$JAVA_HOME/bin/}java
if [ "$1" = yeniden ]; then
	grep -v -- '-Dfabric-api.gametest' "$launch" >"$work/sunucu.args"
	# Mojang'ın sunucu sözleşmesini (https://aka.ms/MinecraftEULA) betik kendisi onaylamaz, çalıştıran kişi onaylar.
	if [ "$MOJANG_EULA" != kabul ]; then
		echo "Bu test gerçek sunucu açar. Sözleşmeyi kabul ediyorsan: MOJANG_EULA=kabul ./test.sh yeniden"
		exit 2
	fi
	cd "$work" || exit 1
	echo 'eula=true' >eula.txt
	printf 'level-type=minecraft\\:flat\nserver-port=%s\nonline-mode=false\nview-distance=4\nsimulation-distance=4\n' "$((20000 + $$ % 20000))" >server.properties
	"$java" -Dcrystalbot.yeniden=1 @sunucu.args nogui </dev/null >"$log" 2>&1
	"$java" -Dcrystalbot.yeniden=2 @sunucu.args nogui </dev/null >>"$log" 2>&1
	code=1
	grep -q "YENIDEN GEÇTİ" "$log" && ! grep -q "YENIDEN KALDI" "$log" && code=0
	grep -E "YENIDEN|Exception in|Encountered an unexpected|/(ERROR|FATAL)\]" "$log" | sed 's/^\[[0-9:]*\] \[[^]]*\] //' | cut -c1-420
	echo "çıkış kodu: $code  (tam günlük: $log)"
	exit $code
fi
if [ "$1" = lab ]; then
	set -- "-Dfabric-api.gametest.filter=crystalbot-test:lab_*" "-Dcrystalbot.lab=$2,$3,$4"
elif [ "$1" = soak ]; then
	set -- "-Dfabric-api.gametest.filter=crystalbot-test:soak_*" "-Dcrystalbot.soak=${2:-5}"
elif [ -n "$1" ]; then
	set -- "-Dfabric-api.gametest.filter=crystalbot-test:$1"
fi
cd "$work" || exit 1
"$java" "$@" "@$launch" >"$log" 2>&1
code=$?
rm -rf "$work/gametestworld" "$work/world"
grep -E "LAB|SOAK|Exception in|Encountered an unexpected|failed!|failed at|FAILED|required tests|found no tests|/(ERROR|FATAL)\]" "$log" \
	| grep -vE "server\.properties|publickeys|yggdrasil|Yggdrasil" | sed 's/^\[[0-9:]*\] \[[^]]*\] //' | cut -c1-420
echo "çıkış kodu: $code  (tam günlük: $log)"
exit $code
