package proje.crystalbot.test;

import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import proje.crystalbot.ai.Skill;
import proje.crystalbot.bot.BotManager;
import proje.crystalbot.bot.BotPlayer;

/** Botun ömrü: ölüm, dönüş, silinme ve yönetici komutları. */
public final class LifecycleTests {
	/** Fabric'in "oyuncu girdi/çıktı" olaylarını alan oyuncu adları: başka modların gördüğü budur. */
	private static final List<String> JOINED = new ArrayList<>();
	private static final List<String> LEFT = new ArrayList<>();

	static {
		ServerPlayConnectionEvents.JOIN.register((listener, sender, server) -> JOINED.add(listener.player.getGameProfile().name()));
		ServerPlayConnectionEvents.DISCONNECT.register((listener, server) -> LEFT.add(listener.player.getGameProfile().name()));
	}

	private static final Set<Item> KIT = Set.of(
		Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE, Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS, Items.NETHERITE_SWORD, Items.NETHERITE_PICKAXE,
		Items.END_CRYSTAL, Items.OBSIDIAN, Items.RESPAWN_ANCHOR, Items.GLOWSTONE, Items.GOLDEN_APPLE, Items.ENDER_PEARL, Items.TOTEM_OF_UNDYING, Items.EXPERIENCE_BOTTLE
	);

	private static String name(BotPlayer bot) {
		return bot.getGameProfile().name();
	}

	/** /kick'in yaptığı çağrı; komutun kendisi test sunucusunda "tek oyunculu" diye reddediliyor. */
	private static void kick(BotPlayer bot) {
		bot.connection.disconnect(Component.translatable("multiplayer.disconnect.kicked"));
	}

	/** /tp; koordinat "1.2E7" diye yazılırsa komut anlamıyor. */
	private static void tp(Arena arena, BotPlayer bot, Vec3 to) {
		arena.console(String.format(Locale.ROOT, "tp %s %.3f %.3f %.3f", name(bot), to.x, to.y, to.z));
	}

	/** Bu adla listede, dünyada ve bot kaydında toplam kaç varlık olduğu: hepsi aynı sayıda olmalı. */
	private static void expectCopies(Arena arena, String when, String name, int copies) {
		long listed = arena.server().getPlayerList().getPlayers().stream().filter(p -> p.getGameProfile().name().equals(name)).count();
		long inWorld = 0;
		for (ServerLevel level : arena.server().getAllLevels()) {
			inWorld += level.players().stream().filter(p -> p.getGameProfile().name().equals(name)).count();
		}
		long registered = BotManager.names().stream().filter(name::equals).count();
		arena.check(listed == copies && inWorld == copies && registered == copies,
			when + " " + copies + " bot olmalı: listede " + listed + ", dünyada " + inWorld + ", kayıtta " + registered);
	}

