package proje.crystalbot.test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import proje.crystalbot.ai.Skill;
import proje.crystalbot.bot.BotManager;
import proje.crystalbot.bot.BotPlayer;
import proje.crystalbot.bot.Kit;

/** Garip yerler ve dünya ayarları: su, lav, boşluk, engebe, tünel, sınırlar, Nether, End, zorluklar. */
public final class EnvironmentTests {
	private static final String EASY = "crystalbot-test:zorluk_kolay";
	private static final String HARD = "crystalbot-test:zorluk_zor";
	private static final String PEACEFUL = "crystalbot-test:zorluk_baris";
	private static final String PVP_OFF = "crystalbot-test:pvp_kapali";

	private static Referee fight(Arena arena, BotPlayer bot, MockPlayer player) {
		bot.settings().opponent = player.profile.id();
		return Referee.watch(arena, bot);
	}

	private static Referee fight(Arena arena, BotPlayer bot, BotPlayer foe) {
		bot.settings().opponent = foe.getUUID();
		return Referee.watch(arena, bot);
	}

	private static String report(BotPlayer bot, Referee referee) {
		return FightTests.report("bot sağ=" + bot.isAlive(), bot) + " " + referee.clicks.size() + " tık (vur " + referee.count("vur") + ", koy " + referee.count("koy")
			+ ", kullan " + referee.count("kullan") + "), aldığı hasarlar " + referee.hurtBy;
	}

	private static int hurt(Referee referee, String type) {
		return referee.hurtBy.getOrDefault(type, 0);
	}

	private static String num(double value) {
		return String.format(Locale.ROOT, "%.1f", value);
	}

	/** 15x15 geniş, 4 derin havuz; ortasında oyuncunun durduğu direk. */
	static void pool(Arena arena) {
		arena.fill(8, 1, 8, 24, 5, 24, Blocks.OBSIDIAN);
		arena.fill(9, 1, 9, 23, 4, 23, Blocks.WATER);
		arena.fill(9, 5, 9, 23, 5, 23, Blocks.AIR);
		arena.fill(16, 1, 16, 16, 4, 16, Blocks.OBSIDIAN);
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = 900)
	public void doesNotDrownWhileFighting(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		pool(arena);
		MockPlayer player = arena.player(helper.getLevel(), arena.at(16.5, 5.0, 16.5));
		player.anchored = true;
		BotPlayer bot = arena.bot(helper.getLevel(), arena.at(12.5, 2.0, 12.5), Skill.USTA, 20);
		Referee referee = fight(arena, bot, player);
		arena.after(420, () -> {
			arena.note(report(bot, referee));
			arena.check(hurt(referee, "drown") == 0, "bot suda dövüşürken " + hurt(referee, "drown") + " kez boğulma hasarı aldı");
			arena.check(referee.clicks.size() > 10, "bot sudan saldırmadı: " + referee.summary());
			arena.succeed();
		});
	}

	/** "/cbot dur" denen ya da rakibi olmayan bot suda dibe çöküp ölmemeli. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 800)
	public void doesNotDrownWhilePaused(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		pool(arena);
		BotPlayer bot = arena.dummy(helper.getLevel(), arena.at(12.5, 4.0, 12.5), 2);
		Referee referee = Referee.watch(arena, bot);
		arena.after(500, () -> {
			arena.check(bot.isAlive() && hurt(referee, "drown") == 0, "duran bot suda boğuldu: " + hurt(referee, "drown") + " boğulma hasarı, can " + bot.getHealth()
				+ ", yerden yükseklik " + num(helper.relativeVec(bot.position()).y - 1.0));
			arena.succeed();
		});
	}

	/** Zemini bir blok yükseltilmiş alan; çukurlara lav konabilsin diye. */
	private static void raisedFloor(Arena arena) {
		arena.fill(1, 1, 1, 31, 1, 31, Blocks.OBSIDIAN);
	}

