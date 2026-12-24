package proje.crystalbot.test;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import proje.crystalbot.ai.Skill;
import proje.crystalbot.bot.BotManager;
import proje.crystalbot.bot.BotPlayer;
import proje.crystalbot.bot.BotSettings;

/** Test alanı: 33x33 zemin, kenarları bariyer. Koordinatlar yapıya göredir. */
final class Arena {
	static final String STRUCTURE = "crystalbot-test:arena";
	static final int SIZE = 33;
	private static int nextId;

	final GameTestHelper helper;

	Arena(GameTestHelper helper, Block floor) {
		this.helper = helper;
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

	BotPlayer bot(double x, double z, Skill skill, int totems) {
		BotSettings settings = new BotSettings();
		settings.skill = skill;
		settings.totems = totems;
		settings.respawnTicks = -1;
		String name = "T" + ++nextId;
		BotPlayer bot = BotManager.spawn(this.helper.getLevel(), name, this.at(x, 1.0, z), 0.0F, settings);
		if (bot == null) {
			throw this.helper.assertionException(Component.literal("bot doğmadı: " + name));
		}
		// Her test sonunda botlar silinsin; başarısız testte de.
		this.helper.runBeforeTestEnd(() -> BotManager.remove(name));
		return bot;
	}

	/** Kımıldamayan, saldırmayan hedef. */
	BotPlayer dummy(double x, double z, int totems) {
		BotPlayer bot = this.bot(x, z, Skill.USTA, totems);
		bot.settings().paused = true;
		return bot;
	}

	static void duel(BotPlayer a, BotPlayer b) {
		a.settings().opponent = b.getUUID();
		b.settings().opponent = a.getUUID();
	}

	Vec3 at(double x, double y, double z) {
		return this.helper.absoluteVec(new Vec3(x, y, z));
	}

	BlockPos block(int x, int y, int z) {
		return this.helper.absolutePos(new BlockPos(x, y, z));
	}

	void check(boolean ok, String message) {
		this.helper.assertTrue(ok, Component.literal(message));
	}
}
