package proje.crystalbot.test;

import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.gametest.framework.UnknownGameTestException;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import proje.crystalbot.ai.Skill;
import proje.crystalbot.bot.BotManager;
import proje.crystalbot.bot.BotPlayer;
import proje.crystalbot.bot.BotSettings;

/**
 * Test alanı: 33x33 zemin, kenarları bariyer. Koordinatlar yapıya göredir.
 *
 * <p>Zamanlama {@link #after}, {@link #until} ve {@link #eachTick} ile yapılır: vanilla'nın {@code runAfterDelay}'i iç
 * içe çağrılınca iş atlayabiliyor, {@code runBeforeTestEnd} ise erken biten testte hiç çalışmıyor.
 */
final class Arena {
	static final String STRUCTURE = "crystalbot-test:arena";
	static final int SIZE = 33;
	private static final Logger LOG = LoggerFactory.getLogger("TEST");
	private static final List<Arena> LIVE = new ArrayList<>();
	private static int nextId;

	static {
		ServerTickEvents.END_SERVER_TICK.register(server -> List.copyOf(LIVE).forEach(Arena::tick));
	}

	private record Job(int due, Runnable task) {
	}

	final GameTestHelper helper;
	private final GameTestInfo info;
	private final List<Job> jobs = new ArrayList<>();
	private final List<Runnable> checks = new ArrayList<>();
	private final Deque<Runnable> cleanups = new ArrayDeque<>();
	private int now;
	private boolean passed;
	private Supplier<String> waitingFor = () -> "test bitmedi";

	/** Yapı kurmadan yalnız zamanlama ve temizlik. */
	Arena(GameTestHelper helper) {
		this.helper = helper;
		this.info = infoOf(helper);
		LIVE.add(this);
		// Dinleyiciler ancak test kendi tick'inde biterse çağrılır; bu yüzden succeed() yalnız işaret koyar.
		helper.startSequence().thenWaitUntil(() -> this.check(this.passed, this.waitingFor.get())).thenSucceed();
		this.info.addListener(new GameTestListener() {
			@Override
			public void testStructureLoaded(GameTestInfo test) {
			}

			@Override
			public void testPassed(GameTestInfo test, GameTestRunner runner) {
				Arena.this.close();
			}

			@Override
			public void testFailed(GameTestInfo test, GameTestRunner runner) {
				Arena.this.close();
			}

			@Override
			public void testAddedForRerun(GameTestInfo original, GameTestInfo copy, GameTestRunner runner) {
			}
		});
	}

	Arena(GameTestHelper helper, Block floor) {
		this(helper);
		for (int x = 0; x < SIZE; x++) {
			for (int z = 0; z < SIZE; z++) {
				helper.setBlock(x, 0, z, floor);
				if (x == 0 || z == 0 || x == SIZE - 1 || z == SIZE - 1) {
					for (int y = 1; y < 12; y++) {
						helper.setBlock(x, y, z, Blocks.BARRIER);
					}
				}
			}
		}
	}