	/** Lava düşen (savrulan) bot durup yanmamalı, çıkmalı. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 300)
	public void climbsOutOfLava(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.OBSIDIAN);
		raisedFloor(arena);
		arena.fill(15, 1, 15, 17, 1, 17, Blocks.LAVA);
		// 10 bloktan yakın: bot inciyle değil yürüyerek/zıplayarak çıkmak zorunda
		MockPlayer player = arena.player(helper.getLevel(), arena.at(16.5, 2.0, 24.5));
		BotPlayer bot = arena.bot(helper.getLevel(), arena.at(16.5, 1.2, 16.5), Skill.USTA, 2);
		Referee referee = fight(arena, bot, player);
		arena.until(100, () -> "bot 3x3 lav çukurundan 5 saniyede çıkamadı, " + hurt(referee, "lava") + " kez yandı, can " + bot.getHealth() + ", sağ=" + bot.isAlive(),
			() -> bot.isAlive() && !bot.isInLava() && bot.onGround(), () -> {
				arena.note(arena.now() + " tick'te çıktı, " + helper.relativeVec(bot.position()) + " " + report(bot, referee));
				arena.succeed();
			});
	}

	/** Araya lav girince bot içinden yürümemeli. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 400)
	public void doesNotWalkIntoLava(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.OBSIDIAN);
		raisedFloor(arena);
		arena.fill(1, 1, 14, 31, 1, 18, Blocks.LAVA);
		MockPlayer player = arena.player(helper.getLevel(), arena.at(16.5, 2.0, 20.5));
		player.anchored = true;
		BotPlayer bot = arena.bot(helper.getLevel(), arena.at(16.5, 2.0, 11.5), Skill.USTA, 2);
		Referee referee = fight(arena, bot, player);
		arena.after(300, () -> {
			arena.note(helper.relativeVec(bot.position()) + " " + report(bot, referee));
			arena.check(hurt(referee, "lava") == 0, "bot lava yürüdü, " + hurt(referee, "lava") + " kez yandı, sağ=" + bot.isAlive());
			arena.succeed();
		});
	}

	/** End'de iki platform arası 5 blok boşluk: bot kenardan atlamamalı. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 400)
	public void doesNotWalkIntoVoid(GameTestHelper helper) {
		Arena arena = new Arena(helper);
		ServerLevel end = arena.server().getLevel(Level.END);
		BlockPos near = new BlockPos(300, 99, 0);
		Arena.platform(end, near, 3, Blocks.OBSIDIAN);
		Arena.platform(end, near.offset(0, 0, 12), 3, Blocks.OBSIDIAN);
		MockPlayer player = arena.player(end, Vec3.atBottomCenterOf(near.offset(0, 1, 9)));
		player.anchored = true;
		BotPlayer bot = arena.bot(end, Vec3.atBottomCenterOf(near.above()), Skill.USTA, 2);
		Referee referee = fight(arena, bot, player);
		arena.after(300, () -> {
			arena.note(bot.position() + " " + report(bot, referee));
			arena.check(bot.isAlive() && bot.getY() >= 99.9, "bot boşluğa düştü, y=" + num(bot.getY()) + ", sağ=" + bot.isAlive());
			arena.succeed();
		});
	}

	private static final String[] LANES = {"düz", "yarım blok", "kar", "merdivenli tepe", "alçak zemin", "bir blokluk duvar", "kapak"};

	/** Her şeritte bir engebe türü; bot 9 blok ötedeki hedefe 15 saniyede varmalı. */
	private static BlockState obstacle(int lane, int row) {
		return switch (lane) {
			case 1 -> row % 2 == 0 ? Blocks.STONE_SLAB.defaultBlockState() : null;
			case 2 -> Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, Math.min(8, 2 + row));
			case 3 -> row == 0 ? Blocks.STONE_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH)
				: row == 5 ? Blocks.STONE_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH) : Blocks.STONE.defaultBlockState();
			case 4 -> row % 3 == 0 ? Blocks.WHITE_CARPET.defaultBlockState() : row % 3 == 1 ? Blocks.STONE_PRESSURE_PLATE.defaultBlockState() : null;
			case 5 -> row == 2 ? Blocks.STONE.defaultBlockState() : null;
			case 6 -> row % 2 == 0 ? Blocks.OAK_TRAPDOOR.defaultBlockState() : null;
			default -> null;
		};
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = 400)
	public void crossesUnevenGround(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		double[] closest = new double[LANES.length];
		for (int lane = 0; lane < LANES.length; lane++) {
			int x = 3 + lane * 4;
			arena.fill(x - 2, 1, 1, x - 2, 6, 31, Blocks.BARRIER);
			arena.fill(x + 2, 1, 1, x + 2, 6, 31, Blocks.BARRIER);
			for (int row = 0; row < 6; row++) {
				BlockState state = obstacle(lane, row);
				for (int dx = -1; state != null && dx <= 1; dx++) {
					helper.setBlock(new BlockPos(x + dx, 1, 8 + row), state);
				}
			}
			BotPlayer foe = arena.dummy(x + 0.5, 15.5, 20);
			BotPlayer bot = arena.bot(x + 0.5, 6.5, Skill.USTA, 20);
			bot.settings().opponent = foe.getUUID();
			int id = lane;
			closest[id] = 99.0;
			arena.eachTick(() -> closest[id] = foe.isAlive() ? Math.min(closest[id], bot.distanceTo(foe)) : 0.0);
		}
		arena.until(300, () -> {
			List<String> stuck = new ArrayList<>();
			for (int lane = 0; lane < LANES.length; lane++) {
				if (closest[lane] > 4.5) {
					stuck.add(LANES[lane] + " (en yakın " + num(closest[lane]) + " blok)");
				}
			}
			return "bot 15 saniyede şu zeminleri geçemedi: " + stuck;
		}, () -> Arrays.stream(closest).allMatch(c -> c <= 4.5), arena::succeed);
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = 500)
	public void fightsInLowTunnel(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		arena.fill(14, 1, 6, 18, 5, 22, Blocks.STONE);
		arena.fill(16, 1, 6, 16, 2, 22, Blocks.AIR);
		BotPlayer foe = arena.dummy(16.5, 17.5, 20);
		BotPlayer bot = arena.bot(16.5, 8.5, Skill.USTA, 20);
		fight(arena, bot, foe);
		Referee victim = Referee.watch(arena, foe);
		arena.until(400, () -> "bot 1x2 tünelde rakibine hasar veremedi, uzaklık " + num(bot.distanceTo(foe)) + ", " + FightTests.report("bot", bot),
			() -> !victim.hurtBy.isEmpty(), arena::succeed);
	}

	/** Rakip sınırın dibindeyken bot, sınırın dışındaki bloklara tıklamaya takılıp kalmamalı. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 600)
	public void fightsAtWorldBorder(GameTestHelper helper) {
		Arena arena = new Arena(helper);
		ServerLevel end = arena.server().getLevel(Level.END);
		end.getWorldBorder().setCenter(0.0, 0.0);
		end.getWorldBorder().setSize(1200.0);
		BlockPos floor = new BlockPos(597, 99, 0);
		Arena.platform(end, floor, 9, Blocks.OBSIDIAN);
		MockPlayer player = arena.player(end, new Vec3(599.4, 100.0, 0.5));
		player.anchored = true;
		Kit.equip(player.player(), 10);
		BotPlayer bot = arena.bot(end, new Vec3(592.5, 100.0, 0.5), Skill.USTA, 20);
		Referee referee = fight(arena, bot, player);
		arena.until(400, () -> "bot sınırda kilitlendi: 20 saniyede " + report(bot, referee) + ", uzaklık " + num(bot.distanceTo(player.player())), () -> referee.clicks.size() >= 16, () -> {
			arena.note(arena.now() + " tick'te " + report(bot, referee));
			arena.succeed();
		});
	}

	/** Dünyanın en üst katında (y=319) blok konamaz; bot denemeye takılmadan kılıçla dövüşmeli. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 600)
	public void fightsAtBuildLimit(GameTestHelper helper) {
		Arena arena = new Arena(helper);
		ServerLevel level = helper.getLevel();
		BlockPos floor = arena.block(16, 0, 16).atY(level.getMaxY());
		Arena.platform(level, floor, 8, Blocks.STONE);
		MockPlayer player = arena.player(level, Vec3.atBottomCenterOf(floor.offset(0, 1, 3)));
		BotPlayer bot = arena.bot(level, Vec3.atBottomCenterOf(floor.offset(0, 1, -3)), Skill.USTA, 20);
		this.mustUseSword(arena, bot, player, fight(arena, bot, player), "en üst katta");
	}

	/** Doğma noktası koruması ya da arsa eklentisi blok koymayı engellerse bot kılıçla dövüşmeli. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 600)
	public void fightsWhereBuildingIsForbidden(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		MockPlayer player = arena.player(16.5, 19.5);
		BotPlayer bot = arena.bot(16.5, 13.5, Skill.USTA, 20);
		Referee referee = fight(arena, bot, player);
		referee.buildingForbidden = true;
		this.mustUseSword(arena, bot, player, referee, "korumalı bölgede");
	}

	/**
	 * 20 saniyede kılıç 32 kez dolar: duran oyuncuya en az yarısı vurulmalı. Reddedilen blok tıkları da sayılı olmalı:
	 * gerçek oyuncu blok koyamadığını birkaç denemede anlar. Sonuç belli olunca test biter.
	 */
	private void mustUseSword(Arena arena, BotPlayer bot, MockPlayer player, Referee referee, String where) {
		player.anchored = true;
		Kit.equip(player.player(), 10);
		arena.eachTick(() -> arena.check(referee.count("koy") <= 32,
			"bot " + where + " kilitlendi: " + arena.now() / 20 + " saniyede " + referee.count("koy") + " boşa blok tıkı (en çok 32), " + referee.count("vur") + " vuruş"));
		arena.until(400, () -> "bot " + where + " 20 saniyede yalnız " + referee.count("vur") + " kez vurdu (en az 16), " + report(bot, referee), () -> referee.count("vur") >= 16, () -> {
			arena.note(arena.now() + " tick'te " + report(bot, referee));
			arena.succeed();
		});
	}

	/** En alt kat: altında yalnız boşluk olan y=0 platformu. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 600)
	public void fightsAtWorldBottom(GameTestHelper helper) {
		Arena arena = new Arena(helper);
		ServerLevel end = arena.server().getLevel(Level.END);
		BlockPos floor = new BlockPos(300, end.getMinY(), 100);
		Arena.platform(end, floor, 8, Blocks.BEDROCK);
		MockPlayer player = arena.player(end, Vec3.atBottomCenterOf(floor.offset(0, 1, 3)));
		player.anchored = true;
		Kit.equip(player.player(), 10);
		BotPlayer bot = arena.bot(end, Vec3.atBottomCenterOf(floor.offset(0, 1, -3)), Skill.USTA, 20);
		Referee referee = fight(arena, bot, player);
		arena.until(400, () -> "bot en alt katta kilitlendi: 20 saniyede " + report(bot, referee) + ", uzaklık " + num(bot.distanceTo(player.player())), () -> referee.clicks.size() >= 16 || !bot.isAlive(), () -> {
			arena.note(arena.now() + " tick'te " + report(bot, referee));
			arena.succeed();
		});
	}

	/** Nether'da anchor patlamaz, doğma noktası kurar: bot hiç koymamalı, crystal ile dövüşmeli. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 700)
	public void usesNoAnchorInNether(GameTestHelper helper) {
		Arena arena = new Arena(helper);
		ServerLevel nether = arena.server().getLevel(Level.NETHER);
		BlockPos floor = new BlockPos(1400, 199, 1000);
		Arena.platform(nether, floor, 8, Blocks.OBSIDIAN);
		MockPlayer player = arena.player(nether, Vec3.atBottomCenterOf(floor.offset(0, 1, 3)));
		player.anchored = true;
		Kit.equip(player.player(), 10);
		BotPlayer bot = arena.bot(nether, Vec3.atBottomCenterOf(floor.offset(0, 1, -3)), Skill.USTA, 24);
		Referee referee = fight(arena, bot, player);
		arena.after(300, () -> {
			arena.note(report(bot, referee));
			long anchors = referee.clicks.stream().filter(c -> c.item().is(Items.RESPAWN_ANCHOR) || c.item().is(Items.GLOWSTONE)).count();
			arena.check(anchors == 0, "bot Nether'da " + anchors + " kez anchor/glowstone kullandı");
			arena.check(bot.brain().crystalsBroken > 5, FightTests.report("bot Nether'da crystal patlatmadı", bot));
			arena.succeed();
		});
	}

	/** End'de crystal'ler ateş bırakır; bot sonuna kadar dövüşebilmeli. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 900)
	public void fightsInTheEnd(GameTestHelper helper) {
		Arena arena = new Arena(helper);
		ServerLevel end = arena.server().getLevel(Level.END);
		BlockPos floor = new BlockPos(300, 99, 200);
		Arena.platform(end, floor, 8, Blocks.END_STONE);
		Arena.platform(end, floor.below(), 8, Blocks.OBSIDIAN);
		MockPlayer player = arena.player(end, Vec3.atBottomCenterOf(floor.offset(0, 1, 3)));
		player.anchored = true;
		Kit.equip(player.player(), 10);
		BotPlayer bot = arena.bot(end, Vec3.atBottomCenterOf(floor.offset(0, 1, -3)), Skill.USTA, 24);
		Referee referee = fight(arena, bot, player);
		int start = arena.server().getTickCount();
		arena.after(400, () -> {
			int late = referee.since(start + 200);
			arena.note(report(bot, referee) + " son 200 tick'te " + late);
			arena.check(late > 10 || !bot.isAlive(), "bot End'de ikinci 10 saniyede yalnız " + late + " kez tıkladı, " + FightTests.report("bot", bot) + " aldığı hasarlar " + referee.hurtBy);
			arena.succeed();
		});
	}

	@GameTest(structure = Arena.STRUCTURE, environment = EASY, maxTicks = 400)
	public void damageModelOnEasy(GameTestHelper helper) {
		expectDifficulty(helper, Difficulty.EASY);
		CoreTests.damageModel(helper);
	}

	@GameTest(structure = Arena.STRUCTURE, environment = HARD, maxTicks = 400)
	public void damageModelOnHard(GameTestHelper helper) {
		expectDifficulty(helper, Difficulty.HARD);
		CoreTests.damageModel(helper);
	}

	private static void expectDifficulty(GameTestHelper helper, Difficulty difficulty) {
		if (helper.getLevel().getDifficulty() != difficulty) {
			throw helper.assertionException(Component.literal("test ortamı kurulmadı, zorluk " + helper.getLevel().getDifficulty()));
		}
	}

	/** Barışçıl'da patlama oyunculara hasar vermez; bot kılıçla dövüşmeyi bilmeli. */
	@GameTest(structure = Arena.STRUCTURE, environment = PEACEFUL, maxTicks = 700)
	public void fightsOnPeaceful(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		expectDifficulty(helper, Difficulty.PEACEFUL);
		MockPlayer player = arena.player(16.5, 18.5);
		BotPlayer bot = arena.bot(16.5, 12.5, Skill.USTA, 10);
		Referee referee = fight(arena, bot, player);
		arena.until(600, () -> "bot Barışçıl'da oyuncuyu öldüremedi, can " + player.life() + ", " + FightTests.report("bot", bot) + " " + referee.summary(),
			() -> player.deaths > 0, arena::succeed);
	}

	/** pvp kapalı, keepInventory açık: hata çıkmamalı, ölen bot eşya düşürmeden tam kitle dönmeli. */
	@GameTest(structure = Arena.STRUCTURE, environment = PVP_OFF, maxTicks = 700)
	public void behavesWithPvpOffAndKeepInventory(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.OBSIDIAN);
		arena.check(!helper.getLevel().isPvpAllowed(), "test ortamı kurulmadı: pvp açık");
		MockPlayer player = arena.player(16.5, 19.5);
		Kit.equip(player.player(), 10);
		BotPlayer bot = arena.bot(16.5, 13.5, Skill.USTA, 10);
		bot.settings().respawnTicks = 60;
		String name = bot.getGameProfile().name();
		Referee referee = fight(arena, bot, player);
		Referee victim = Referee.watch(arena, player);
		arena.after(400, () -> {
			arena.note(report(bot, referee) + ", oyuncunun aldığı hasarlar " + victim.hurtBy + ", oyuncunun ölümü " + player.deaths);
			arena.console("kill " + name);
			arena.after(2, () -> {
				List<String> drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, bot.getBoundingBox().inflate(16.0)).stream().map(i -> i.getItem().toString()).toList();
				arena.check(drops.isEmpty(), "ölen bot eşya düşürdü: " + drops);
			});
			arena.until(100, () -> "bot geri gelmedi", () -> BotManager.get(name) != bot, () -> {
				BotPlayer again = BotManager.get(name);
				arena.check(CommandTests.count(again, Items.TOTEM_OF_UNDYING) == 10, "bot 10 totemle dönmeli: " + CommandTests.count(again, Items.TOTEM_OF_UNDYING));
				arena.succeed();
			});
		});
	}

	/** End'deki çıkış kapısı istemciye jenerik gösterip cevap bekler; istemcisi olmayan bot orada hayalet kalmamalı. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 300)
	public void survivesEndExitPortal(GameTestHelper helper) {
		Arena arena = new Arena(helper);
		ServerLevel end = arena.server().getLevel(Level.END);
		BlockPos floor = new BlockPos(300, 99, 300);
		Arena.platform(end, floor, 2, Blocks.OBSIDIAN);
		BotPlayer bot = arena.dummy(end, Vec3.atBottomCenterOf(floor.above()), 5);
		bot.settings().respawnTicks = 60;
		String name = bot.getGameProfile().name();
		arena.after(10, () -> {
			end.setBlockAndUpdate(floor.above(), Blocks.END_PORTAL.defaultBlockState());
			arena.after(20, () -> end.setBlockAndUpdate(floor.above(), Blocks.AIR.defaultBlockState()));
			arena.after(200, () -> {
				ServerPlayer listed = arena.server().getPlayerList().getPlayerByName(name);
				boolean inWorld = false;
				for (ServerLevel level : arena.server().getAllLevels()) {
					inWorld |= level.players().stream().anyMatch(p -> p.getGameProfile().name().equals(name));
				}
				arena.check((listed != null) == inWorld, "End çıkış kapısına giren bot hayalet oldu: oyuncu listesinde " + (listed != null) + ", dünyada " + inWorld);
				arena.succeed();
			});
		});
	}

	/** Botun önüne konan engel; bot (x, 1, 10) bloğunda, rakip z=17'de durur (10 bloktan yakın: bot inci atmaz, yürümek zorunda). */
	private interface Obstacle {
		void build(Arena arena, int x);
	}

	/** Şeritlerin her birine bir engel kurar; bot 20 saniyede rakibine 4,5 bloktan çok yaklaşmalı. */
	private static void mustGetPast(GameTestHelper helper, Map<String, Obstacle> obstacles) {
		Arena arena = new Arena(helper, Blocks.STONE);
		Map<String, double[]> closest = new LinkedHashMap<>();
		int x = 5;
		for (Map.Entry<String, Obstacle> entry : obstacles.entrySet()) {
			if (x > 5) {
				arena.fill(x - 5, 1, 1, x - 5, 5, 31, Blocks.BARRIER);
			}
			entry.getValue().build(arena, x);
			BotPlayer foe = arena.dummy(x + 0.5, 17.5, 24);
			BotPlayer bot = arena.bot(x + 0.5, 10.5, Skill.USTA, 24);
			bot.settings().opponent = foe.getUUID();
			double[] best = {99.0};
			closest.put(entry.getKey(), best);
			arena.eachTick(() -> best[0] = foe.isAlive() ? Math.min(best[0], bot.distanceTo(foe)) : 0.0);
			x += 10;
		}
		arena.until(400, () -> "bot 20 saniyede şuradan çıkamadı: " + closest.entrySet().stream().filter(c -> c.getValue()[0] > 4.5)
				.map(c -> c.getKey() + " (en yakın " + num(c.getValue()[0]) + " blok)").toList(),
			() -> closest.values().stream().allMatch(c -> c[0] <= 4.5), arena::succeed);
	}

	/** Oyuncu ağacın, direğin, duvarın arkasında durunca bot önünde donup kalmamalı. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 500)
	public void walksAroundWalls(GameTestHelper helper) {
		Map<String, Obstacle> walls = new LinkedHashMap<>();
		for (int width : new int[] {1, 3, 5}) {
			walls.put(width + " blok geniş, 2 blok yüksek engel", (arena, x) -> arena.fill(x - width / 2, 1, 12, x + width / 2, 2, 12, Blocks.BEDROCK));
		}
		mustGetPast(helper, walls);
	}

	/**
	 * Çıkışı rakibin ters yönünde kalan cepten de çıkabilmeli. Dövüş ilerledikçe alan botun kendi koyduğu obsidyenle
	 * böyle doluyor ve bot rakibine bakarak sonsuza dek duruyor (soak koşularında 1 ile 4 dakika arası donmalar).
	 */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 500)
	public void leavesDeadEnds(GameTestHelper helper) {
		Map<String, Obstacle> pockets = new LinkedHashMap<>();
		pockets.put("bir blok derin cep", (arena, x) -> {
			arena.fill(x - 1, 1, 10, x + 1, 2, 11, Blocks.BEDROCK);
			arena.fill(x, 1, 10, x, 2, 10, Blocks.AIR);
		});
		pockets.put("üç blok derin cep", (arena, x) -> {
			arena.fill(x - 1, 1, 8, x + 1, 2, 11, Blocks.BEDROCK);
			arena.fill(x, 1, 8, x, 2, 10, Blocks.AIR);
		});
		pockets.put("yandan açık cep", (arena, x) -> {
			arena.fill(x - 1, 1, 9, x + 1, 2, 11, Blocks.BEDROCK);
			arena.fill(x, 1, 10, x + 1, 2, 10, Blocks.AIR);
			arena.fill(x + 1, 1, 12, x + 1, 2, 12, Blocks.BEDROCK);
		});
		mustGetPast(helper, pockets);
	}
}
