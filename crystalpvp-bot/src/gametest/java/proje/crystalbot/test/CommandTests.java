package proje.crystalbot.test;

import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.HitResult;
import org.jspecify.annotations.Nullable;
import proje.crystalbot.ai.Skill;
import proje.crystalbot.bot.BotManager;
import proje.crystalbot.bot.BotPlayer;

/** Komutlar, sohbete yazan gerçek bir oyuncu üzerinden: doğru, yanlış, yetkisiz, garip yerlerde. */
public final class CommandTests {
	/** Tüm botları etkileyen komutlar başka testleri bozmasın diye ayrı koşar. */
	private static final String ALONE = "crystalbot-test:komut";
	private static final String TWO = "crystalbot-test:iki_oyuncu";

	/** Bu oyuncunun çağırdığı bot; yoksa null. Test sonunda silinir. */
	private static @Nullable BotPlayer botOf(Arena arena, MockPlayer player) {
		BotPlayer bot = BotManager.bots().stream().filter(b -> player.profile.id().equals(b.settings().opponent)).findFirst().orElse(null);
		if (bot != null) {
			String name = bot.getGameProfile().name();
			arena.cleanup(() -> BotManager.remove(name));
		}
		return bot;
	}

	private static BotPlayer call(Arena arena, MockPlayer player, String command) {
		List<String> answer = player.command(command);
		BotPlayer bot = botOf(arena, player);
		arena.check(bot != null, "/" + command + " bot getirmedi, cevap: " + answer);
		return bot;
	}

	static int count(ServerPlayer player, Item item) {
		Inventory inv = player.getInventory();
		int count = 0;
		for (int i = 0; i < inv.getContainerSize(); i++) {
			count += inv.getItem(i).is(item) ? inv.getItem(i).getCount() : 0;
		}
		return count;
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = 900)
	public void playerCallsBotAndIsAttacked(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		MockPlayer player = arena.player(16.5, 10.5).op();
		player.command("cbot kit");
		ServerPlayer body = player.player();
		arena.check(body.getOffhandItem().is(Items.TOTEM_OF_UNDYING) && body.getItemBySlot(EquipmentSlot.CHEST).is(Items.NETHERITE_CHESTPLATE), "kit oyuncuya verilmeli");
		BotPlayer bot = call(arena, player, "cbot baslat kolay");
		arena.check(bot.settings().skill == Skill.KOLAY, "seviye kolay olmalı");
		double distance = bot.distanceTo(body);
		arena.check(distance > 5.0 && distance < 9.0, "bot oyuncunun 7 blok önünde doğmalı: " + distance);
		arena.until(800, () -> "bot oyuncunun canını düşürmeli, " + FightTests.report("bot", bot),
			() -> player.deaths > 0 || player.player().getHealth() < 20.0F, arena::succeed);
	}

	@GameTest(structure = Arena.STRUCTURE, environment = ALONE, maxTicks = 1500)
	public void everyCommandInOrder(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		MockPlayer player = arena.player(16.5, 10.5).op();
		for (String command : List.of("cbot dur", "cbot devam", "cbot seviye zor", "cbot totem 5", "cbot canlanma true")) {
			this.expect(arena, player, command, "Önce bot çağır");
		}
		this.expect(arena, player, "cbot sil", "Silinecek bot yok");
		arena.check(player.command("cbot").size() >= 7, "/cbot yardım yazmalı");

		player.command("cbot kit");
		BotPlayer first = call(arena, player, "cbot baslat");
		String name = first.getGameProfile().name();
		Referee referee = Referee.watch(arena, first);
		arena.check(first.settings().skill == Skill.ORTA, "seviye yazılmazsa orta olmalı");
		this.expect(arena, player, "cbot seviye USTA", "usta");
		arena.check(first.settings().skill == Skill.USTA, "seviye değişmeli");
		arena.until(300, () -> "bot dövüşe başlamadı", () -> referee.clicks.size() > 3, () -> {
			this.expect(arena, player, "cbot dur", "durdu");
			int stopped = arena.server().getTickCount() + 1;
			arena.after(80, () -> {
				arena.check(referee.since(stopped) == 0, "durmuş bot tıkladı");
				this.expect(arena, player, "cbot devam", "devam");
				int resumed = arena.server().getTickCount();
				arena.until(300, () -> "bot devam etmedi", () -> referee.since(resumed) > 3, () -> {
					this.expect(arena, player, "cbot totem 3", "3 totem");
					arena.server().getCommands().performPrefixedCommand(arena.server().createCommandSourceStack(), "kill " + name);
					arena.until(100, () -> "bot geri gelmedi", () -> BotManager.get(name) != first, () -> this.afterReturn(arena, player, name));
				});
			});
		});
	}

