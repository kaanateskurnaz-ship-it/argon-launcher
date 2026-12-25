package proje.crystalbot.ai;

import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.PriorityQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import proje.crystalbot.bot.BotPlayer;
import proje.crystalbot.bot.Spot;

/** Rakibe kısa menzilli yol (A*): yürür, bir blok zıplar, düşer; çıkış yoksa altına blok koyup yükselir ya da obsidyeni kazar. */
final class PathFinder {
	/** Zıplamadan çıkılan en yüksek basamak. */
	static final double STEP = 0.6;
	static final double JUMP = 1.2;
	private static final double BODY = 1.8;
	/** Tüy düşüşü 4 ile altı bloktan düşmek yarım kalp bile götürmez. */
	private static final int MAX_DROP = 6;
	private static final int SOFT_DROP = 3;
	private static final int MAX_STOPS = 400;
	/** Rakip bu kadar yakındaysa ve görünüyorsa yol biter. */
	private static final double CLOSE = 1.5;
	/** Altına blok koymak ve bir blok kazmak kaç blok yürümeye bedel. */
	private static final double BUILD_COST = 6.0;
	private static final double DIG_COST = 10.0;
	private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

	/**
	 * @param feet  ayağın basacağı yükseklik
	 * @param built buraya zıplayıp alta blok koyarak çıkılır
	 * @param cost  baştan buraya kadarki yol
	 * @param left  buradan rakibe kalan uzaklık
	 */
	record Stop(int x, double feet, int z, boolean built, @Nullable Stop from, double cost, double left) {
		Vec3 pos() {
			return new Vec3(this.x + 0.5, this.feet, this.z + 0.5);
		}
	}

	private final Surroundings blocks;
	private final BotPlayer bot;
	private final ServerLevel level;
	private final Vec3 foe;
	private final boolean build;
	/** Kalan uzaklık iki kat sayılır: yol en kısası olmayabilir ama çok daha az yere bakılarak bulunur. */
	private final PriorityQueue<Stop> open = new PriorityQueue<>((a, b) -> Double.compare(a.cost + 2.0 * a.left, b.cost + 2.0 * b.left));
	private final Long2DoubleOpenHashMap best = new Long2DoubleOpenHashMap();

	private PathFinder(Surroundings blocks, BotPlayer bot, Vec3 foe, boolean build) {
		this.blocks = blocks;
		this.bot = bot;
		this.level = bot.level();
		this.foe = foe;
		this.build = build;
		this.best.defaultReturnValue(Double.MAX_VALUE);
	}

	/**
	 * Rakibin yanına, oraya varılamıyorsa ona en yakın yere giden duraklar; daha yakını yoksa boş.
	 *
	 * @param build blok koyup kırabilir mi
	 */
	static Deque<Stop> find(Surroundings blocks, BotPlayer bot, Vec3 foe, boolean build) {
		return new PathFinder(blocks, bot, foe, build).search();
	}

	/** Patlamanın kıramadığı, dövüşten geriye kalan engel mi. */
	static boolean diggable(BlockState state) {
		return state.is(Blocks.OBSIDIAN) || state.is(Blocks.RESPAWN_ANCHOR);
	}

	private Deque<Stop> search() {
		BlockPos at = this.bot.blockPosition();
		this.add(at.getX(), this.bot.getY(), at.getZ(), false, null, 0.0);
		Stop end = this.open.peek();
		for (int i = 0; i < MAX_STOPS && !this.open.isEmpty(); i++) {
			Stop stop = this.open.poll();
			if (stop.cost > this.best.get(key(stop.x, stop.feet, stop.z))) {
				continue;
			}
			boolean arrived = stop.left <= CLOSE && this.blocks.clear(stop.pos().add(0.0, this.bot.getEyeHeight(), 0.0), this.foe.add(0.0, 0.9, 0.0), this.bot);
			if (arrived || stop.left < end.left) {
				end = stop;
			}
			if (arrived) {
				break;
			}
			for (int[] side : SIDES) {
				this.walk(stop, side[0], side[1]);
			}
			if (this.build) {
				this.build(stop);
			}
		}
		Deque<Stop> path = new ArrayDeque<>();
		for (Stop stop = end; stop.from != null; stop = stop.from) {
			path.addFirst(stop);
		}
		return path;
	}

	private void walk(Stop from, int dx, int dz) {
		if (!this.step(from, dx, dz, false) && this.build && (dx == 0 || dz == 0)) {
			this.step(from, dx, dz, true);
		}
	}

