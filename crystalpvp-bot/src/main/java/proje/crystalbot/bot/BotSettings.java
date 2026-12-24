package proje.crystalbot.bot;

import java.util.UUID;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import proje.crystalbot.ai.Skill;

/** Bir botun ölse de korunan ayarları. */
public final class BotSettings {
	public Skill skill = Skill.ORTA;
	/** Envanterdeki toplam totem sayısı (elindeki dahil). */
	public int totems = 10;
	/** Ölünce kaç tick sonra geri gelsin; -1 = gelmesin. */
	public int respawnTicks = 60;
	/** Yalnızca bu oyuncuyla dövüş; null = en yakın oyuncu. */
	public @Nullable UUID opponent;
	/** Dövüşmeden durur (hedef tahtası). */
	public boolean paused;
	public Vec3 home = Vec3.ZERO;
	public float homeYaw;
}
