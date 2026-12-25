package proje.crystalbot.test;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import proje.crystalbot.ai.Skill;
import proje.crystalbot.bot.BotManager;
import proje.crystalbot.bot.BotPlayer;
import proje.crystalbot.bot.Kit;

/** Oyuncunun başına gelebilecekler: ölüp dirilme, çıkıp girme, kip ve boyut değiştirme, kalabalık. */
public final class PlayerTests {
	/** Botun birkaç kez tıklaması için bol bol yeten süre. */
	private static final int SOON = 300;

	private static final class Fight {
		final Arena arena;
		final MockPlayer player;
		final BotPlayer bot;
		final Referee referee;

		Fight(GameTestHelper helper, boolean kit) {
			this.arena = new Arena(helper, Blocks.STONE);
			this.player = this.arena.player(16.5, 20.5);
			if (kit) {
				Kit.equip(this.player.player(), 20);
			}
			this.bot = this.arena.bot(16.5, 12.5, Skill.USTA, 20);
			this.bot.settings().opponent = this.player.profile.id();
			this.referee = Referee.watch(this.arena, this.bot);
		}

		int tick() {
			return this.arena.server().getTickCount();
		}

		/** Bot şu andan sonra en az beş kez tıklayınca devam eder. */
		void untilAttacked(String when, Runnable then) {
			int from = this.tick();
			this.arena.until(SOON, () -> when + " bot saldırmadı, " + FightTests.report("bot", this.bot), () -> this.referee.since(from) >= 5, then);
		}

		/** Bot verilen süre boyunca hiçbir şeye tıklamamalı (ilk tick geçiş payı). */
		void idleFor(int ticks, String when, Runnable then) {
			int from = this.tick() + 1;
			this.arena.after(ticks, () -> {
				this.arena.check(this.referee.since(from) == 0, when + " bot " + this.referee.since(from) + " kez tıkladı");
				this.arena.check(this.bot.isAlive(), when + " bot öldü");
				then.run();
			});
		}
	}

