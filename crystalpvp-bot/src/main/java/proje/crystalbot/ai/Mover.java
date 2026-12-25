package proje.crystalbot.ai;

import java.util.ArrayDeque;
import java.util.Deque;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import proje.crystalbot.bot.BotPlayer;
import proje.crystalbot.bot.Spot;

/** Ayaklar: çevredeki yönleri puanlar, en iyisine klavyeyle (W/A/S/D, zıpla, koş) gider; takılırsa yol arar. */
final class Mover {
	private static final double LOOKAHEAD = 1.3;
	private static final int MAX_SAFE_DROP = 3;
	/** Saldıramadan bu kadar tick geçince yol aranır; yol da bu aralıkla yenilenir. */
	private static final int PATIENCE = 15;
	/** Obsidyen kazmak ~43 tick sürer; bu arada yol değişip kazıyı yarım bırakmasın. */
	private static final int DIG_PATIENCE = 75;

	private final BotPlayer bot;
	private int strafeSign = 1;
	private int strafeTicks;
	private int stuckTicks;
	private Vec3 lastPos = Vec3.ZERO;
	private Deque<PathFinder.Stop> path = new ArrayDeque<>();
	private int idleTicks;
	private int pathTimer;
	private Vec3 pathFrom = Vec3.ZERO;

	Mover(BotPlayer bot) {
		this.bot = bot;
	}

	void stop() {
		this.bot.xxa = 0.0F;
		this.bot.zza = 0.0F;
		this.bot.setJumping(false);
		this.bot.setSprinting(false);
	}

	/** Olduğu yerde bekler; sıvıdaysa batmamak için yüzer. */
	void rest() {
		this.stop();
		this.bot.setJumping(this.bot.isInWater() || this.bot.isInLava());
	}

	/** Lavda ya da ateşte kaldıysa rakibi bırakıp en yakın güvenli yere çıkar; yoksa false. */
	boolean escape(Surroundings blocks) {
		ServerLevel level = this.bot.level();
		BlockPos feet = this.bot.blockPosition();
		if (!Spot.hazard(level, feet)) {
			return false;
		}
		Vec3 best = null;
		for (BlockPos pos : BlockPos.betweenClosed(feet.offset(-4, -1, -4), feet.offset(4, 1, 4))) {
			if (blocks.top(pos.getX(), pos.getY() - 1, pos.getZ()) != pos.getY()
				|| !Double.isNaN(blocks.top(pos.getX(), pos.getY(), pos.getZ()))
				|| !Double.isNaN(blocks.top(pos.getX(), pos.getY() + 1, pos.getZ()))
				|| Spot.hazard(level, pos) || Spot.hazard(level, pos.above()) || Spot.hazard(level, pos.below())) {
				continue;
			}
			Vec3 way = Vec3.atBottomCenterOf(pos).subtract(this.bot.position());
			if (best == null || way.lengthSqr() < best.lengthSqr()) {
				best = way;
			}
		}
		if (best == null) {
			return false;
		}
		this.press(new Vec3(best.x, 0.0, best.z).normalize());
		this.bot.setJumping(true);
		return true;
	}

	/** Vardığı durağı, saldırırken geçip gittikleriyle birlikte yoldan siler. */
	void tick() {
		if (!this.standing()) {
			return;
		}
		PathFinder.Stop reached = null;
		for (PathFinder.Stop stop : this.path) {
			Vec3 way = stop.pos().subtract(this.bot.position());
			if (way.horizontalDistance() < 0.3 && Math.abs(way.y) < PathFinder.STEP) {
				reached = stop;
			}
		}
		while (reached != null && this.path.poll() != reached) {
		}
	}

	private boolean standing() {
		return this.bot.onGround() || this.bot.isInWater();
	}

	/** Yapacak daha iyi bir işi var: yolu aklında tut ama yeni yol arama. */
	void busy() {
		this.idleTicks = 0;
	}

	/** Saldırdı, kaçıyor ya da yiyor: yola gerek kalmadı. */
	void forget() {
		this.idleTicks = 0;
		this.path.clear();
	}

