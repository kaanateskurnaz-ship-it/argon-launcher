package proje.crystalbot.ai;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import proje.crystalbot.bot.BotPlayer;

/** Başını sınırlı hızla ve seviyeye göre sapmayla çevirir. */
final class Aim {
	private final BotPlayer bot;

	Aim(BotPlayer bot) {
		this.bot = bot;
	}

	void at(Vec3 point) {
		Vec3 d = point.subtract(this.bot.getEyePosition());
		float yaw = (float)(Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90.0F;
		float pitch = (float)-(Mth.atan2(d.y, d.horizontalDistance()) * Mth.RAD_TO_DEG);
		this.rotate(yaw, pitch);
	}

	void rotate(float yaw, float pitch) {
		Skill skill = this.bot.settings().skill;
		float dYaw = Mth.wrapDegrees(yaw - this.bot.getYRot());
		float dPitch = pitch - this.bot.getXRot();
		float length = Mth.sqrt(dYaw * dYaw + dPitch * dPitch);
		if (length > skill.turnSpeed) {
			dYaw *= skill.turnSpeed / length;
			dPitch *= skill.turnSpeed / length;
		} else if (skill.aimError > 0.0F) {
			dYaw += (float)this.bot.getRandom().nextGaussian() * skill.aimError;
			dPitch += (float)this.bot.getRandom().nextGaussian() * skill.aimError * 0.5F;
		}
		this.bot.setYRot(Mth.wrapDegrees(this.bot.getYRot() + dYaw));
		this.bot.setXRot(Mth.clamp(this.bot.getXRot() + dPitch, -90.0F, 90.0F));
	}
}