	private void afterReturn(Arena arena, MockPlayer player, String name) {
		BotPlayer second = BotManager.get(name);
		arena.check(count(second, Items.TOTEM_OF_UNDYING) == 3, "geri gelen bot 3 totem taşımalı: " + count(second, Items.TOTEM_OF_UNDYING));
		arena.check(second.settings().skill == Skill.USTA, "seviye ölünce unutulmamalı");
		this.expect(arena, player, "cbot canlanma false", "gelmeyecek");
		arena.server().getCommands().performPrefixedCommand(arena.server().createCommandSourceStack(), "kill " + name);
		arena.after(100, () -> {
			arena.check(BotManager.names().isEmpty(), "canlanma kapalıyken bot kaydı kalmamalı: " + BotManager.names());
			arena.check(arena.server().getPlayerList().getPlayerByName(name) == null, "ölen bot oyuncu listesinde kalmamalı");
			this.expect(arena, player, "cbot dur", "Önce bot çağır");
			call(arena, player, "cbot baslat zor");
			call(arena, player, "cbot baslat zor");
			this.expect(arena, player, "cbot sil", "2 bot silindi");
			arena.check(BotManager.names().isEmpty() && arena.server().getPlayerList().getPlayerByName(name) == null, "sil hepsini kaldırmalı");
			arena.succeed();
		});
	}

	private void expect(Arena arena, MockPlayer player, String command, String part) {
		List<String> answer = player.command(command);
		arena.check(answer.stream().anyMatch(line -> line.contains(part)), "/" + command + " cevabında '" + part + "' olmalı: " + answer);
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = 40)
	public void wrongInputIsExplained(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		MockPlayer player = arena.player(16.5, 10.5).op();
		for (String command : List.of("cbot baslat imkansiz", "cbot baslat usta usta", "cbot seviye", "cbot seviye x", "cbot totem 25", "cbot totem -1", "cbot totem abc",
			"cbot canlanma belki", "cbot olmayan", "cbot baslat ü", "cbot totem 99999999999")) {
			List<String> answer = player.command(command);
			arena.check(!answer.isEmpty(), "/" + command + " cevapsız kaldı");
			arena.check(botOf(arena, player) == null, "/" + command + " bot getirdi");
		}
		arena.succeed();
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = 40)
	public void needsPermission(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		MockPlayer player = arena.player(16.5, 10.5);
		for (String command : List.of("cbot baslat", "cbot kit", "cbot sil", "cbot")) {
			List<String> answer = player.command(command);
			arena.check(answer.stream().anyMatch(line -> line.contains("Unknown or incomplete command")), "yetkisiz oyuncu /" + command + " kullanabildi: " + answer);
		}
		arena.check(botOf(arena, player) == null && player.player().getInventory().isEmpty(), "yetkisiz oyuncuya bot ya da kit verildi");
		arena.succeed();
	}

	/** Her bot yalnız kendisini çağıran oyuncuyla dövüşmeli. */
	@GameTest(structure = Arena.STRUCTURE, environment = TWO, maxTicks = 700)
	public void twoPlayersCallTheirOwnBots(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		MockPlayer a = arena.player(8.5, 8.5).op();
		MockPlayer b = arena.player(24.5, 8.5).op();
		a.command("cbot kit");
		b.command("cbot kit");
		BotPlayer botA = call(arena, a, "cbot baslat usta");
		BotPlayer botB = call(arena, b, "cbot baslat usta");
		arena.check(botA != botB && !botA.getUUID().equals(botB.getUUID()), "iki ayrı bot olmalı");
		Referee refA = Referee.watch(arena, botA);
		Referee refB = Referee.watch(arena, botB);
		arena.after(400, () -> {
			for (Referee referee : List.of(refA, refB)) {
				List<String> wrong = referee.faults.stream().filter(f -> f.contains("rakibi olmayan")).toList();
				arena.check(wrong.isEmpty(), "bot başkasının oyuncusuna vurdu: " + wrong);
				arena.check(referee.clicks.size() > 5, "iki bot da dövüşmeli: " + referee.summary());
			}
			arena.succeed();
		});
	}