	/** @param dig yoldaki obsidyen kazılacak */
	private boolean step(Stop from, int dx, int dz, boolean dig) {
		int x = from.x + dx;
		int z = from.z + dz;
		double feet = this.landing(x, z, from.feet, dig);
		if (Double.isNaN(feet)) {
			return false;
		}
		double high = Math.max(from.feet, feet);
		int digs = dig ? this.digs(x, z, feet, high + BODY) : 0;
		if (dig && digs < 1) {
			return false;
		}
		boolean jump = feet > from.feet + STEP;
		double drop = high - feet;
		double cost = from.cost + Math.hypot(dx, dz) + (jump ? 0.8 : drop > SOFT_DROP ? 2.0 * drop : 0.2 * drop) + digs * DIG_COST;
		if (this.known(x, feet, z, cost)) {
			return true;
		}
		if (!dig && !this.free(x, z, feet, high + BODY)
			|| jump && !this.free(from.x, from.z, from.feet, high + BODY)
			|| dx != 0 && dz != 0 && !(this.free(x, from.z, high, high + BODY) && this.free(from.x, z, high, high + BODY))) {
			return false;
		}
		BlockPos at = BlockPos.containing(x, feet + 0.1, z);
		if (Spot.hazard(this.level, at) || Spot.hazard(this.level, at.above()) || Spot.hazard(this.level, at.below())) {
			return false;
		}
		this.add(x, feet, z, false, from, cost);
		return true;
	}

	private void build(Stop from) {
		double feet = from.feet + 1.0;
		double cost = from.cost + BUILD_COST;
		if (this.known(from.x, feet, from.z, cost) || !from.built && this.blocks.top(from.x, Mth.floor(from.feet - 0.5), from.z) != from.feet) {
			return;
		}
		int digs = this.digs(from.x, from.z, feet, feet + BODY);
		if (digs >= 0) {
			this.add(from.x, feet, from.z, true, from, cost + digs * DIG_COST);
		}
	}

	private static long key(int x, double feet, int z) {
		return BlockPos.asLong(x, Mth.floor(feet + 0.01), z);
	}

	/** Oraya en az bu kadar kısa bir yol zaten bulundu mu. */
	private boolean known(int x, double feet, int z, double cost) {
		return cost >= this.best.get(key(x, feet, z));
	}

	private void add(int x, double feet, int z, boolean built, @Nullable Stop from, double cost) {
		if (this.known(x, feet, z, cost)) {
			return;
		}
		// rakibe yukarıdan bakmak iyidir, altında kalmak değil
		double up = feet - this.foe.y;
		double left = Math.hypot(x + 0.5 - this.foe.x, z + 0.5 - this.foe.z) + (up > 0.0 ? Math.max(up - 3.0, 0.0) : -0.5 * up);
		this.best.put(key(x, feet, z), cost);
		this.open.add(new Stop(x, feet, z, built, from, cost, left));
	}

	/** Yandaki sütuna geçince ayağın basacağı yükseklik; duvar ya da uçurumsa NaN. */
	private double landing(int x, int z, double from, boolean dig) {
		int lowest = Mth.floor(from + 0.01) - MAX_DROP - 1;
		for (int y = Mth.floor(from + JUMP); y >= lowest; y--) {
			double top = this.blocks.top(x, y, z);
			if (!Double.isNaN(top) && !(dig && y >= from - 0.01 && diggable(this.level.getBlockState(new BlockPos(x, y, z))))) {
				return top > from + JUMP ? Double.NaN : top;
			}
			if (y < from && this.level.getFluidState(new BlockPos(x, y, z)).is(FluidTags.WATER)) {
				return y;
			}
		}
		return Double.NaN;
	}

	/** Bu aralığı boşaltmak için kazılacak blok sayısı; kazılamayan bir şey varsa -1. */
	private int digs(int x, int z, double low, double high) {
		int count = 0;
		for (int y = Mth.floor(low + 0.01); y < high; y++) {
			if (!Double.isNaN(this.blocks.top(x, y, z))) {
				if (!diggable(this.level.getBlockState(new BlockPos(x, y, z)))) {
					return -1;
				}
				count++;
			}
		}
		return count;
	}

	/** Sütun bu aralıkta boş mu; alttaki bloğun (çit gibi) taşan üstü de sayılır. */
	private boolean free(int x, int z, double low, double high) {
		for (int y = Mth.floor(low + 0.01) - 1; y < high; y++) {
			if (this.blocks.top(x, y, z) > low + 0.01) {
				return false;
			}
		}
		return true;
	}
}