	private static List<ItemStack> inventory(BotPlayer bot) {
		List<ItemStack> stacks = new ArrayList<>();
		for (int i = 0; i < bot.getInventory().getContainerSize(); i++) {
			stacks.add(bot.getInventory().getItem(i).copy());
		}
		return stacks;
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = 500)
	public void diesCleanlyAndReturnsWithFullKit(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		BotPlayer foe = arena.dummy(16.5, 18.5, 20);
		BotPlayer bot = arena.bot(16.5, 10.5, Skill.USTA, 10);
		bot.settings().opponent = foe.getUUID();
		bot.settings().respawnTicks = 60;
		List<ItemStack> fresh = inventory(bot);
		Vec3 home = bot.position();
		String name = name(bot);
		// eşyası karışmış, yıpranmış olsun
		arena.after(100, () -> {
			arena.console("kill " + name);
			arena.check(!bot.isAlive(), "/kill totemli botu da öldürmeli");
			int died = arena.now();
			arena.after(2, () -> {
				List<String> drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, bot.getBoundingBox().inflate(12.0)).stream()
					.map(ItemEntity::getItem).filter(s -> KIT.contains(s.getItem())).map(ItemStack::toString).toList();
				arena.check(drops.isEmpty(), "bot ölünce eşya düşürdü: " + drops);
			});
			arena.until(100, () -> "bot geri gelmedi", () -> BotManager.get(name) != bot, () -> {
				BotPlayer again = BotManager.get(name);
				again.settings().paused = true;
				int wait = arena.now() - died;
				arena.check(Math.abs(wait - 60) <= 1, "bot 60 tick sonra gelmeli, " + wait + " tick sonra geldi");
				arena.check(again.position().distanceTo(home) < 0.5, "bot evinde doğmalı, uzaklık " + again.position().distanceTo(home));
				arena.check(again.getHealth() == 20.0F && again.getFoodData().getFoodLevel() == 20, "can ve açlık dolu olmalı");
				List<ItemStack> now = inventory(again);
				for (int i = 0; i < fresh.size(); i++) {
					arena.check(ItemStack.matches(fresh.get(i), now.get(i)), i + ". göz farklı: " + fresh.get(i) + " yerine " + now.get(i));
				}
				arena.after(20, () -> {
					expectCopies(arena, "dönüşten sonra", name, 1);
					arena.succeed();
				});
			});
		});
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = 40)
	public void totemCountIsExact(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		List<String> wrong = new ArrayList<>();
		int x = 4;
		for (int totems : new int[] {0, 1, 2, 10, 20, 23, 24}) {
			int real = CommandTests.count(arena.dummy(x, 16.5, totems), Items.TOTEM_OF_UNDYING);
			if (real != totems) {
				wrong.add(totems + " istendi, " + real + " verildi");
			}
			x += 4;
		}
		arena.check(wrong.isEmpty(), "totem sayısı tutmuyor: " + wrong);
		arena.succeed();
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = 400)
	public void removedMidFightLeavesNothing(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		BotPlayer a = arena.bot(16.5, 12.5, Skill.USTA, 20);
		BotPlayer b = arena.bot(16.5, 20.5, Skill.USTA, 20);
		Arena.duel(a, b);
		a.settings().respawnTicks = 60;
		Referee referee = Referee.watch(arena, b);
		arena.until(200, () -> "dövüş başlamadı", () -> referee.clicks.size() > 5, () -> {
			arena.check(BotManager.remove(name(a)), "silinebilmeli");
			expectCopies(arena, "silindikten sonra", name(a), 0);
			int from = arena.server().getTickCount() + 1;
			arena.after(100, () -> {
				expectCopies(arena, "silindikten 100 tick sonra", name(a), 0);
				arena.check(referee.since(from) == 0, "rakibi silinen bot " + referee.since(from) + " kez tıkladı");
				arena.succeed();
			});
		});
	}

	/** Ceset yerdeyken silinen bot geri gelmemeli. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 200)
	public void removedWhileDeadStaysGone(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		BotPlayer bot = arena.dummy(16.5, 16.5, 2);
		bot.settings().respawnTicks = 60;
		arena.after(10, () -> {
			arena.console("kill " + name(bot));
			arena.after(5, () -> {
				arena.check(BotManager.remove(name(bot)), "ölü bot da silinebilmeli");
				arena.after(100, () -> {
					expectCopies(arena, "ölüyken silindikten sonra", name(bot), 0);
					arena.succeed();
				});
			});
		});
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = 200)
	public void kickedBotStaysGone(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		BotPlayer bot = arena.dummy(16.5, 16.5, 2);
		bot.settings().respawnTicks = 60;
		arena.after(10, () -> {
			kick(bot);
			arena.after(100, () -> {
				expectCopies(arena, "/kick sonrası", name(bot), 0);
				arena.succeed();
			});
		});
	}

	/** Ölüm anında atılan bot da geri gelmemeli. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 200)
	public void kickedWhileDeadStaysGone(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		BotPlayer bot = arena.dummy(16.5, 16.5, 2);
		bot.settings().respawnTicks = 60;
		arena.after(10, () -> {
			arena.console("kill " + name(bot));
			arena.after(5, () -> {
				kick(bot);
				arena.after(100, () -> {
					expectCopies(arena, "ölüyken /kick sonrası", name(bot), 0);
					arena.succeed();
				});
			});
		});
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = 500)
	public void fightsOnAfterTeleport(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		BotPlayer foe = arena.dummy(16.5, 24.5, 20);
		BotPlayer bot = arena.bot(16.5, 16.5, Skill.USTA, 20);
		bot.settings().opponent = foe.getUUID();
		Referee referee = Referee.watch(arena, bot);
		arena.until(200, () -> "dövüş başlamadı", () -> referee.clicks.size() > 3, () -> {
			Vec3 to = arena.at(4.5, 1.0, 4.5);
			tp(arena, bot, to);
			arena.check(bot.position().distanceTo(to) < 0.01, "/tp botu taşımalı");
			int from = arena.server().getTickCount();
			arena.after(2, () -> arena.check(bot.position().distanceTo(to) < 1.5, "bot ışınlandığı yerden geri sıçradı"));
			arena.until(300, () -> "ışınlanan bot dövüşü sürdürmedi", () -> referee.since(from) > 3, arena::succeed);
		});
	}

	/** Boyut değiştiren bot da hasar almalı; istemcisi olmadığı için "yükleniyor" durumunda kalmamalı. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 300)
	public void takesDamageAfterChangingDimension(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		ServerLevel nether = arena.server().getLevel(Level.NETHER);
		BlockPos floor = new BlockPos(1200, 199, 1000);
		BlockPos.betweenClosed(floor.offset(-2, 0, -2), floor.offset(2, 0, 2)).forEach(p -> nether.setBlockAndUpdate(p, Blocks.OBSIDIAN.defaultBlockState()));
		BotPlayer bot = arena.dummy(16.5, 16.5, 2);
		arena.after(10, () -> {
			arena.console("execute in minecraft:the_nether run tp " + name(bot) + " 1200.5 200 1000.5");
			arena.check(bot.level() == nether, "bot Nether'a geçmeli");
			arena.after(100, () -> {
				float before = bot.getHealth();
				bot.hurtServer(nether, nether.damageSources().generic(), 5.0F);
				arena.check(bot.getHealth() < before, "boyut değiştiren bot ölümsüz kaldı, can " + bot.getHealth());
				arena.succeed();
			});
		});
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = 700)
	public void obeysGameModeCommand(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		BotPlayer foe = arena.dummy(16.5, 18.5, 20);
		BotPlayer bot = arena.bot(16.5, 12.5, Skill.USTA, 20);
		bot.settings().opponent = foe.getUUID();
		Referee referee = Referee.watch(arena, bot);
		arena.until(200, () -> "dövüş başlamadı", () -> referee.clicks.size() > 3, () -> {
			arena.console("gamemode creative " + name(bot));
			arena.after(60, () -> {
				arena.console("gamemode spectator " + name(bot));
				int from = arena.server().getTickCount() + 1;
				arena.after(60, () -> {
					arena.check(referee.since(from) == 0, "izleyici kipindeki bot " + referee.since(from) + " kez vurdu/tıkladı");
					arena.console("gamemode survival " + name(bot));
					arena.succeed();
				});
			});
		});
	}

	/** Bot gittikten sonra dünyada oyuncu dosyası kalmamalı. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 100)
	public void leavesNoFilesBehind(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		BotPlayer bot = arena.dummy(16.5, 16.5, 2);
		arena.after(20, () -> {
			BotManager.remove(name(bot));
			List<String> left = new ArrayList<>();
			for (LevelResource dir : List.of(LevelResource.PLAYER_DATA_DIR, LevelResource.PLAYER_STATS_DIR, LevelResource.PLAYER_ADVANCEMENTS_DIR)) {
				for (String ending : List.of(".dat", ".json")) {
					Path file = arena.server().getWorldPath(dir).resolve(bot.getUUID() + ending);
					if (Files.exists(file)) {
						left.add(dir.id() + "/" + file.getFileName());
					}
				}
			}
			arena.check(left.isEmpty(), "silinen botun dosyaları kaldı: " + left);
			arena.succeed();
		});
	}

	/** Evinin üstüne blok konduysa bot duvarın içinde doğup ölmemeli. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 400)
	public void returnsSafelyWhenHomeIsBlocked(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		BotPlayer bot = arena.dummy(16.5, 16.5, 0);
		bot.settings().respawnTicks = 60;
		arena.after(10, () -> {
			arena.console("kill " + name(bot));
			arena.fill(15, 1, 15, 17, 4, 17, Blocks.OBSIDIAN);
			arena.until(100, () -> "bot geri gelmedi", () -> BotManager.get(name(bot)) != bot, () -> {
				BotPlayer again = BotManager.get(name(bot));
				arena.after(60, () -> {
					arena.check(helper.getLevel().noCollision(again, again.getBoundingBox().deflate(0.01)), "bot bloğun içinde doğdu, can " + again.getHealth());
					arena.check(again.getHealth() == 20.0F, "bot doğduğu yerde hasar aldı, can " + again.getHealth());
					arena.succeed();
				});
			});
		});
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = 400)
	public void returnsHomeAfterFallingOutOfWorld(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		BotPlayer bot = arena.dummy(16.5, 16.5, 5);
		bot.settings().respawnTicks = 60;
		Vec3 home = bot.position();
		arena.after(10, () -> {
			tp(arena, bot, new Vec3(home.x, -150.0, home.z));
			arena.until(300, () -> "boşluğa düşen bot geri gelmedi, y=" + bot.getY() + " can " + bot.getHealth(), () -> BotManager.get(name(bot)) != bot, () -> {
				arena.check(BotManager.get(name(bot)).position().distanceTo(home) < 0.5, "bot evinde doğmalı");
				expectCopies(arena, "boşluktan sonra", name(bot), 1);
				arena.succeed();
			});
		});
	}

	/** Sohbette botun başarımları: "made the advancement", "reached the goal", "completed the challenge". */
	private static List<String> achievements(MockPlayer reader, BotPlayer bot) {
		return reader.chat.stream().filter(line -> line.startsWith(name(bot) + " has ")).toList();
	}

	/** Totemi harcanan bot sohbete başarım yazdırmamalı; /reload sonrasında da. */
	@GameTest(structure = Arena.STRUCTURE, environment = "crystalbot-test:yeniden_yukle", maxTicks = 100)
	public void earnsNoAdvancementsAfterReload(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		MockPlayer player = arena.player(16.5, 20.5);
		BotPlayer bot = arena.dummy(16.5, 16.5, 5);
		arena.after(10, () -> {
			this.popTotem(arena, bot, 4);
			arena.after(5, () -> {
				arena.check(achievements(player, bot).isEmpty(), "bot başarım kazandı: " + achievements(player, bot));
				// /reload'un oyunculara yaptığı iş
				arena.server().getPlayerList().reloadResources();
				arena.after(30, () -> {
					this.popTotem(arena, bot, 3);
					arena.after(5, () -> {
						arena.check(achievements(player, bot).isEmpty(), "/reload'dan sonra bot başarım kazandı: " + achievements(player, bot));
						arena.succeed();
					});
				});
			});
		});
	}

	private void popTotem(Arena arena, BotPlayer bot, int left) {
		bot.hurtServer(bot.level(), bot.level().damageSources().generic(), 1000.0F);
		int count = CommandTests.count(bot, Items.TOTEM_OF_UNDYING);
		arena.check(bot.isAlive() && count == left, "test boşuna: bot totem harcamadı, kalan " + count);
	}

	/** Giren her bot için diğer modlar çıkışı da görmeli; yoksa onu sonsuza dek sunucuda sanırlar. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 60)
	public void otherModsSeeTheBotLeave(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		MockPlayer player = arena.player(16.5, 20.5);
		BotPlayer bot = arena.dummy(16.5, 16.5, 1);
		arena.after(10, () -> {
			player.quit();
			BotManager.remove(name(bot));
			arena.after(5, () -> {
				arena.check(JOINED.contains(player.name()) && LEFT.contains(player.name()), "test boşuna: gerçek oyuncunun giriş çıkışı görülmedi");
				arena.check(JOINED.contains(name(bot)), "bot için giriş olayı gelmedi");
				arena.check(LEFT.contains(name(bot)), "bot için giriş olayı geldi, çıkış olayı gelmedi");
				arena.succeed();
			});
		});
	}

	/** Ölen botlar bellekten silinmeli: her ölümde bir bot birikirse uzun antrenmanda bellek dolar. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 400)
	public void deadBotsLeaveMemory(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		String name = name(arena.dummy(16.5, 16.5, 0));
		BotManager.get(name).settings().respawnTicks = 0;
		List<WeakReference<BotPlayer>> lives = new ArrayList<>();
		this.dieRepeatedly(arena, name, lives, () -> {
			System.gc();
			long left = lives.stream().filter(life -> life.get() != null).count();
			arena.note("ölen " + lives.size() + " bottan bellekte kalan " + left);
			arena.check(left <= 1, "ölen " + lives.size() + " bottan " + left + " tanesi bellekte kaldı");
			arena.succeed();
		});
	}

	private void dieRepeatedly(Arena arena, String name, List<WeakReference<BotPlayer>> lives, Runnable then) {
		if (lives.size() == 5) {
			arena.after(10, then);
			return;
		}
		WeakReference<BotPlayer> life = new WeakReference<>(BotManager.get(name));
		lives.add(life);
		arena.console("kill " + name);
		arena.until(100, () -> "bot geri gelmedi", () -> BotManager.get(name) != life.get(), () -> this.dieRepeatedly(arena, name, lives, then));
	}
}