	/** Evin içinde çağrılan bot duvarın arkasına değil, oyuncunun yanına gelmeli. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 40)
	public void botAppearsInSameRoom(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		// iç ölçüsü 5x5x3 olan kapalı oda
		arena.fill(13, 1, 13, 19, 4, 19, Blocks.OBSIDIAN);
		arena.fill(14, 1, 14, 18, 3, 18, Blocks.AIR);
		MockPlayer player = arena.player(16.5, 15.5).op();
		BotPlayer bot = call(arena, player, "cbot baslat");
		HitResult between = helper.getLevel().clip(new ClipContext(player.player().getEyePosition(), bot.getEyePosition(), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, bot));
		arena.check(between.getType() == HitResult.Type.MISS, "bot odanın dışında doğdu: oyuncuya uzaklığı " + bot.distanceTo(player.player()) + ", arada duvar var");
		arena.succeed();
	}

	/** Tek kişilik boşlukta bot duvara gömülmemeli. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 200)
	public void botIsNotBuriedInTightSpot(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		arena.fill(9, 1, 9, 23, 8, 23, Blocks.OBSIDIAN);
		arena.fill(16, 1, 16, 16, 2, 16, Blocks.AIR);
		MockPlayer player = arena.player(16.5, 16.5).op();
		player.player().setGameMode(GameType.CREATIVE);
		BotPlayer bot = call(arena, player, "cbot baslat");
		arena.after(100, () -> {
			arena.check(helper.getLevel().noCollision(bot, bot.getBoundingBox().deflate(0.01)), "bot bloğun içinde: " + helper.relativeVec(bot.position()));
			arena.check(bot.isAlive() && bot.getHealth() == 20.0F, "bot zarar gördü, can " + bot.getHealth());
			arena.succeed();
		});
	}

	/** Havada çağrılan bot ya yere inmiş gelmeli ya da komut neden gelmediğini söylemeli; her doğuşta düşüp ölmemeli. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 400)
	public void callingInMidAirIsSafe(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		MockPlayer player = arena.player(16.5, 16.5).op();
		player.player().setGameMode(GameType.CREATIVE);
		player.anchored = true;
		player.teleport(helper.getLevel(), arena.at(16.5, 121.0, 16.5));
		List<String> answer = player.command("cbot baslat");
		BotPlayer bot = botOf(arena, player);
		if (bot == null) {
			arena.check(!answer.isEmpty(), "bot gelmedi, sebep de yazılmadı");
			arena.succeed();
			return;
		}
		arena.after(200, () -> {
			arena.check(bot.isAlive() && bot.onGround(), "bot yerde ve sağ olmalı");
			arena.check(count(bot, Items.TOTEM_OF_UNDYING) == 10, "bot doğar doğmaz düşüp totem harcadı, kalan " + count(bot, Items.TOTEM_OF_UNDYING));
			arena.succeed();
		});
	}

	/** Yüzen oyuncunun çağırdığı bot boğulmadan yanına gelip dövüşmeli. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 500)
	public void callingWhileSwimmingWorks(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		EnvironmentTests.pool(arena);
		MockPlayer player = arena.player(helper.getLevel(), arena.at(16.5, 5.0, 14.5)).op();
		player.command("cbot kit");
		player.anchored = true;
		player.teleport(helper.getLevel(), arena.at(16.5, 3.2, 14.5));
		BotPlayer bot = call(arena, player, "cbot baslat usta");
		Referee referee = Referee.watch(arena, bot);
		arena.check(helper.getLevel().noCollision(bot), "bot bloğun içinde doğdu");
		// nefes 15 saniye yeter; 18 saniye sonra boğulma başlamış olurdu
		arena.after(360, () -> {
			arena.note("sağ=" + bot.isAlive() + " " + referee.summary() + " " + referee.hurtBy);
			arena.check(!referee.hurtBy.containsKey("drown"), "suda çağrılan bot boğuldu: " + referee.hurtBy);
			arena.check(referee.clicks.size() > 5, "suda çağrılan bot dövüşmedi: " + referee.summary());
			arena.succeed();
		});
	}

	/** Kit, oyuncunun eski eşyasını yok etmemeli. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 40)
	public void kitDoesNotDestroyOldItems(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		MockPlayer player = arena.player(16.5, 16.5).op();
		ServerLevel level = helper.getLevel();
		player.player().getInventory().setItem(20, new ItemStack(Items.DIAMOND, 33));
		List<String> answer = player.command("cbot kit");
		arena.after(2, () -> {
			int kept = count(player.player(), Items.DIAMOND);
			int dropped = level.getEntitiesOfClass(ItemEntity.class, player.player().getBoundingBox().inflate(6.0)).stream()
				.map(ItemEntity::getItem).filter(s -> s.is(Items.DIAMOND)).mapToInt(ItemStack::getCount).sum();
			arena.check(kept + dropped == 33, "/cbot kit oyuncunun 33 elmasından " + (33 - kept - dropped) + " tanesini sildi, cevap: " + answer);
			arena.succeed();
		});
	}
}
