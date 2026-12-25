package proje.crystalbot.test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import proje.crystalbot.bot.BotManager;
import proje.crystalbot.bot.BotPlayer;

/**
 * Sıradan (testsiz) sunucuyu iki kez açar: {@code ./test.sh yeniden}. İlkinde botlar dövüşürken sunucu kapatılır,
 * ikincisinde bot izi aranır. {@code -Dcrystalbot.yeniden} verilmedikçe hiçbir şey yapmaz.
 */
public final class RestartCheck implements ModInitializer {
	private static final Logger LOG = LoggerFactory.getLogger("YENIDEN");
	private static final String STEP = System.getProperty("crystalbot.yeniden", "");

	private int tick;
	private MockPlayer player;
	private BotPlayer dying;

	@Override
	public void onInitialize() {
		if (STEP.isEmpty()) {
			return;
		}
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			this.tick++;
			try {
				if (STEP.equals("1")) {
					this.beforeStop(server);
				} else {
					this.afterStart(server);
				}
			} catch (Exception e) {
				LOG.error("YENIDEN KALDI", e);
				server.halt(false);
			}
		});
	}

	private MockPlayer joinAtSpawn(MinecraftServer server) {
		ServerLevel level = server.overworld();
		BlockPos at = level.getRespawnData().pos();
		// parça yüklenmeden sorulan yükseklik dünyanın dibini veriyor
		level.getChunkAt(at);
		BlockPos spawn = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, at);
		return MockPlayer.join(level, Vec3.atBottomCenterOf(spawn), 0.0F).op();
	}

	private void beforeStop(MinecraftServer server) {
		switch (this.tick) {
			case 20 -> {
				this.player = this.joinAtSpawn(server);
				LOG.info("YENIDEN 1 kit: {}", this.player.command("cbot kit"));
				LOG.info("YENIDEN 1 çağırma: {}", this.player.command("cbot baslat usta"));
				LOG.info("YENIDEN 1 ikinci: {}", this.player.command("cbot baslat zor"));
			}
			// gerçek /kick: test sunucusunda bu komut reddedildiği için burada
			case 300 -> LOG.info("YENIDEN 1 üçüncü: {}", this.player.command("cbot baslat kolay"));
			case 310 -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "kick CrystalBot3");
			case 420 -> {
				boolean gone = BotManager.get("CrystalBot3") == null && server.getPlayerList().getPlayerByName("CrystalBot3") == null;
				LOG.info("YENIDEN {} /kick CrystalBot3 sonrası bot {}", gone ? "1" : "KALDI", gone ? "gitti" : "hâlâ duruyor");
				for (BotPlayer bot : BotManager.bots()) {
					LOG.info("YENIDEN 1 doğma noktasında 20 saniye, koruma altında mı {}: {}", server.isUnderSpawnProtection(bot.level(), bot.blockPosition(), bot),
						FightTests.report(bot.getGameProfile().name(), bot));
				}
				LOG.info("YENIDEN 1 oyuncu y={}, ölümü {}, can {}", this.player.player().getY(), this.player.deaths, this.player.life());
				this.dying = BotManager.bots().getLast();
				server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "kill " + this.dying.getGameProfile().name());
			}
			// biri sağ, biri ölüyken kapanış
			case 425 -> {
				LOG.info("YENIDEN 1 kapanıyor: kayıtlı {}, ölen sağ mı {}", BotManager.names(), this.dying.isAlive());
				server.halt(false);
			}
			default -> {
			}
		}
	}

	private void afterStart(MinecraftServer server) throws IOException {
		if (this.tick == 20) {
			List<String> problems = new ArrayList<>();
			if (!BotManager.names().isEmpty() || server.getPlayerList().getPlayerCount() != 0) {
				problems.add("açılışta kayıtlı bot " + BotManager.names() + ", listede " + server.getPlayerList().getPlayerCount() + " oyuncu");
			}
			for (ServerLevel level : server.getAllLevels()) {
				for (Entity entity : level.getAllEntities()) {
					if (entity instanceof Player) {
						problems.add("dünyada oyuncu varlığı: " + entity.getPlainTextName());
					}
				}
			}
			this.player = this.joinAtSpawn(server);
			for (LevelResource dir : List.of(LevelResource.PLAYER_DATA_DIR, LevelResource.PLAYER_STATS_DIR, LevelResource.PLAYER_ADVANCEMENTS_DIR)) {
				Path folder = server.getWorldPath(dir);
				if (Files.isDirectory(folder)) {
					try (Stream<Path> files = Files.list(folder)) {
						files.map(f -> f.getFileName().toString()).filter(f -> !f.startsWith(this.player.profile.id().toString()))
							.forEach(f -> problems.add("bot dosyası " + dir.id() + "/" + f));
					}
				}
			}
			LOG.info("YENIDEN 2 oyuncunun kiti duruyor mu: {}", this.player.player().getOffhandItem());
			LOG.info("YENIDEN 2 sil: {}", this.player.command("cbot sil"));
			LOG.info("YENIDEN 2 çağırma: {}", this.player.command("cbot baslat usta"));
			problems.forEach(p -> LOG.info("YENIDEN İZ: {}", p));
			LOG.info(problems.isEmpty() ? "YENIDEN GEÇTİ: iz yok" : "YENIDEN KALDI: {} iz", problems.size());
		} else if (this.tick == 120) {
			for (BotPlayer bot : BotManager.bots()) {
				LOG.info("YENIDEN 2 yeni bot: {}", FightTests.report(bot.getGameProfile().name(), bot));
			}
			server.halt(false);
		}
	}
}