	private static GameTestInfo infoOf(GameTestHelper helper) {
		try {
			Field field = GameTestHelper.class.getDeclaredField("testInfo");
			field.setAccessible(true);
			return (GameTestInfo)field.get(helper);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	private boolean over() {
		return this.passed || this.info.isDone() || this.info.hasFailed();
	}

	private void tick() {
		if (this.over()) {
			return;
		}
		this.now++;
		try {
			List.copyOf(this.checks).forEach(Runnable::run);
			List<Job> due = new ArrayList<>();
			for (Iterator<Job> it = this.jobs.iterator(); it.hasNext(); ) {
				Job job = it.next();
				if (job.due <= this.now) {
					due.add(job);
					it.remove();
				}
			}
			for (Job job : due) {
				job.task.run();
				if (this.over()) {
					return;
				}
			}
		} catch (GameTestException e) {
			this.info.fail(e);
		} catch (Exception e) {
			LOG.error("{} testinde istisna", this.info.id(), e);
			this.info.fail(new UnknownGameTestException(e));
		}
	}

	private void close() {
		LIVE.remove(this);
		LOG.info("{} {} tick sürdü", this.info.id().getPath(), this.now);
		while (!this.cleanups.isEmpty()) {
			try {
				this.cleanups.pop().run();
			} catch (Exception e) {
				LOG.error("{} temizlenemedi", this.info.id(), e);
			}
		}
	}

	/** Test bitince (geçse de kalsa da) son eklenenden başlayarak çalışır. */
	void cleanup(Runnable task) {
		this.cleanups.push(task);
	}

	int now() {
		return this.now;
	}

	void after(int ticks, Runnable task) {
		this.jobs.add(new Job(this.now + Math.max(1, ticks), task));
	}

	void eachTick(Runnable check) {
		this.checks.add(check);
	}

	/** Koşul sağlanınca devam eder; süre dolarsa test verilen açıklamayla kalır. */
	void until(int timeout, Supplier<String> failure, BooleanSupplier ok, Runnable then) {
		if (ok.getAsBoolean()) {
			then.run();
			return;
		}
		if (timeout <= 0) {
			throw this.error(failure.get());
		}
		this.waitingFor = failure;
		this.after(1, () -> this.until(timeout - 1, failure, ok, then));
	}

	void succeed() {
		this.passed = true;
	}

	/** Ölçümü günlüğe yazar: geçen testin gerçekten bir şey sınadığı buradan görülür. */
	void note(String message) {
		LOG.info("{}: {}", this.info.id().getPath(), message);
	}

	BotPlayer bot(double x, double z, Skill skill, int totems) {
		return this.bot(this.helper.getLevel(), this.at(x, 1.0, z), skill, totems);
	}

	BotPlayer bot(ServerLevel level, Vec3 at, Skill skill, int totems) {
		BotSettings settings = new BotSettings();
		settings.skill = skill;
		settings.totems = totems;
		settings.respawnTicks = -1;
		String name = "T" + ++nextId;
		BotPlayer bot = BotManager.spawn(level, name, at, 0.0F, settings);
		if (bot == null) {
			throw this.error("bot doğmadı: " + name);
		}
		this.cleanup(() -> BotManager.remove(name));
		return bot;
	}

	/** Kımıldamayan, saldırmayan hedef. */
	BotPlayer dummy(double x, double z, int totems) {
		return this.dummy(this.helper.getLevel(), this.at(x, 1.0, z), totems);
	}

	BotPlayer dummy(ServerLevel level, Vec3 at, int totems) {
		BotPlayer bot = this.bot(level, at, Skill.USTA, totems);
		bot.settings().paused = true;
		return bot;
	}

	/** Gerçek istemci gibi davranan hayatta kalma oyuncusu; ölünce aynı yerde yeniden doğar. */
	MockPlayer player(double x, double z) {
		return this.player(this.helper.getLevel(), this.at(x, 1.0, z));
	}

	MockPlayer player(ServerLevel level, Vec3 at) {
		MockPlayer player = MockPlayer.join(level, at, 0.0F);
		this.cleanup(player::quit);
		return player;
	}

	static void duel(BotPlayer a, BotPlayer b) {
		a.settings().opponent = b.getUUID();
		b.settings().opponent = a.getUUID();
	}

	MinecraftServer server() {
		return this.helper.getLevel().getServer();
	}

	/** Sunucu konsolundan komut. */
	void console(String command) {
		this.server().getCommands().performPrefixedCommand(this.server().createCommandSourceStack(), command);
	}

	Vec3 at(double x, double y, double z) {
		return this.helper.absoluteVec(new Vec3(x, y, z));
	}

	BlockPos block(int x, int y, int z) {
		return this.helper.absolutePos(new BlockPos(x, y, z));
	}

	/** Kutuyu (uçlar dahil) doldurur. */
	void fill(int x1, int y1, int z1, int x2, int y2, int z2, Block block) {
		for (BlockPos pos : BlockPos.betweenClosed(x1, y1, z1, x2, y2, z2)) {
			this.helper.setBlock(pos, block);
		}
	}

	/** Başka boyutta/yükseklikte dövüş yeri: üstü boş kare platform. */
	static void platform(ServerLevel level, BlockPos center, int radius, Block block) {
		for (BlockPos pos : BlockPos.betweenClosed(center.offset(-radius, 0, -radius), center.offset(radius, 0, radius))) {
			level.setBlockAndUpdate(pos, block.defaultBlockState());
		}
	}

	GameTestException error(String message) {
		return this.helper.assertionException(Component.literal(message));
	}

	void check(boolean ok, String message) {
		if (!ok) {
			throw this.error(message);
		}
	}
}
