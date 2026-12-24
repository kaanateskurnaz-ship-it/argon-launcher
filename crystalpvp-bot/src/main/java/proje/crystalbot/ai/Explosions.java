package proje.crystalbot.ai;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** 26.1'in patlama hasarının birebir hesabı (ServerExplosion, Player.hurtServer, CombatRules). */
public final class Explosions {
	public static final float CRYSTAL = 6.0F;
	public static final float ANCHOR = 5.0F;

	private Explosions() {
	}

	/** Gövdenin patlamayı gören oranı; {@code view} henüz konmamış blokları da içerebilir. */
	public static float exposure(BlockGetter view, Vec3 center, AABB bb, Entity entity) {
		double xs = 1.0 / ((bb.maxX - bb.minX) * 2.0 + 1.0);
		double ys = 1.0 / ((bb.maxY - bb.minY) * 2.0 + 1.0);
		double zs = 1.0 / ((bb.maxZ - bb.minZ) * 2.0 + 1.0);
		double xOffset = (1.0 - Math.floor(1.0 / xs) * xs) / 2.0;
		double zOffset = (1.0 - Math.floor(1.0 / zs) * zs) / 2.0;
		int hits = 0;
		int count = 0;
		for (double xx = 0.0; xx <= 1.0; xx += xs) {
			for (double yy = 0.0; yy <= 1.0; yy += ys) {
				for (double zz = 0.0; zz <= 1.0; zz += zs) {
					Vec3 from = new Vec3(
						Mth.lerp(xx, bb.minX, bb.maxX) + xOffset, Mth.lerp(yy, bb.minY, bb.maxY), Mth.lerp(zz, bb.minZ, bb.maxZ) + zOffset
					);
					if (view.clip(new ClipContext(from, center, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, entity)).getType() == HitResult.Type.MISS) {
						hits++;
					}
					count++;
				}
			}
		}
		return count == 0 ? 0.0F : (float)hits / count;
	}

	/** Zırhtan önceki hasar. */
	public static float raw(Vec3 center, float radius, Vec3 feet, float exposure) {
		float doubleRadius = radius * 2.0F;
		double dist = Math.sqrt(feet.distanceToSqr(center)) / doubleRadius;
		if (dist > 1.0) {
			return 0.0F;
		}
		double pow = (1.0 - dist) * exposure;
		return (float)((pow * pow + pow) / 2.0 * 7.0 * doubleRadius + 1.0);
	}

	/** Bir oyuncunun o tick'teki savunması; aday noktalar için yüzlerce kez sorulduğundan bir kez hesaplanır. */
	public static final class Victim {
		private final ServerPlayer player;
		private final DamageSource source;
		private final Difficulty difficulty;
		private final int armor;
		private final float toughness;
		private final float protection;
		private final int resistance;
		/** Can + absorption. */
		public final float health;

		public Victim(ServerPlayer player, DamageSource source) {
			ServerLevel level = player.level();
			this.player = player;
			this.source = source;
			this.difficulty = level.getDifficulty();
			this.armor = player.getArmorValue();
			this.toughness = (float)player.getAttributeValue(Attributes.ARMOR_TOUGHNESS);
			this.protection = EnchantmentHelper.getDamageProtection(level, player, source);
			MobEffectInstance effect = player.getEffect(MobEffects.RESISTANCE);
			this.resistance = effect == null || source.is(DamageTypeTags.BYPASSES_RESISTANCE) ? 0 : effect.getAmplifier() + 1;
			this.health = player.getHealth() + player.getAbsorptionAmount();
		}

		/**
		 * Can + absorption'dan ne kadar gideceği.
		 *
		 * @param iframes hâlâ süren hasar bekleme süresini hesaba kat
		 */
		public float loss(float raw, boolean iframes) {
			if (raw <= 0.0F || this.player.getAbilities().invulnerable) {
				return 0.0F;
			}
			float damage = raw;
			if (this.source.scalesWithDifficulty()) {
				damage = switch (this.difficulty) {
					case PEACEFUL -> 0.0F;
					case EASY -> Math.min(damage / 2.0F + 1.0F, damage);
					case NORMAL -> damage;
					case HARD -> damage * 3.0F / 2.0F;
				};
			}
			if (iframes && this.player.invulnerableTime > 10) {
				damage -= this.player.lastHurt;
			}
			if (damage <= 0.0F) {
				return 0.0F;
			}
			damage = CombatRules.getDamageAfterAbsorb(this.player, damage, this.source, this.armor, this.toughness);
			damage = Math.max(damage * (25 - this.resistance * 5) / 25.0F, 0.0F);
			return this.protection > 0.0F ? CombatRules.getDamageAfterMagicAbsorb(damage, this.protection) : damage;
		}
	}
}
