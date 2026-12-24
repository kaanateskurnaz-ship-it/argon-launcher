#!/bin/sh
# Oyun içi testleri gerçek 26.1 sunucusunda çalıştırır, yalnızca sonucu yazar.
#   ./test.sh                      tüm testler
#   ./test.sh 'fight_tests_*'      adı uyan testler (sınıf_metot, yılan_yazımı)
#   ./test.sh lab usta orta stone  8 ölçüm düellosu: A seviyesi, B seviyesi, zemin bloğu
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
if [ "$1" = lab ]; then
	set -- "-Dfabric-api.gametest.filter=crystalbot-test:lab_*" "-Dcrystalbot.lab=$2,$3,$4"
elif [ -n "$1" ]; then
	set -- "-Dfabric-api.gametest.filter=crystalbot-test:$1"
fi
cd "$work" || exit 1
"${JAVA_HOME:+$JAVA_HOME/bin/}java" "$@" "@$launch" >"$log" 2>&1
code=$?
rm -rf "$work/gametestworld" "$work/world"
grep -E "LAB|Exception in|Encountered an unexpected|failed!|failed at|FAILED|required tests|found no tests|/(ERROR|FATAL)\]" "$log" \
	| grep -vE "server\.properties|publickeys|yggdrasil|Yggdrasil" | sed 's/^\[[0-9:]*\] \[[^]]*\] //' | cut -c1-420
echo "çıkış kodu: $code  (tam günlük: $log)"
exit $code
