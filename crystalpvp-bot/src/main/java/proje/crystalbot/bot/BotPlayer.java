package proje.crystalbot.bot;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import proje.crystalbot.ai.Brain;

/**
 * Sunucuda yaşayan sahte oyuncu. Vanilla {@link ServerPlayer} olduğu için totem, zırh, savrulma, hasar bekleme
 * süresi, envanter ve tüm istemcilerdeki görünüm kendiliğinden doğru çalışır.
 */
public final class BotPlayer extends ServerPlayer {
	private final BotSettings settings;
	private final Brain brain;

	private BotPlayer(MinecraftServer server, ServerLevel level, GameProfile profile, BotSettings settings) {
		super(server, level, profile, ClientInformation.createDefault());
		this.settings = settings;
		this.brain = new Brain(this);
	}

	/** Botu dünyaya sokar; kit verilmez, bkz. {@link Kit}. */
	static BotPlayer join(ServerLevel level, String name, Vec3 pos, float yaw, BotSettings settings) {
		MinecraftServer server = level.getServer();
		GameProfile profile = new GameProfile(UUIDUtil.createOfflinePlayerUUID(name), name);
		BotPlayer bot = new BotPlayer(server, level, profile, settings);
		bot.snapTo(pos.x, pos.y, pos.z, yaw, 0.0F);
		server.getPlayerList().placeNewPlayer(new BotConnection(), bot, CommonListenerCookie.createInitial(profile, false));
		bot.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
		bot.connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
		bot.getAdvancements().stopListening();
		return bot;
	}

	public BotSettings settings() {
		return this.settings;
	}

	public Brain brain() {
		return this.brain;
	}

	@Override
	public void tick() {
		super.tick();
		if (this.isRemoved()) {
			return;
		}
		if (this.tickCount % 10 == 0) {
			this.connection.resetPosition();
			this.level().getChunkSource().move(this);
		}
		if (this.isAlive()) {
			this.brain.tick();
		}
		Vec3 before = this.position();
		this.doTick();
		Vec3 moved = this.position().subtract(before);
		this.setKnownMovement(moved);
		this.checkMovementStatistics(moved.x, moved.y, moved.z);
		this.resetLastActionTime();
	}

	/** Hareketi istemci değil sunucu hesaplar. */
	@Override
	public boolean isClientAuthoritative() {
		return false;
	}

	/**
	 * Vanilla, vurulan oyuncunun hızını istemciye yollayıp sunucuda geri alır; istemcisi olmayan botta bu savrulmayı
	 * silerdi. İşaret hiç konmayınca hız botta kalır.
	 */
	@Override
	protected void markHurt() {
	}

	@Override
	public void die(DamageSource source) {
		this.getInventory().clearContent();
		super.die(source);
		BotManager.onDeath(this);
	}

	@Override
	public boolean allowsListing() {
		return true;
	}
}
