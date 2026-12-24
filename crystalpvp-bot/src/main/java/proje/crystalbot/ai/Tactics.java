package proje.crystalbot.ai;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import proje.crystalbot.bot.BotPlayer;

/** O tick'te yapılabilecek saldırıları bulur, verilen/alınan hasara göre puanlar. */
final class Tactics {
	/** Bundan düşük kazançlı işe tık harcanmaz. */
	private static final double MIN_SCORE = 0.8;
	private static final int CLICK_CANDIDATES = 8;

	enum Kind {
		BREAK, CRYSTAL, BASE, ANCHOR, CHARGE, BLOW, MELEE;

		boolean explodes() {
			return this == BREAK || this == BLOW;
		}
	}

	/** @param click BREAK ve MELEE dışında tıklanacak yüzey */
	record Option(Kind kind, double score, @Nullable Entity entity, @Nullable BlockPos pos, @Nullable BlockHitResult click, Vec3 aim) {
	}

	private record Candidate(Kind kind, double score, @Nullable Entity entity, @Nullable BlockPos pos) {
	}

	private final BotPlayer bot;
	private final ServerPlayer foe;
	private final ServerLevel level;
	private final Skill skill;
	private final boolean totemReady;
	private final Explosions.Victim me;
	private final Explosions.Victim him;
	private final Vec3 eye;
	/** Rakibin patlama anında olması beklenen yer. */
	private final Vec3 aheadFeet;
	private final AABB aheadBox;
	private final List<Entity> nearby;
	private final List<Candidate> candidates = new ArrayList<>();
	private boolean holding;
	private @Nullable Vec3 danger;
	private float dangerLoss;

	Tactics(BotPlayer bot, ServerPlayer foe, boolean totemReady) {
		this.bot = bot;
		this.foe = foe;
		this.level = bot.level();
		this.skill = bot.settings().skill;
		this.totemReady = totemReady;
		DamageSource source = this.level.damageSources().explosion(bot, bot);
		this.me = new Explosions.Victim(bot, source);
		this.him = new Explosions.Victim(foe, source);
		this.eye = bot.getEyePosition();
		Vec3 ahead = foe.getKnownMovement().scale(this.skill.lead);
		if (!this.level.noCollision(foe, foe.getBoundingBox().move(ahead).deflate(0.01))) {
			ahead = Vec3.ZERO;
		}
		this.aheadFeet = foe.position().add(ahead);
		this.aheadBox = foe.getBoundingBox().move(ahead);
		this.nearby = this.level.getEntities((Entity)null, foe.getBoundingBox().minmax(bot.getBoundingBox()).inflate(5.0));
	}

	/** Botu en çok tehdit eden crystal; yoksa null. */
	@Nullable Vec3 danger() {
		return this.danger;
	}

	float dangerLoss() {
		return this.dangerLoss;
	}

	float myHealth() {
		return this.me.health;
	}

	float foeHealth() {
		return this.him.health;
	}

	@Nullable Option best(boolean anchors, boolean melee) {
		this.crystals();
		this.spots(anchors && !RespawnAnchorBlock.canSetSpawn(this.level, this.foe.blockPosition()));
		if (melee) {
			this.melee();
		}
		this.candidates.sort(Comparator.comparingDouble(Candidate::score).reversed());
		int tried = 0;
		for (Candidate c : this.candidates) {
			if (++tried > CLICK_CANDIDATES) {
				break;
			}
			Option option = this.reach(c);
			if (option != null) {
				return option;
			}
		}
		return null;
	}

