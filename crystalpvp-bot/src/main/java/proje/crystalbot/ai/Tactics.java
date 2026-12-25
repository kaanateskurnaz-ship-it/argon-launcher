package proje.crystalbot.ai;

import java.util.List;
import java.util.PriorityQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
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
	private static final byte AS_IS = 0;

	enum Kind {
		BREAK, CRYSTAL, BASE, ANCHOR, CHARGE, BLOW, MELEE;

		boolean explodes() {
			return this == BREAK || this == BLOW;
		}
	}

	/** @param click BREAK ve MELEE dışında tıklanacak yüzey */
	record Option(Kind kind, double score, @Nullable Entity entity, @Nullable BlockPos pos, @Nullable BlockHitResult click, Vec3 aim) {
	}

	/** Patlamanın yeri; {@code pretend}, o anda {@code pos}'ta duracak blok. */
	private record Blast(BlockPos pos, Vec3 center, float radius, byte pretend) {
	}

	/**
	 * Işın hesabı pahalı olduğundan patlama önce en iyi ihtimaldeki puanıyla (rakip tam açıkta, bana zarar yok) sıraya
	 * girer; kesin puanı ancak sıra ona gelirse hesaplanır. Eşitlikte önce bulunan öndedir.
	 */
	private static final class Candidate implements Comparable<Candidate> {
		final Kind kind;
		final int clicks;
		final int order;
		final @Nullable Entity entity;
		final @Nullable Blast blast;
		double score;
		/** Rakibin kesin kaybı; henüz hesaplanmadıysa eksi. */
		float gain = -1.0F;
		boolean exact;

		Candidate(Kind kind, int clicks, int order, @Nullable Entity entity, @Nullable Blast blast) {
			this.kind = kind;
			this.clicks = clicks;
			this.order = order;
			this.entity = entity;
			this.blast = blast;
			this.exact = blast == null;
		}

		@Override
		public int compareTo(Candidate other) {
			int byScore = Double.compare(other.score, this.score);
			return byScore != 0 ? byScore : Integer.compare(this.order, other.order);
		}
	}

	private final BotPlayer bot;
	private final ServerPlayer foe;
	private final ServerLevel level;
	private final Skill skill;
	private final boolean totemReady;
	private final Explosions.Victim me;
	private final Explosions.Victim him;
	private final Vec3 eye;
	private final Surroundings blocks;
	/** Rakibin patlama anında olması beklenen yer. */
	private final Vec3 aheadFeet;
	private final AABB aheadBox;
	private final List<Entity> nearby;
	private final PriorityQueue<Candidate> candidates = new PriorityQueue<>();
	private int found;
	private boolean holding;
	private @Nullable Vec3 danger;
	private float dangerLoss;

	Tactics(BotPlayer bot, ServerPlayer foe, Surroundings blocks, boolean totemReady) {
		this.bot = bot;
		this.foe = foe;
		this.level = bot.level();
		this.skill = bot.settings().skill;
		this.totemReady = totemReady;
		// patlatan eldeki silah değil crystal'dır; silahın zırh delmesi hesaba girmez
		DamageSource source = this.level.damageSources().explosion(null, bot);
		this.me = new Explosions.Victim(bot, source);
		this.him = new Explosions.Victim(foe, source);
		this.eye = bot.getEyePosition();
		this.blocks = blocks;
		Vec3 ahead = foe.getKnownMovement().scale(this.skill.lead);
		if (!this.level.noCollision(foe, foe.getBoundingBox().move(ahead).deflate(0.01))) {
			ahead = Vec3.ZERO;
		}
		this.aheadFeet = foe.position().add(ahead);
		this.aheadBox = foe.getBoundingBox().move(ahead);
		this.nearby = this.level.getEntities((Entity)null, foe.getBoundingBox().minmax(bot.getBoundingBox()).inflate(5.0));
		this.crystals();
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

	/**
	 * Şu an tıklanabilecek en kazançlı iş; yoksa null.
	 *
	 * @param build bloğa tıklamak işe yarıyor mu (korumalı bölgede yaramaz)
	 */
	@Nullable Option best(boolean anchors, boolean melee, boolean build) {
		if (build) {
			this.spots(anchors && !RespawnAnchorBlock.canSetSpawn(this.level, this.foe.blockPosition()));
		}
		if (melee) {
			this.melee();
		}
		int tried = 0;
		for (Candidate c = this.candidates.poll(); c != null && tried < CLICK_CANDIDATES; c = this.candidates.poll()) {
			if (!c.exact) {
				this.refine(c);
				continue;
			}
			tried++;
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
			float cost = this.loss(this.me, this.bot, this.bot.position(), this.bot.getBoundingBox(), center, Explosions.CRYSTAL, true);
			if (cost > this.dangerLoss) {
				this.dangerLoss = cost;
				this.danger = center;
			}
			if (crystal.tickCount < this.skill.reaction || !this.inHitRange(crystal.getBoundingBox())) {
				continue;
			}
			float raw = this.rawOn(this.foe, this.foe.position(), this.foe.getBoundingBox(), center, Explosions.CRYSTAL);
			float now = this.him.loss(raw, true);
			if (this.skill.dtap && this.foe.invulnerableTime > 10) {
				float full = this.him.loss(raw, false);
				if (full > 2.0F && now < full * 0.75F && now < this.him.health) {
					// hasar bekleme süresi bitince tam vurur; crystal'ı elde tut
					this.holding = true;
					continue;
				}
			}
			this.add(new Candidate(Kind.BREAK, 1, this.found++, crystal, null), now, cost);
		}
	}

	private void spots(boolean anchors) {
		BlockPos origin = this.foe.blockPosition();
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
					this.blast(charged ? Kind.BLOW : Kind.CHARGE, charged ? 1 : 2, pos, Vec3.atCenterOf(pos), Explosions.ANCHOR, Surroundings.EMPTY);
				}
				continue;
			}
			if (free && (!this.supported(pos) || this.bodyIn(pos))) {
				continue;
			}
			if (free && anchors) {
				this.blast(Kind.ANCHOR, 3, pos, Vec3.atCenterOf(pos), Explosions.ANCHOR, AS_IS);
			}
			if (this.holding || !this.crystalFits(pos.above())) {
				continue;
			}
			Vec3 center = Vec3.atBottomCenterOf(pos.above());
			if (!this.inHitRange(new AABB(center.x - 1.0, center.y, center.z - 1.0, center.x + 1.0, center.y + 2.0, center.z + 1.0))) {
				continue;
			}
			if (base) {
				this.blast(Kind.CRYSTAL, 2, pos, center, Explosions.CRYSTAL, AS_IS);
			} else {
				this.blast(Kind.BASE, 3, pos, center, Explosions.CRYSTAL, Surroundings.FULL);
			}
		}
	}

	private void blast(Kind kind, int clicks, BlockPos pos, Vec3 center, float radius, byte pretend) {
		float open = Explosions.raw(center, radius, this.aheadFeet, 1.0F);
		if (this.him.loss(open, false) >= 1.5F) {
			this.add(new Candidate(kind, clicks, this.found++, null, new Blast(pos, center, radius, pretend)), this.him.loss(open, kind.explodes()), 0.0F);
		}
	}

	/** Önce rakibin, aday hâlâ öndeyse kendimin gördüğü patlama oranını hesaplayıp adayı yeni puanıyla sıraya geri koyar. */
	private void refine(Candidate c) {
		Blast blast = c.blast;
		byte real = blast.pretend == AS_IS ? AS_IS : this.blocks.swap(blast.pos, blast.pretend);
		if (c.gain < 0.0F) {
			c.gain = this.him.loss(this.rawOn(this.foe, this.aheadFeet, this.aheadBox, blast.center, blast.radius), c.kind.explodes());
			if (c.gain >= MIN_SCORE) {
				this.add(c, c.gain, 0.0F);
			}
		} else {
			c.exact = true;
			this.add(c, c.gain, this.loss(this.me, this.bot, this.bot.position(), this.bot.getBoundingBox(), blast.center, blast.radius, c.kind.explodes()));
		}
		if (blast.pretend != AS_IS) {
			this.blocks.swap(blast.pos, real);
		}
	}

	private void melee() {
		if (this.foe.isAlive() && this.inHitRange(this.foe.getBoundingBox())) {
			Candidate c = new Candidate(Kind.MELEE, 1, this.found++, this.foe, null);
			c.score = this.foe.onGround() ? 2.5 : 1.5;
			this.candidates.add(c);
		}
	}

	private void add(Candidate c, float gain, float cost) {
		c.score = this.value(gain, cost) * Math.pow(0.9, c.clicks - 1);
		if (c.score >= MIN_SCORE) {
			this.candidates.add(c);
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

	private float loss(Explosions.Victim victim, Entity entity, Vec3 feet, AABB box, Vec3 center, float radius, boolean iframes) {
		return victim.loss(this.rawOn(entity, feet, box, center, radius), iframes);
	}

	private float rawOn(Entity entity, Vec3 feet, AABB box, Vec3 center, float radius) {
		if (feet.distanceToSqr(center) > 4.0 * radius * radius) {
			return 0.0F;
		}
		return Explosions.raw(center, radius, feet, Explosions.exposure(this.blocks, center, box, entity));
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
		BlockPos pos = c.blast.pos;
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