	/** Zıplayıp altına blok koyarak yükselecekse bloğun yeri, yoksa null. */
	@Nullable BlockPos building() {
		PathFinder.Stop next = this.path.peek();
		if (next == null || !next.built()) {
			return null;
		}
		Vec3 way = next.pos().subtract(this.bot.position());
		BlockPos pos = BlockPos.containing(next.pos()).below();
		return way.horizontalDistance() < 0.7 && Math.abs(way.y) < PathFinder.JUMP && this.bot.level().getBlockState(pos).canBeReplaced() ? pos : null;
	}

	/** Sıradaki durağa sığmak için kazılacak blok, yoksa null. */
	@Nullable BlockPos digging() {
		PathFinder.Stop next = this.path.peek();
		if (next == null || !this.bot.onGround()) {
			return null;
		}
		for (int y = Mth.floor(Math.max(this.bot.getY(), next.feet()) + 1.7); y >= Mth.floor(next.feet() + 0.01); y--) {
			BlockPos pos = new BlockPos(next.x(), y, next.z());
			if (PathFinder.diggable(this.bot.level().getBlockState(pos))) {
				return pos;
			}
		}
		return null;
	}

	/** Saldıramayan bot rakibe düz yürüyerek de yaklaşamıyorsa yol bulup izler; yol yoksa false. */
	boolean approach(Surroundings blocks, Vec3 foe, boolean build) {
		Vec3 pos = this.bot.position();
		boolean due = --this.pathTimer <= 0;
		if (++this.idleTicks == 1) {
			this.waitFrom(pos);
		} else if (due && this.standing()) {
			boolean closing = pos.subtract(this.pathFrom).dot(foe.subtract(pos).normalize()) > 1.5;
			if (!closing || !this.path.isEmpty()) {
				this.path = PathFinder.find(blocks, this.bot, foe, build);
			}
			this.waitFrom(pos);
		}
		PathFinder.Stop next = this.path.peek();
		if (next == null) {
			return false;
		}
		Vec3 way = next.pos().subtract(pos);
		double distance = way.horizontalDistance();
		if (distance > 2.0 || way.y > PathFinder.JUMP) {
			// savrulmuş ya da düşmüş, bu yol artık geçersiz
			this.path.clear();
			return false;
		}
		if (this.digging() != null) {
			this.stop();
			return true;
		}
		if (next.built() && distance < 0.2) {
			// ortalandı; aşağı bakınca zıplar, bloğu Brain koyar
			this.stop();
			this.bot.setJumping(this.bot.getXRot() > 80.0F && this.building() != null);
			return true;
		}
		this.press(new Vec3(way.x, 0.0, way.z).normalize());
		this.bot.setJumping(this.bot.isInWater() || !next.built() && way.y > PathFinder.STEP);
		return true;
	}

	private void waitFrom(Vec3 pos) {
		this.pathFrom = pos;
		this.pathTimer = this.digging() == null ? PATIENCE : DIG_PATIENCE;
	}

	/**
	 * @param blocks  çevrenin bu tick'teki hali
	 * @param focus   uzaklığı ayarlanacak nokta (rakip)
	 * @param ideal   korunmak istenen yatay uzaklık
	 * @param danger  uzak durulacak nokta (tehditkâr crystal) ya da null
	 */
	void around(Surroundings blocks, Vec3 focus, double ideal, @Nullable Vec3 danger) {
		if (--this.strafeTicks <= 0) {
			this.strafeTicks = 12 + this.bot.getRandom().nextInt(24);
			this.strafeSign = this.bot.getRandom().nextBoolean() ? 1 : -1;
		}
		Vec3 pos = this.bot.position();
		boolean moved = pos.subtract(this.lastPos).horizontalDistanceSqr() > 0.0025;
		this.lastPos = pos;

		Vec3 toFocus = new Vec3(focus.x - pos.x, 0.0, focus.z - pos.z);
		Vec3 side = toFocus.lengthSqr() < 1.0E-4 ? Vec3.ZERO : new Vec3(-toFocus.z, 0.0, toFocus.x).normalize().scale(this.strafeSign);
		double bestScore = this.score(pos, Vec3.ZERO, focus, ideal, danger, side);
		Vec3 best = Vec3.ZERO;
		boolean bestStep = false;
		for (int i = 0; i < 16; i++) {
			double angle = i * Math.PI / 8.0;
			Vec3 dir = new Vec3(Math.cos(angle), 0.0, Math.sin(angle));
			int walk = this.walkable(blocks, dir);
			if (walk < 0) {
				continue;
			}
			double score = this.score(pos.add(dir.scale(LOOKAHEAD)), dir, focus, ideal, danger, side) - (walk == 1 ? 0.15 : 0.0);
			if (score > bestScore) {
				bestScore = score;
				best = dir;
				bestStep = walk == 1;
			}
		}
		if (best == Vec3.ZERO) {
			this.stuckTicks = 0;
			this.rest();
			return;
		}
		this.stuckTicks = moved ? 0 : this.stuckTicks + 1;
		if (this.stuckTicks > 15) {
			this.strafeTicks = 0;
		}
		this.press(best);
		this.bot.setJumping(bestStep || this.bot.isInWater() || this.bot.horizontalCollision && this.bot.onGround() || this.stuckTicks > 8);
	}

