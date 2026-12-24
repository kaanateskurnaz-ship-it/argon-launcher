package proje.crystalbot.test;

import java.util.Locale;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import proje.crystalbot.ai.Explosions;
import proje.crystalbot.ai.Skill;
import proje.crystalbot.bot.BotManager;
import proje.crystalbot.bot.BotPlayer;

/** Sahte oyuncunun gerçek oyuncu gibi davrandığını doğrular. */
public final class CoreTests {
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 60)
	public void joinsAndLeaves(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		BotPlayer bot = arena.dummy(16, 16, 5);
		ServerLevel level = helper.getLevel();
		helper.runAfterDelay(20, () -> {
			arena.check(bot.isAlive() && bot.onGround(), "bot ayakta olmalı");
			arena.check(level.getServer().getPlayerList().getPlayer(bot.getUUID()) == bot, "oyuncu listesinde olmalı");
			arena.check(bot.getOffhandItem().is(Items.TOTEM_OF_UNDYING), "sol elde totem olmalı");
			arena.check(bot.getArmorValue() == 20, "tam netherite zırh olmalı");
			arena.check(BotManager.remove(bot.getGameProfile().name()), "silinebilmeli");
			arena.check(level.getServer().getPlayerList().getPlayer(bot.getUUID()) == null, "listeden çıkmalı");
			arena.check(level.getEntity(bot.getUUID()) == null, "dünyadan çıkmalı");
			helper.succeed();
		});
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = 60)
	public void swordHitKnocksBotBack(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		BotPlayer victim = arena.dummy(16, 18, 5);
		BotPlayer attacker = arena.dummy(16, 16, 5);
		helper.runAfterDelay(20, () -> {
			Vec3 before = victim.position();
			attacker.setYRot(0.0F);
			attacker.setSprinting(true);
			attacker.attack(victim);
			helper.runAfterDelay(12, () -> {
				double pushed = victim.position().subtract(before).horizontalDistance();
				arena.check(pushed > 1.0, "savrulma çok az: " + pushed);
				helper.succeed();
			});
		});
	}

	/** Hesaplanan patlama hasarı ile oyunun gerçekten verdiği hasar aynı olmalı. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 400)
	public void damageModelMatchesGame(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.OBSIDIAN);
		BotPlayer victim = arena.dummy(16.5, 16.5, 1);
		int[][] spots = {{17, 16}, {18, 17}, {19, 16}, {16, 20}, {13, 13}, {21, 16}};
		// ikinci turda arada siper var: kısmi görüş
		for (int i = 0; i < spots.length * 2; i++) {
			int[] spot = spots[i % spots.length];
			boolean cover = i >= spots.length;
			helper.runAfterDelay(20 + i * 30L, () -> {
				ServerLevel level = helper.getLevel();
				victim.setHealth(20.0F);
				victim.setAbsorptionAmount(200.0F);
				victim.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_ABSORPTION).setBaseValue(400.0);
				victim.setAbsorptionAmount(200.0F);
				victim.teleportTo(arena.at(16.5, 1, 16.5).x, arena.at(16.5, 1, 16.5).y, arena.at(16.5, 1, 16.5).z);
				victim.setDeltaMovement(Vec3.ZERO);
				victim.invulnerableTime = 0;
				if (cover) {
					helper.setBlock(17, 1, 17, Blocks.OBSIDIAN);
					helper.setBlock(17, 1, 15, Blocks.OBSIDIAN);
				}
				BlockPos pos = arena.block(spot[0], 1, spot[1]);
				Vec3 center = Vec3.atBottomCenterOf(pos);
				EndCrystal crystal = new EndCrystal(level, center.x, center.y, center.z);
				level.addFreshEntity(crystal);
				DamageSource source = level.damageSources().explosion(crystal, victim);
				float seen = Explosions.exposure(level, center, victim.getBoundingBox(), victim);
				float expected = new Explosions.Victim(victim, source).loss(Explosions.raw(center, Explosions.CRYSTAL, victim.position(), seen), true);
				float before = victim.getHealth() + victim.getAbsorptionAmount();
				crystal.hurtServer(level, level.damageSources().playerAttack(victim), 1.0F);
				float actual = before - victim.getHealth() - victim.getAbsorptionAmount();
				arena.check(
					Math.abs(expected - actual) < 0.05F,
					String.format(Locale.ROOT, "nokta %d,%d siper=%s beklenen=%.3f gerçek=%.3f görüş=%.2f", spot[0], spot[1], cover, expected, actual, seen)
				);
			});
		}
		helper.runAfterDelay(20 + spots.length * 60L, helper::succeed);
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = 100)
	public void totemPopsAndIsReplaced(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		BotPlayer bot = arena.dummy(16, 16, 3);
		helper.runAfterDelay(10, () -> {
			bot.hurtServer(helper.getLevel(), helper.getLevel().damageSources().generic(), 1000.0F);
			arena.check(bot.isAlive(), "totem ölümden kurtarmalı");
			arena.check(bot.getOffhandItem().isEmpty(), "totem harcanmalı");
			helper.runAfterDelay(Skill.USTA.totemDelay + 2, () -> {
				arena.check(bot.getOffhandItem().is(Items.TOTEM_OF_UNDYING), "yeni totem takılmalı");
				helper.succeed();
			});
		});
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = 200)
	public void respawnsAfterDeath(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		BotPlayer bot = arena.dummy(16, 16, 0);
		bot.settings().respawnTicks = 40;
		String name = bot.getGameProfile().name();
		helper.runAfterDelay(10, () -> {
			bot.hurtServer(helper.getLevel(), helper.getLevel().damageSources().generic(), 1000.0F);
			arena.check(!bot.isAlive(), "totemsiz bot ölmeli");
			helper.runAfterDelay(60, () -> {
				BotPlayer again = BotManager.get(name);
				arena.check(again != null && again != bot && again.isAlive(), "bot geri gelmeli");
				arena.check(again.getHealth() == 20.0F && again.getArmorValue() == 20, "tam can ve kitle gelmeli");
				arena.check(helper.getLevel().getServer().getPlayerList().getPlayer(again.getUUID()) == again, "listede yeni bot olmalı");
				helper.succeed();
			});
		});
	}
}