	/** Ölüm ekranındayken beklemeli, her yeniden doğuşta dövüşü sürdürmeli. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 1600)
	public void fightsOnAfterPlayerRespawns(GameTestHelper helper) {
		Fight fight = new Fight(helper, false);
		fight.player.respawnDelay = -1;
		this.dieAndReturn(fight, 1);
	}

	private void dieAndReturn(Fight fight, int life) {
		fight.arena.until(400, () -> life + ". hayatında oyuncu ölmedi, can " + fight.player.life() + ", " + FightTests.report("bot", fight.bot),
			() -> fight.player.deaths == life, () -> fight.idleFor(40, "oyuncu ölüm ekranındayken", () -> {
				if (life == 3) {
					fight.arena.succeed();
					return;
				}
				fight.player.respawn();
				fight.arena.check(fight.player.player().isAlive(), "sahte oyuncu dirilmedi");
				this.dieAndReturn(fight, life + 1);
			}));
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = 1000)
	public void waitsWhilePlayerIsOffline(GameTestHelper helper) {
		Fight fight = new Fight(helper, true);
		fight.untilAttacked("oyuncu girince", () -> {
			fight.player.quit();
			fight.idleFor(100, "oyuncu sunucuda yokken", () -> {
				fight.player.rejoin();
				fight.arena.check(fight.player.player().gameMode.getGameModeForPlayer() == GameType.SURVIVAL, "sahte oyuncu hayatta kalma kipinde dönmeli");
				fight.untilAttacked("oyuncu geri dönünce", fight.arena::succeed);
			});
		});
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = 1400)
	public void ignoresCreativeAndSpectator(GameTestHelper helper) {
		Fight fight = new Fight(helper, true);
		fight.untilAttacked("başta", () -> {
			fight.player.player().setGameMode(GameType.CREATIVE);
			fight.idleFor(100, "oyuncu yaratıcı kipteyken", () -> {
				fight.player.player().setGameMode(GameType.SURVIVAL);
				fight.untilAttacked("yaratıcıdan çıkınca", () -> {
					fight.player.player().setGameMode(GameType.SPECTATOR);
					fight.idleFor(100, "oyuncu izleyiciyken", () -> {
						fight.player.player().setGameMode(GameType.SURVIVAL);
						fight.untilAttacked("izleyiciden çıkınca", fight.arena::succeed);
					});
				});
			});
		});
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = 1200)
	public void waitsWhilePlayerIsInAnotherDimension(GameTestHelper helper) {
		Fight fight = new Fight(helper, true);
		ServerLevel overworld = helper.getLevel();
		ServerLevel nether = fight.arena.server().getLevel(Level.NETHER);
		BlockPos away = new BlockPos(1000, 200, 1000);
		nether.setBlockAndUpdate(away.below(), Blocks.OBSIDIAN.defaultBlockState());
		fight.untilAttacked("başta", () -> {
			Vec3 before = fight.player.player().position();
			fight.player.teleport(nether, Vec3.atBottomCenterOf(away));
			fight.arena.check(fight.player.player().level() == nether, "sahte oyuncu Nether'a geçmedi");
			fight.idleFor(100, "oyuncu Nether'dayken", () -> {
				fight.player.teleport(overworld, before);
				fight.untilAttacked("oyuncu Nether'dan dönünce", fight.arena::succeed);
			});
		});
	}

	/** Uzakta doğan oyuncu geri gelince dövüş sürmeli. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 1200)
	public void waitsWhilePlayerIsFarAway(GameTestHelper helper) {
		Fight fight = new Fight(helper, true);
		fight.untilAttacked("başta", () -> {
			Vec3 before = fight.player.player().position();
			fight.player.anchored = true;
			fight.player.teleport(helper.getLevel(), before.add(0.0, 100.0, 0.0));
			fight.idleFor(100, "oyuncu 100 blok uzaktayken", () -> {
				fight.player.anchored = false;
				fight.player.teleport(helper.getLevel(), before);
				fight.untilAttacked("oyuncu geri gelince", fight.arena::succeed);
			});
		});
	}

	/** Seyirci tam arada durduğunda bile bot yalnız rakibine vurmalı. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 700)
	public void neverHitsBystander(GameTestHelper helper) {
		Fight fight = new Fight(helper, true);
		MockPlayer bystander = fight.arena.player(16.5, 18.5);
		bystander.anchored = true;
		fight.arena.after(400, () -> {
			long wrong = fight.referee.clicks.stream().filter(c -> c.target() == bystander.player()).count();
			fight.arena.check(wrong == 0, "bot seyirciye " + wrong + " kez vurdu");
			fight.arena.check(fight.referee.clicks.size() > 10, "bot dövüşmedi: " + fight.referee.summary());
			fight.arena.succeed();
		});
	}

	/** Eğilen ve kayıkta oturan oyuncu da hata çıkarmadan hedef olmalı. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 1000)
	public void fightsSneakingAndRidingPlayer(GameTestHelper helper) {
		Fight fight = new Fight(helper, true);
		fight.player.player().setShiftKeyDown(true);
		fight.untilAttacked("oyuncu eğilirken", () -> {
			fight.player.player().setShiftKeyDown(false);
			var boat = helper.spawn(EntityType.OAK_BOAT, new Vec3(16.5, 1.0, 20.5));
			fight.arena.check(fight.player.player().startRiding(boat), "sahte oyuncu kayığa binemedi");
			fight.untilAttacked("oyuncu kayıktayken", fight.arena::succeed);
		});
	}

	/** Oyuncunun yere düşen eşyasını bot toplamamalı: bot ölünce ya da silinince eşya da yok oluyor. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 100)
	public void leavesDroppedItemsAlone(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		BotPlayer bot = arena.dummy(16.5, 16.5, 10);
		arena.after(10, () -> {
			ItemEntity drop = new ItemEntity(helper.getLevel(), bot.getX(), bot.getY(), bot.getZ(), new ItemStack(Items.DIAMOND, 5));
			helper.getLevel().addFreshEntity(drop);
			arena.after(40, () -> {
				int stolen = CommandTests.count(bot, Items.DIAMOND);
				BotManager.remove(bot.getGameProfile().name());
				int left = helper.getLevel().getEntitiesOfClass(ItemEntity.class, bot.getBoundingBox().inflate(8.0)).stream()
					.map(ItemEntity::getItem).filter(i -> i.is(Items.DIAMOND)).mapToInt(ItemStack::getCount).sum();
				arena.check(left == 5, "bot yerdeki 5 elmastan " + stolen + " tanesini topladı, bot silinince yerde " + left + " elmas kaldı");
				arena.succeed();
			});
		});
	}

	/** Botla ilgili her paket gerçek bağlantıda da yazılıp okunabilmeli; yoksa oyuncu sunucudan düşer. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 700)
	public void packetsSurviveRealConnection(GameTestHelper helper) {
		Fight fight = new Fight(helper, true);
		String name = fight.bot.getGameProfile().name();
		fight.bot.settings().respawnTicks = 60;
		fight.player.checkCodec = true;
		fight.arena.after(300, () -> {
			fight.arena.console("kill " + name);
			fight.arena.after(200, () -> {
				fight.arena.check(BotManager.get(name) != fight.bot, "bot geri gelmedi");
				BotManager.remove(name);
				fight.arena.after(5, () -> {
					fight.arena.note(fight.player.packets.values().stream().mapToInt(Integer::intValue).sum() + " paket: " + fight.player.packets);
					fight.arena.check(fight.player.packets.containsKey("add_entity") && fight.player.packets.containsKey("player_info_update"), "test boşuna: oyuncu botu görmedi");
					fight.arena.check(fight.player.badPackets.isEmpty(), "bozuk paketler: " + fight.player.badPackets.stream().distinct().limit(5).toList());
					fight.arena.check(fight.player.kicked == null, "oyuncu atıldı: " + fight.player.kicked);
					fight.arena.succeed();
				});
			});
		});
	}
}