	boolean stuck() {
		return this.stuckTicks > 30;
	}

	private double score(Vec3 at, Vec3 dir, Vec3 focus, double ideal, @Nullable Vec3 danger, Vec3 side) {
		double dist = Math.hypot(focus.x - at.x, focus.z - at.z);
		double error = Math.abs(dist - ideal);
		double score = -error;
		if (error < 1.5) {
			score += 0.35 * dir.dot(side);
		}
		if (danger != null) {
			double d = danger.distanceTo(at);
			if (d < 6.0) {
				score -= (6.0 - d) * 0.6;
			}
		}
		return score;
	}

	/** -1: gidilemez, 0: düz, 1: bir blok zıplamak gerekir. */
	private int walkable(Surroundings blocks, Vec3 dir) {
		ServerLevel level = this.bot.level();
		AABB body = this.bot.getBoundingBox().deflate(0.01);
		int result = 0;
		for (double step : new double[] {0.5, 1.0}) {
			AABB next = body.move(dir.x * step, 0.0, dir.z * step);
			if (!this.fits(blocks, next)) {
				if (this.fits(blocks, next.move(0.0, 1.1, 0.0)) && this.fits(blocks, body.move(0.0, 1.1, 0.0))) {
					result = 1;
					break;
				}
				return -1;
			}
		}
		Vec3 pos = this.bot.position();
		BlockPos feet = BlockPos.containing(pos.x + dir.x, pos.y + 0.1 + result, pos.z + dir.z);
		if (Spot.hazard(level, feet) || Spot.hazard(level, feet.above())) {
			return -1;
		}
		for (int drop = 1; drop <= MAX_SAFE_DROP + 1; drop++) {
			BlockPos below = feet.below(drop);
			if (!level.getBlockState(below).getCollisionShape(level, below).isEmpty()) {
				return Spot.hazard(level, below) ? -1 : result;
			}
			if (Spot.hazard(level, below)) {
				return -1;
			}
			if (level.getFluidState(below).is(FluidTags.WATER)) {
				return result;
			}
		}
		return -1;
	}

	private boolean fits(Surroundings blocks, AABB box) {
		ServerLevel level = this.bot.level();
		return blocks.free(box, this.bot) && level.noEntityCollision(this.bot, box) && level.noBorderCollision(this.bot, box);
	}

	/** İstenen dünya yönünü, bakış yönüne göre W/A/S/D'ye çevirir. */
	private void press(Vec3 dir) {
		float yaw = this.bot.getYRot() * Mth.DEG_TO_RAD;
		double sin = Mth.sin(yaw);
		double cos = Mth.cos(yaw);
		double forward = -sin * dir.x + cos * dir.z;
		double left = cos * dir.x + sin * dir.z;
		float zza = Math.abs(forward) > 0.38 ? (float)Math.signum(forward) : 0.0F;
		float xxa = Math.abs(left) > 0.38 ? (float)Math.signum(left) : 0.0F;
		float speed = this.bot.isUsingItem() ? 0.2F : 1.0F;
		this.bot.zza = zza * speed;
		this.bot.xxa = xxa * speed;
		this.bot.setSprinting(zza > 0.0F && !this.bot.isUsingItem() && this.bot.getFoodData().getFoodLevel() > 6);
	}
}
