package proje.crystalbot.test;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import proje.crystalbot.ai.Skill;
import proje.crystalbot.bot.BotPlayer;

/** Botun gerçekten dövüşebildiğini doğrular. */
public final class FightTests {
	@GameTest(structure = Arena.STRUCTURE, maxTicks = 600)
	public void masterKillsDummyOnStone(GameTestHelper helper) {
		this.killsDummy(helper, Blocks.STONE, Skill.USTA);
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = 600)
	public void masterKillsDummyOnObsidian(GameTestHelper helper) {
		this.killsDummy(helper, Blocks.OBSIDIAN, Skill.USTA);
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = 2400)
	public void beginnerKillsDummyOnStone(GameTestHelper helper) {
		this.killsDummy(helper, Blocks.STONE, Skill.KOLAY);
	}

	private void killsDummy(GameTestHelper helper, Block floor, Skill skill) {
		Arena arena = new Arena(helper, floor);
		BotPlayer dummy = arena.dummy(16.5, 22.5, 1);
		BotPlayer bot = arena.bot(16.5, 10.5, skill, 10);
		bot.settings().opponent = dummy.getUUID();
		helper.succeedWhen(() -> {
			arena.check(bot.isAlive(), "bot kendini öldürdü");
			arena.check(!dummy.isAlive(), report("hedef hâlâ hayatta", bot));
		});
	}

	static String report(String title, BotPlayer bot) {
		var b = bot.brain();
		return title + " [crystal koyma=" + b.crystalsPlaced + " patlatma=" + b.crystalsBroken + " anchor=" + b.anchorsBlown
			+ " kılıç=" + b.meleeHits + " elma=" + b.applesEaten + " can=" + bot.getHealth()
			+ String.format(java.util.Locale.ROOT, " düşünme=%.2f ms]", b.averageMillis());
	}
}
