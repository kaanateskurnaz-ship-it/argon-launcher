package proje.crystalbot.test;

import java.util.Locale;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import proje.crystalbot.ai.Skill;
import proje.crystalbot.bot.BotPlayer;

/**
 * Ölçüm düelloları: geçip kalmaz, "LAB" satırı yazar. {@code ./test.sh lab usta orta stone} ile sekiz düello aynı anda
 * oynanır; normal test koşusunda hemen biter.
 */
public final class Lab {
	private static final Logger LOG = LoggerFactory.getLogger("LAB");
	private static final String MATCH = System.getProperty("crystalbot.lab", "");
	private static final int MAX = 3600;
	private static final int ARENAS = 8;
	private static final int TOTEMS = 6;

	private static int done;
	private static int winsA;
	private static int winsB;
	private static int draws;
	private static long ticks;

	private void duel(GameTestHelper helper) {
		if (MATCH.isEmpty()) {
			helper.succeed();
			return;
		}
		String[] match = MATCH.split(",");
		Skill a = Skill.byId(match[0]);
		Skill b = Skill.byId(match[1]);
		Block floor = BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(match[2]));
		Arena arena = new Arena(helper, floor);
		BotPlayer x = arena.bot(16.5, 11.5, a, TOTEMS);
		BotPlayer y = arena.bot(16.5, 21.5, b, TOTEMS);
		Arena.duel(x, y);
		boolean[] over = {false};
		helper.onEachTick(() -> {
			boolean timeout = helper.getTick() >= MAX - 40;
			if (over[0] || x.isAlive() && y.isAlive() && !timeout) {
				return;
			}
			over[0] = true;
			done++;
			ticks += helper.getTick();
			if (timeout || !x.isAlive() && !y.isAlive()) {
				draws++;
			} else if (x.isAlive()) {
				winsA++;
			} else {
				winsB++;
			}
			LOG.info("LAB t={} | {} | {}", helper.getTick(), FightTests.report("A " + a.id, x), FightTests.report("B " + b.id, y));
			if (done == ARENAS) {
				LOG.info("LAB SONUÇ {}", String.format(Locale.ROOT, "%s: A %d - B %d, berabere %d, ort. süre %.0f sn",
					MATCH, winsA, winsB, draws, ticks / 20.0 / ARENAS));
			}
			helper.succeed();
		});
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = MAX)
	public void duel1(GameTestHelper h) {
		this.duel(h);
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = MAX)
	public void duel2(GameTestHelper h) {
		this.duel(h);
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = MAX)
	public void duel3(GameTestHelper h) {
		this.duel(h);
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = MAX)
	public void duel4(GameTestHelper h) {
		this.duel(h);
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = MAX)
	public void duel5(GameTestHelper h) {
		this.duel(h);
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = MAX)
	public void duel6(GameTestHelper h) {
		this.duel(h);
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = MAX)
	public void duel7(GameTestHelper h) {
		this.duel(h);
	}

	@GameTest(structure = Arena.STRUCTURE, maxTicks = MAX)
	public void duel8(GameTestHelper h) {
		this.duel(h);
	}
}
