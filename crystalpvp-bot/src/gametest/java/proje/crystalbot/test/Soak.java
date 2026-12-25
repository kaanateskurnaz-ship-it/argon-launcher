package proje.crystalbot.test;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import proje.crystalbot.ai.Skill;
import proje.crystalbot.bot.BotManager;
import proje.crystalbot.bot.BotPlayer;

/**
 * Uzun koşu: dört zeminde sekiz bot ölüp dirilerek dövüşür, her oyun dakikasında bir "SOAK" satırı yazılır.
 * {@code ./test.sh soak 5} beş dakikalık oyun süresi oynar; normal test koşusunda hemen biter.
 */
public final class Soak {
	private static final Logger LOG = LoggerFactory.getLogger("SOAK");
	private static final int MINUTES = Integer.getInteger("crystalbot.soak", 0);
	private static final int MINUTE = 1200;
	/** Sümükler varlık sayısını oynatmasın. */
	private static final String NO_MOBS = "crystalbot-test:soak";
	private static final int BOTS = 8;
	/** Ayakta kalabilecek en çok crystal; bot başına iki tane bile fazla. */
	private static final int MAX_CRYSTALS = 2 * BOTS;
	/** Çöp toplandıktan sonra bellekte kalabilecek ölü bot: her botun son hâli başka bir yerde tutuluyor olabilir. */
	private static final int MAX_DEAD_IN_MEMORY = BOTS;
	private static final long MAX_GROWTH_MB = 40;
	/** Karşılıklı iki botun hiçbir hamle yapmadan geçirebileceği en uzun süre: 20 saniye. */
	private static final int MAX_PAUSE = 400;

	private static final List<WeakReference<BotPlayer>> SEEN = new ArrayList<>();
	private static final List<String> NAMES = new ArrayList<>();

	private record Sample(long heap, int crystals, int entities, int deadInMemory, double tickMillis) {
	}

	/** Bir düello: iki bot da ölüp dirilir, en son ne zaman bir işe yarayan tık attıkları tutulur. */
	private static final class Pair {
		final Arena arena;
		final String floor;
		final String[] names = new String[2];
		final int[] done = new int[2];
		final BotPlayer[] life = new BotPlayer[2];
		int births;
		int lastAction;
		int longestPause;

		Pair(Arena arena, Block floor) {
			this.arena = arena;
			this.floor = BuiltInRegistries.BLOCK.getKey(floor).getPath();
		}

		void tick() {
			for (int i = 0; i < 2; i++) {
				BotPlayer bot = BotManager.get(this.names[i]);
				if (bot == null) {
					continue;
				}
				if (bot != this.life[i]) {
					this.life[i] = bot;
					this.done[i] = 0;
					this.births++;
					SEEN.add(new WeakReference<>(bot));
				}
				int actions = bot.brain().crystalsPlaced + bot.brain().crystalsBroken + bot.brain().anchorsBlown + bot.brain().meleeHits;
				if (actions != this.done[i]) {
					this.done[i] = actions;
					this.lastAction = this.arena.now();
				}
			}
			this.longestPause = Math.max(this.longestPause, this.pause());
			if (this.pause() == MAX_PAUSE / 2 || this.pause() == MAX_PAUSE) {
				LOG.info("SOAK KİLİT {} zeminde {} sn'dir hamle yok{}", this.floor, this.pause() / 20, Snapshot.of(this.arena, this.life[0], this.life[1]));
			}
		}

		int pause() {
			return this.arena.now() - this.lastAction;
		}

		String where() {
			StringBuilder text = new StringBuilder(this.floor + ": doğuş " + this.births + ", son hamleden beri " + this.pause() / 20 + " sn");
			for (int i = 0; i < 2; i++) {
				var at = this.arena.helper.relativeVec(this.life[i].position());
				text.append(String.format(Locale.ROOT, ", %s %.1f/%.1f/%.1f can %.0f%s", this.life[i].settings().skill.id, at.x, at.y, at.z, this.life[i].getHealth(),
					this.life[i].isAlive() ? "" : " ölü"));
			}
			return text.append(String.format(Locale.ROOT, ", aralık %.1f", this.life[0].distanceTo(this.life[1]))).toString();
		}
	}

	private static final List<Pair> PAIRS = new ArrayList<>();

	private void pair(GameTestHelper helper, Block floor, Skill first, Skill second) {
		if (MINUTES == 0) {
			helper.succeed();
			return;
		}
		Arena arena = new Arena(helper, floor);
		BotPlayer a = arena.bot(16.5, 11.5, first, 4);
		BotPlayer b = arena.bot(16.5, 21.5, second, 4);
		Arena.duel(a, b);
		Pair pair = new Pair(arena, floor);
		PAIRS.add(pair);
		for (int i = 0; i < 2; i++) {
			BotPlayer bot = i == 0 ? a : b;
			bot.settings().respawnTicks = 60;
			pair.names[i] = bot.getGameProfile().name();
			NAMES.add(pair.names[i]);
		}
		arena.eachTick(pair::tick);
		arena.after(MINUTES * MINUTE + 20, arena::succeed);
	}