	private void crystals() {
		for (Entity entity : this.nearby) {
			if (!(entity instanceof EndCrystal crystal) || crystal.isRemoved()) {
				continue;
			}
			Vec3 center = crystal.position();
			float cost = this.loss(this.me, this.bot, this.bot.position(), this.bot.getBoundingBox(), center, Explosions.CRYSTAL, this.level, true);
			if (cost > this.dangerLoss) {
				this.dangerLoss = cost;
				this.danger = center;
			}
			if (crystal.tickCount < this.skill.reaction || !this.inHitRange(crystal.getBoundingBox())) {
				continue;
			}
			float raw = this.rawOn(this.foe, this.foe.position(), this.foe.getBoundingBox(), center, Explosions.CRYSTAL, this.level);
			float now = this.him.loss(raw, true);
			if (this.skill.dtap && this.foe.invulnerableTime > 10) {
				float full = this.him.loss(raw, false);
				if (full > 2.0F && now < full * 0.75F && now < this.him.health) {
					// hasar bekleme süresi bitince tam vurur; crystal'ı elde tut
					this.holding = true;
					continue;
				}
			}
			this.add(Kind.BREAK, this.value(now, cost), 1, crystal, null);
		}
	}

	private void spots(boolean anchors) {
		BlockPos origin = this.foe.blockPosition();
		BlockState obsidian = Blocks.OBSIDIAN.defaultBlockState();
		BlockState air = Blocks.AIR.defaultBlockState();
		for (BlockPos cursor : BlockPos.betweenClosed(origin.offset(-3, -3, -3), origin.offset(3, 2, 3))) {
			if (cursor.distToCenterSqr(this.eye.x, this.eye.y, this.eye.z) > 27.0) {
				continue;
			}
			BlockState state = this.level.getBlockState(cursor);
			boolean base = state.is(Blocks.OBSIDIAN) || state.is(Blocks.BEDROCK);
			boolean free = !base && state.canBeReplaced();
			boolean anchor = state.is(Blocks.RESPAWN_ANCHOR);
			if (!base && !free && !anchor) {
				continue;
			}
			BlockPos pos = cursor.immutable();
			if (anchor) {
				if (anchors) {
					boolean charged = state.getValue(RespawnAnchorBlock.CHARGE) > 0;
					this.blast(charged ? Kind.BLOW : Kind.CHARGE, charged ? 1 : 2, pos, Vec3.atCenterOf(pos), Explosions.ANCHOR, new OverlayView(this.level, pos, air));
				}
				continue;
			}
			if (free && (!this.supported(pos) || this.bodyIn(pos))) {
				continue;
			}
			if (free && anchors) {
				this.blast(Kind.ANCHOR, 3, pos, Vec3.atCenterOf(pos), Explosions.ANCHOR, this.level);
			}
			if (this.holding || !this.crystalFits(pos.above())) {
				continue;
			}
			Vec3 center = Vec3.atBottomCenterOf(pos.above());
			if (!this.inHitRange(new AABB(center.x - 1.0, center.y, center.z - 1.0, center.x + 1.0, center.y + 2.0, center.z + 1.0))) {
				continue;
			}
			if (base) {
				this.blast(Kind.CRYSTAL, 2, pos, center, Explosions.CRYSTAL, this.level);
			} else {
				this.blast(Kind.BASE, 3, pos, center, Explosions.CRYSTAL, new OverlayView(this.level, pos, obsidian));
			}
		}
	}

	private void blast(Kind kind, int clicks, BlockPos pos, Vec3 center, float radius, BlockGetter view) {
		// tam açıkta bile azsa ışın hesabına girme
		if (this.him.loss(Explosions.raw(center, radius, this.aheadFeet, 1.0F), false) < 1.5F) {
			return;
		}
		boolean now = kind.explodes();
		float gain = this.him.loss(this.rawOn(this.foe, this.aheadFeet, this.aheadBox, center, radius, view), now);
		if (gain < MIN_SCORE) {
			return;
		}
		float cost = this.loss(this.me, this.bot, this.bot.position(), this.bot.getBoundingBox(), center, radius, view, now);
		this.add(kind, this.value(gain, cost), clicks, null, pos);
	}

	private void melee() {
		if (this.foe.isAlive() && this.inHitRange(this.foe.getBoundingBox())) {
			this.add(Kind.MELEE, this.foe.onGround() ? 2.5 : 1.5, 1, this.foe, null);
		}
	}

