package proje.crystalbot.bot;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Tüm botların kaydı: doğurma, silme, ölünce geri getirme. */
public final class BotManager {
	private static final Logger LOG = LoggerFactory.getLogger("crystalbot");
	private static final int CORPSE_TICKS = 20;
	private static final Map<String, Entry> BOTS = new LinkedHashMap<>();

	private static final class Entry {
		final BotSettings settings;
		final ResourceKey<Level> dimension;
		BotPlayer bot;
		int deadTicks = -1;

		Entry(BotPlayer bot, BotSettings settings) {
			this.bot = bot;
			this.settings = settings;
			this.dimension = bot.level().dimension();
		}
	}

	private BotManager() {
	}

	public static void init() {
		ServerTickEvents.END_SERVER_TICK.register(BotManager::tick);
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> removeAll());
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> BOTS.clear());
	}

	/** İsim kullanımdaysa null döner. */
	public static @Nullable BotPlayer spawn(ServerLevel level, String name, Vec3 pos, float yaw, BotSettings settings) {
		if (BOTS.containsKey(name) || level.getServer().getPlayerList().getPlayerByName(name) != null) {
			return null;
		}
		settings.home = pos;
		settings.homeYaw = yaw;
		BotPlayer bot = BotPlayer.join(level, name, pos, yaw, settings);
		Kit.equip(bot, settings.totems);
		BOTS.put(name, new Entry(bot, settings));
		return bot;
	}

	public static String freeName(MinecraftServer server) {
		String base = "CrystalBot";
		String name = base;
		for (int i = 2; BOTS.containsKey(name) || server.getPlayerList().getPlayerByName(name) != null; i++) {
			name = base + i;
		}
		return name;
	}

	public static @Nullable BotPlayer get(String name) {
		Entry entry = BOTS.get(name);
		return entry == null ? null : entry.bot;
	}

	public static Collection<String> names() {
		return List.copyOf(BOTS.keySet());
	}

	public static List<BotPlayer> bots() {
		List<BotPlayer> list = new ArrayList<>();
		for (Entry entry : BOTS.values()) {
			list.add(entry.bot);
		}
		return list;
	}

	public static boolean remove(String name) {
		Entry entry = BOTS.remove(name);
		if (entry == null) {
			return false;
		}
		disconnect(entry.bot, "Bot kaldırıldı");
		return true;
	}

	public static int removeAll() {
		List<Entry> entries = new ArrayList<>(BOTS.values());
		BOTS.clear();
		entries.forEach(entry -> disconnect(entry.bot, "Bot kaldırıldı"));
		return entries.size();
	}

	static void onDeath(BotPlayer bot) {
		Entry entry = BOTS.get(bot.getGameProfile().name());
		if (entry != null && entry.bot == bot) {
			entry.deadTicks = 0;
		}
	}

	private static void disconnect(BotPlayer bot, String reason) {
		bot.connection.disconnect(Component.literal(reason));
		deleteFiles(bot);
	}

	/** Oyuncu listesi her çıkanın dosyalarını yazar; botunkiler dünyada birikmesin. */
	private static void deleteFiles(BotPlayer bot) {
		MinecraftServer server = bot.level().getServer();
		String id = bot.getStringUUID();
		try {
			Files.deleteIfExists(server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(id + ".dat"));
			Files.deleteIfExists(server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(id + ".dat_old"));
			Files.deleteIfExists(server.getWorldPath(LevelResource.PLAYER_STATS_DIR).resolve(id + ".json"));
			Files.deleteIfExists(server.getWorldPath(LevelResource.PLAYER_ADVANCEMENTS_DIR).resolve(id + ".json"));
		} catch (IOException e) {
			LOG.warn("Botun dosyaları silinemedi", e);
		}
	}

	private static void tick(MinecraftServer server) {
		for (Map.Entry<String, Entry> e : List.copyOf(BOTS.entrySet())) {
			String name = e.getKey();
			Entry entry = e.getValue();
			if (entry.deadTicks <= CORPSE_TICKS && server.getPlayerList().getPlayer(entry.bot.getUUID()) != entry.bot) {
				// /kick veya başka bir mod botu atmış
				BOTS.remove(name);
				deleteFiles(entry.bot);
				continue;
			}
			if (entry.deadTicks < 0) {
				continue;
			}
			entry.deadTicks++;
			if (entry.deadTicks == CORPSE_TICKS + 1) {
				disconnect(entry.bot, "Öldü");
			}
			if (entry.deadTicks > CORPSE_TICKS) {
				if (entry.settings.respawnTicks < 0) {
					BOTS.remove(name);
				} else if (entry.deadTicks >= Math.max(entry.settings.respawnTicks, CORPSE_TICKS + 1)) {
					respawn(server, name, entry);
				}
			}
		}
	}

	private static void respawn(MinecraftServer server, String name, Entry entry) {
		ServerLevel level = server.getLevel(entry.dimension);
		if (level == null || server.getPlayerList().getPlayerByName(name) != null) {
			BOTS.remove(name);
			return;
		}
		entry.bot = BotPlayer.join(level, name, Spot.near(level, entry.settings.home), entry.settings.homeYaw, entry.settings);
		entry.deadTicks = -1;
		Kit.equip(entry.bot, entry.settings.totems);
	}
}