	@GameTest(structure = Arena.STRUCTURE, environment = NO_MOBS, maxTicks = 100000)
	public void onStone(GameTestHelper helper) {
		this.pair(helper, Blocks.STONE, Skill.USTA, Skill.USTA);
	}

	@GameTest(structure = Arena.STRUCTURE, environment = NO_MOBS, maxTicks = 100000)
	public void onObsidian(GameTestHelper helper) {
		this.pair(helper, Blocks.OBSIDIAN, Skill.USTA, Skill.ZOR);
	}

	@GameTest(structure = Arena.STRUCTURE, environment = NO_MOBS, maxTicks = 100000)
	public void onGrass(GameTestHelper helper) {
		this.pair(helper, Blocks.GRASS_BLOCK, Skill.ZOR, Skill.ORTA);
	}

	@GameTest(structure = Arena.STRUCTURE, environment = NO_MOBS, maxTicks = 100000)
	public void onEndStone(GameTestHelper helper) {
		this.pair(helper, Blocks.END_STONE, Skill.ORTA, Skill.KOLAY);
	}

	/** Dakikada bir ölçer; ilk dakika ısınma sayılır. */
	@GameTest(structure = Arena.STRUCTURE, environment = NO_MOBS, maxTicks = 100000)
	public void staysHealthy(GameTestHelper helper) {
		if (MINUTES == 0) {
			helper.succeed();
			return;
		}
		Arena arena = new Arena(helper);
		List<Sample> samples = new ArrayList<>();
		// ilk sorunda durmasın: koşunun sonunda hepsi birlikte yazılır
		List<String> problems = new ArrayList<>();
		long[] clock = {System.nanoTime()};
		for (int minute = 1; minute <= MINUTES; minute++) {
			int m = minute;
			arena.after(m * MINUTE, () -> {
				Sample sample = measure(arena, m, (System.nanoTime() - clock[0]) / 1.0E6 / MINUTE);
				samples.add(sample);
				if (sample.crystals > MAX_CRYSTALS) {
					problems.add(m + ". dakikada dünyada " + sample.crystals + " crystal birikti (en çok " + MAX_CRYSTALS + ")");
				}
				if (!BotManager.names().containsAll(NAMES)) {
					problems.add(m + ". dakikada kaybolan bot var, kalanlar " + BotManager.names());
				}
				for (Pair pair : PAIRS) {
					LOG.info("SOAK    {}", pair.where());
					if (m == MINUTES && pair.longestPause > MAX_PAUSE) {
						problems.add(pair.floor + " zemindeki ikili " + pair.longestPause / 20 + " saniye boyunca hiç hamle yapmadı (" + pair.where() + ")");
					}
				}
				if (m == MINUTES) {
					long growth = sample.heap - samples.getFirst().heap;
					if (sample.deadInMemory > MAX_DEAD_IN_MEMORY) {
						problems.add(SEEN.size() + " doğuştan " + sample.deadInMemory + " ölü bot bellekte kaldı");
					}
					if (growth > MAX_GROWTH_MB) {
						problems.add("bellek 1. dakikadan beri " + growth + " MB büyüdü");
					}
					arena.check(SEEN.size() > BOTS, "test boşuna: hiçbir bot ölmedi");
					arena.check(problems.isEmpty(), String.join("; ", problems));
					arena.succeed();
				}
				clock[0] = System.nanoTime();
			});
		}
	}

	private static Sample measure(Arena arena, int minute, double tick) {
		System.gc();
		System.gc();
		Runtime runtime = Runtime.getRuntime();
		long heap = (runtime.totalMemory() - runtime.freeMemory()) >> 20;
		Map<String, Integer> types = new TreeMap<>();
		int crystals = 0;
		int entities = 0;
		for (ServerLevel level : arena.server().getAllLevels()) {
			for (Entity entity : level.getAllEntities()) {
				types.merge(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getPath(), 1, Integer::sum);
				entities++;
				crystals += entity instanceof EndCrystal ? 1 : 0;
			}
		}
		List<BotPlayer> current = BotManager.bots();
		int dead = (int)SEEN.stream().map(WeakReference::get).filter(b -> b != null && !current.contains(b)).count();
		LOG.info("SOAK {}. dakika: {} ms/tick, bellek {} MB, doğuş {}, bellekte kalan eski bot {}, listede {} oyuncu, varlıklar {}", minute,
			String.format(Locale.ROOT, "%.2f", tick), heap, SEEN.size(), dead, arena.server().getPlayerList().getPlayerCount(), types);
		return new Sample(heap, crystals, entities, dead, tick);
	}
}
