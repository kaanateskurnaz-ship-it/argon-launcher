package proje.crystalbot.ai;

import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * Botun insan sınırları. Süreler tick (1 tick = 50 ms).
 *
 * @param reaction     rakibin yeni crystal'ına tepki vermeden önce geçen süre
 * @param clickDelay   iki tık arası en kısa süre
 * @param clickJitter  tık arasına eklenen rastgele süre
 * @param turnSpeed    tick başına en fazla dönüş (derece)
 * @param aimError     nişan sapması (derece)
 * @param totemDelay   totem patladıktan sonra yenisini takma süresi
 * @param anchorChance uygun olduğunda anchor kullanma isteği (0-1)
 * @param lead         hedefin hareketini kaç tick önceden hesaplar
 * @param dtap         hasar bekleme süresinin bitmesini kollayıp tam zamanında patlatır
 * @param selfWeight   kendine gelecek hasara verdiği önem
 */
public enum Skill {
	KOLAY("kolay", 10, 8, 5, 14.0F, 4.0F, 26, 0.0F, 0, false, 0.45F),
	ORTA("orta", 6, 4, 3, 28.0F, 2.0F, 14, 0.25F, 1, false, 0.6F),
	ZOR("zor", 3, 2, 1, 60.0F, 0.8F, 7, 0.5F, 2, true, 0.75F),
	USTA("usta", 1, 1, 0, 180.0F, 0.0F, 2, 0.8F, 2, true, 0.85F);

	public final String id;
	public final int reaction;
	public final int clickDelay;
	public final int clickJitter;
	public final float turnSpeed;
	public final float aimError;
	public final int totemDelay;
	public final float anchorChance;
	public final int lead;
	public final boolean dtap;
	public final float selfWeight;

	Skill(
		String id, int reaction, int clickDelay, int clickJitter, float turnSpeed, float aimError, int totemDelay,
		float anchorChance, int lead, boolean dtap, float selfWeight
	) {
		this.id = id;
		this.reaction = reaction;
		this.clickDelay = clickDelay;
		this.clickJitter = clickJitter;
		this.turnSpeed = turnSpeed;
		this.aimError = aimError;
		this.totemDelay = totemDelay;
		this.anchorChance = anchorChance;
		this.lead = lead;
		this.dtap = dtap;
		this.selfWeight = selfWeight;
	}

	public static @Nullable Skill byId(String id) {
		String key = id.toLowerCase(Locale.ROOT);
		for (Skill d : values()) {
			if (d.id.equals(key)) {
				return d;
			}
		}
		return null;
	}
}