	private void add(Kind kind, double value, int clicks, @Nullable Entity entity, @Nullable BlockPos pos) {
		double score = value * Math.pow(0.9, clicks - 1);
		if (score >= MIN_SCORE) {
			this.candidates.add(new Candidate(kind, score, entity, pos));
		}
	}

	/** Rakibin kaybı eksi kendi kaybım; ölüm ve totem ayrıca tartılır. */
	private double value(float gain, float cost) {
		double value = Math.min(gain, this.him.health) + (gain >= this.him.health ? 8.0 : 0.0);
		if (cost >= this.me.health) {
			if (!this.totemReady) {
				return Double.NEGATIVE_INFINITY;
			}
			return value - this.skill.selfWeight * (this.me.health + 12.0);
		}
		return value - this.skill.selfWeight * cost;
	}

	private float loss(Explosions.Victim victim, Entity entity, Vec3 feet, AABB box, Vec3 center, float radius, BlockGetter view, boolean iframes) {
		return victim.loss(this.rawOn(entity, feet, box, center, radius, view), iframes);
	}

	private float rawOn(Entity entity, Vec3 feet, AABB box, Vec3 center, float radius, BlockGetter view) {
		if (feet.distanceToSqr(center) > 4.0 * radius * radius) {
			return 0.0F;
		}
		return Explosions.raw(center, radius, feet, Explosions.exposure(view, center, box, entity));
	}

	private boolean inHitRange(AABB box) {
		double range = this.bot.entityInteractionRange();
		return box.distanceToSqr(this.eye) < range * range;
	}

	private boolean crystalFits(BlockPos above) {
		if (!this.level.isEmptyBlock(above)) {
			return false;
		}
		AABB space = new AABB(above.getX(), above.getY(), above.getZ(), above.getX() + 1.0, above.getY() + 2.0, above.getZ() + 1.0);
		for (Entity entity : this.nearby) {
			if (!entity.isRemoved() && !entity.isSpectator() && entity.getBoundingBox().intersects(space)) {
				return false;
			}
		}
		return true;
	}

	/** Bloğun yerinde yapıyı engelleyen biri var mı. */
	private boolean bodyIn(BlockPos pos) {
		AABB space = new AABB(pos);
		for (Entity entity : this.nearby) {
			if (!entity.isRemoved() && entity.blocksBuilding && entity.getBoundingBox().intersects(space)) {
				return true;
			}
		}
		return false;
	}

	private boolean supported(BlockPos pos) {
		for (Direction side : Direction.values()) {
			if (this.canPlaceAgainst(pos.relative(side))) {
				return true;
			}
		}
		return false;
	}

	private boolean canPlaceAgainst(BlockPos pos) {
		BlockState state = this.level.getBlockState(pos);
		return !state.canBeReplaced() && !state.is(Blocks.RESPAWN_ANCHOR) && !state.getShape(this.level, pos).isEmpty();
	}

	private @Nullable Option reach(Candidate c) {
		if (c.entity != null) {
			Vec3 point = Clicker.findBody(this.bot, c.entity);
			return point == null ? null : new Option(c.kind, c.score, c.entity, null, null, point);
		}
		BlockPos pos = c.pos;
		if (c.kind != Kind.BASE && c.kind != Kind.ANCHOR) {
			BlockHitResult hit = Clicker.findFace(this.bot, pos, face -> true);
			return hit == null ? null : new Option(c.kind, c.score, null, pos, hit, hit.getLocation());
		}
		for (Direction side : Direction.values()) {
			BlockPos support = pos.relative(side);
			if (!this.canPlaceAgainst(support)) {
				continue;
			}
			BlockHitResult hit = Clicker.findFace(this.bot, support, face -> face == side.getOpposite());
			if (hit != null) {
				return new Option(c.kind, c.score, null, pos, hit, hit.getLocation());
			}
		}
		return null;
	}
}
