package proje.crystalbot.test;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import proje.crystalbot.ai.Skill;
import proje.crystalbot.bot.BotPlayer;
import proje.crystalbot.bot.Kit;

/** Bot gerçek bir istemcinin yapamayacağı hiçbir şeyi yapmamalı. Denetimi {@link Referee} yapar. */
public final class FairnessTests {
	/** Direkli, yarım duvarlı alanda her seviye için bir dövüş; tek bir ihlal bile testi düşürür. */
	private void cleanFight(GameTestHelper helper, Skill skill) {
		Arena arena = new Arena(helper, Blocks.STONE);
		for (int[] pillar : new int[][] {{13, 14}, {16, 16}, {19, 14}, {14, 19}, {18, 20}}) {
			arena.fill(pillar[0], 1, pillar[1], pillar[0], 3, pillar[1], Blocks.OBSIDIAN);
		}
		arena.fill(20, 1, 17, 22, 1, 17, Blocks.OBSIDIAN);
		MockPlayer player = arena.player(16.5, 18.5);
		Kit.equip(player.player(), 24);
		BotPlayer bot = arena.bot(16.5, 10.5, skill, 24);
		bot.settings().opponent = player.profile.id();
		Referee referee = Referee.watch(arena, bot);
		// beş ihlal yeter, sonuna kadar beklemeye gerek yok
		arena.eachTick(() -> arena.check(referee.faults.size() < 5, skill.id + ": " + referee.summary()));
		arena.after(600, () -> {
			arena.note(skill.id + " " + kinds(referee.faults) + " " + referee.summary());
			arena.check(referee.clicks.size() >= 10, skill.id + " bot dövüşmedi: " + referee.summary());
			arena.check(referee.faults.isEmpty(), skill.id + ": " + referee.summary());
			arena.succeed();
		});
	}

	/** İhlalleri türüne göre sayar. */
	private static Map<String, Integer> kinds(List<String> faults) {
		Map<String, Integer> kinds = new TreeMap<>();
		for (String fault : faults) {
			String text = fault.substring(fault.indexOf(']') + 2);
			kinds.merge(text.substring(0, Math.min(text.length(), 38)), 1, Integer::sum);
		}
		return kinds;
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = 700)
	public void beginnerClicksLikeRealClient(GameTestHelper helper) {
		this.cleanFight(helper, Skill.KOLAY);
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = 700)
	public void mediumClicksLikeRealClient(GameTestHelper helper) {
		this.cleanFight(helper, Skill.ORTA);
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = 700)
	public void hardClicksLikeRealClient(GameTestHelper helper) {
		this.cleanFight(helper, Skill.ZOR);
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = 700)
	public void masterClicksLikeRealClient(GameTestHelper helper) {
		this.cleanFight(helper, Skill.USTA);
	}

	/** Kapalı hücredeki oyuncuya ve crystal'ine dışarıdan dokunulamaz. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 400)
	public void neverReachesThroughWalls(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.OBSIDIAN);
		// duvarı bir blok kalın, içi 3x3x3 hücre: bot duvarın dibine gelince oyuncu 3 blok menzilinde kalır
		arena.fill(14, 1, 14, 18, 4, 18, Blocks.OBSIDIAN);
		arena.fill(15, 1, 15, 17, 3, 17, Blocks.AIR);
		MockPlayer player = arena.player(16.5, 15.5);
		player.anchored = true;
		Kit.equip(player.player(), 10);
		BlockPos spot = arena.block(15, 1, 15);
		EndCrystal crystal = EntityType.END_CRYSTAL.create(helper.getLevel(), EntitySpawnReason.COMMAND);
		crystal.setPos(Vec3.atBottomCenterOf(spot));
		helper.getLevel().addFreshEntity(crystal);
		BotPlayer bot = arena.bot(16.5, 11.5, Skill.USTA, 10);
		bot.settings().opponent = player.profile.id();
		Referee referee = Referee.watch(arena, bot);
		Referee victim = Referee.watch(arena, player);
		double[] closest = {99.0};
		arena.eachTick(() -> closest[0] = Math.min(closest[0], Math.sqrt(player.player().getBoundingBox().distanceToSqr(bot.getEyePosition()))));
		arena.after(300, () -> {
			arena.note(String.format(Locale.ROOT, "göz-gövde en yakın %.2f, ", closest[0]) + referee.summary() + " oyuncunun hasarı " + victim.hurtBy);
			arena.check(closest[0] < 3.0, "test boşuna: bot oyuncuya menzil kadar yaklaşmadı (" + closest[0] + ")");
			// crystal'in kaybolması suç değil: vanilla'da dışarıdaki her patlama duvarın ardındakini de siler
			long wrong = referee.clicks.stream().filter(c -> c.target() == crystal || c.target() == player.player()).count();
			arena.check(wrong == 0, "bot duvarın arkasındaki hedefe " + wrong + " kez vurdu");
			arena.succeed();
		});
	}

	/** Arkasındaki rakibe, seviyesinin dönüş hızından çabuk dönmemeli. */
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 200)
	public void turnsNoFasterThanItsSkill(GameTestHelper helper) {
		Arena arena = new Arena(helper, Blocks.STONE);
		List<String> tooFast = new ArrayList<>();
		int[] running = {0};
		for (double distance : new double[] {6.0, 14.0}) {
			for (Skill skill : new Skill[] {Skill.KOLAY, Skill.ORTA}) {
				double x = 4.0 + running[0] * 7.0;
				BotPlayer foe = arena.dummy(x, 24.5, 10);
				BotPlayer bot = arena.bot(x, 24.5 - distance, skill, 10);
				bot.settings().paused = true;
				running[0]++;
				arena.after(20, () -> {
					// tam arkasını dönmüş başlasın
					bot.setYRot(180.0F);
					bot.settings().opponent = foe.getUUID();
					bot.settings().paused = false;
					int from = arena.now();
					int least = Mth.ceil((180.0F - skill.turnSpeed - 4.0F * skill.aimError) / skill.turnSpeed);
					arena.until(100, () -> skill.id + " bot rakibine hiç dönmedi", () -> Math.abs(Mth.wrapDegrees(bot.getYRot())) < skill.turnSpeed, () -> {
						int ticks = arena.now() - from;
						arena.note(skill.id + " " + distance + " blokta " + ticks + " tick'te döndü, en az " + least + " olmalı");
						if (ticks < least) {
							tooFast.add(skill.id + " bot " + distance + " blok uzaktaki rakibine " + ticks + " tick'te döndü, en az " + least + " tick sürmeli");
						}
						bot.settings().paused = true;
						if (--running[0] == 0) {
							arena.check(tooFast.isEmpty(), "dönüş hızı aşıldı: " + tooFast);
							arena.succeed();
						}
					});
				});
			}
		}
	}
}
