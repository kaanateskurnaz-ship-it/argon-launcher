package proje.crystalbot.test;

import com.mojang.authlib.GameProfile;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.Connection;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.BundlePacket;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundChunkBatchFinishedPacket;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.GameProtocols;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.network.protocol.game.ServerboundChunkBatchReceivedPacket;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * İstemcisi varmış gibi davranan gerçek oyuncu: paketleri okur, ışınlanmayı onaylar, savrulur, düşer, ölünce "Yeniden
 * doğ"a basar, çıkıp geri girer.
 *
 * <p>Vanilla'nın {@code makeMockServerPlayerInLevel}'i işe yaramaz: kipi hep yaratıcı göründüğü için bot ona saldırmaz.
 */
final class MockPlayer {
	private static final List<MockPlayer> ONLINE = new ArrayList<>();
	private static int nextId;

	static {
		ServerTickEvents.START_SERVER_TICK.register(server -> List.copyOf(ONLINE).forEach(MockPlayer::tick));
	}

	final MinecraftServer server;
	final GameProfile profile;
	/** Sohbetinde gördüğü satırlar. */
	final List<String> chat = new ArrayList<>();
	/** Savrulmaz ve düşmez; hep olduğu yerde kalır. */
	boolean anchored;
	/** Her tick yürüyeceği yol (blok). */
	Vec3 walk = Vec3.ZERO;
	/** Ölünce kaç tick sonra "Yeniden doğ"a basar; -1 = basmaz. */
	int respawnDelay = 20;
	int deaths;
	/** Gelen her paketi gerçek bağlantıdaki gibi yazıp geri okur; bozuk çıkanlar {@link #badPackets}'e yazılır. */
	boolean checkCodec;
	final List<String> badPackets = new ArrayList<>();
	/** Paket türü -> kaç tane geldi (yalnız checkCodec açıkken). */
	final Map<String, Integer> packets = new TreeMap<>();
	/** Sunucunun atma sebebi; atılmadıysa null. */
	@Nullable String kicked;
	private final StreamCodec<ByteBuf, Packet<? super ClientGamePacketListener>> codec;

	private Connection connection;
	private EmbeddedChannel channel;
	private ServerGamePacketListenerImpl listener;
	private ServerLevel lastLevel;
	private Vec3 velocity = Vec3.ZERO;
	private int deadTicks;

	private MockPlayer(MinecraftServer server, String name) {
		this.server = server;
		this.profile = new GameProfile(UUIDUtil.createOfflinePlayerUUID(name), name);
		this.codec = GameProtocols.CLIENTBOUND_TEMPLATE.bind(RegistryFriendlyByteBuf.decorator(server.registryAccess())).codec();
	}

	/** Yeni bir oyuncu sokar: hayatta kalma kipinde, boş envanterle, yeniden doğma noktası burası. */
	static MockPlayer join(ServerLevel level, Vec3 at, float yaw) {
		MockPlayer mock = new MockPlayer(level.getServer(), "Oyuncu" + ++nextId);
		mock.connect(level, at, yaw);
		mock.player().setGameMode(GameType.SURVIVAL);
		mock.respawnAt(level, at);
		mock.receive();
		return mock;
	}

	/** Şu anki varlık; yeniden doğunca değişir. */
	ServerPlayer player() {
		return this.listener.player;
	}

	boolean online() {
		return ONLINE.contains(this);
	}

	String name() {
		return this.profile.name();
	}

	/** Can + emilim. */
	float life() {
		return this.player().getHealth() + this.player().getAbsorptionAmount();
	}

	void respawnAt(ServerLevel level, Vec3 at) {
		this.player().setRespawnPosition(
			new ServerPlayer.RespawnConfig(LevelData.RespawnData.of(level.dimension(), BlockPos.containing(at), this.player().getYRot(), 0.0F), true), false
		);
	}

	MockPlayer op() {
		this.server.getPlayerList().op(this.player().nameAndId(), Optional.of(LevelBasedPermissionSet.GAMEMASTER), Optional.of(false));
		return this;
	}

	/** Sohbete /komut yazar; cevap satırlarını döndürür. */
	List<String> command(String command) {
		this.receive();
		int before = this.chat.size();
		this.listener.handleChatCommand(new ServerboundChatCommandPacket(command));
		this.receive();
		return List.copyOf(this.chat.subList(before, this.chat.size()));
	}

	void teleport(ServerLevel level, Vec3 to) {
		this.player().teleportTo(level, to.x, to.y, to.z, Set.of(), this.player().getYRot(), 0.0F, true);
		this.receive();
	}

	void quit() {
		if (!this.online()) {
			return;
		}
		ONLINE.remove(this);
		this.lastLevel = this.player().level();
		this.connection.disconnect(Component.translatable("disconnect.quitting"));
		this.connection.handleDisconnection();
	}

	/** Kayıtlı yerinden ve envanteriyle geri girer. */
	void rejoin() {
		this.connect(this.lastLevel, null, 0.0F);
	}

	/** PrepareSpawnTask.Ready.spawn ile aynı sıra. */
	private void connect(ServerLevel level, @Nullable Vec3 at, float yaw) {
		CommonListenerCookie cookie = CommonListenerCookie.createInitial(this.profile, false);
		ServerPlayer player = new ServerPlayer(this.server, level, this.profile, cookie.clientInformation());
		this.server.getPlayerList().loadPlayerData(player.nameAndId())
			.ifPresent(tag -> player.load(TagValueInput.create(ProblemReporter.DISCARDING, this.server.registryAccess(), tag)));
		if (at != null) {
			player.snapTo(at.x, at.y, at.z, yaw, 0.0F);
		}
		this.connection = new Connection(PacketFlow.SERVERBOUND);
		this.channel = new EmbeddedChannel(this.connection);
		this.server.getConnection().getConnections().add(this.connection);
		this.server.getPlayerList().placeNewPlayer(this.connection, player, cookie);
		this.listener = player.connection;
		this.velocity = Vec3.ZERO;
		this.deadTicks = 0;
		ONLINE.add(this);
		this.receive();
		this.listener.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
	}

	private void tick() {
		this.receive();
		if (!this.connection.isConnected()) {
			ONLINE.remove(this);
			return;
		}
		ServerPlayer player = this.player();
		if (player.isDeadOrDying()) {
			if (this.deadTicks++ == 0) {
				this.deaths++;
			}
			if (this.respawnDelay >= 0 && this.deadTicks > this.respawnDelay) {
				this.respawn();
			}
			return;
		}
		this.move(player);
		this.listener.handleClientTickEnd(ServerboundClientTickEndPacket.INSTANCE);
	}

	void respawn() {
		this.deadTicks = 0;
		this.velocity = Vec3.ZERO;
		this.listener.handleClientCommand(new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
		this.receive();
		this.listener.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
	}

	/** İstemcinin yürüme hesabının sadesi: yerçekimi, sürtünme, çarpışma. */
	private void move(ServerPlayer player) {
		if (this.anchored) {
			this.velocity = Vec3.ZERO;
			this.listener.handleMovePlayer(new ServerboundMovePlayerPacket.StatusOnly(true, false));
			return;
		}
		Vec3 want = this.velocity.add(this.walk);
		Vec3 got = Entity.collideBoundingBox(player, want, player.getBoundingBox(), player.level(), List.of());
		boolean ground = want.y < 0.0 && got.y != want.y;
		boolean wall = got.x != want.x || got.z != want.z;
		this.listener.handleMovePlayer(new ServerboundMovePlayerPacket.Pos(player.position().add(got), ground, wall));
		double friction = ground ? 0.546 : 0.91;
		this.velocity = new Vec3(
			(got.x - this.walk.x) * friction, ((got.y != want.y ? 0.0 : got.y) - player.getGravity()) * 0.98, (got.z - this.walk.z) * friction
		);
		if (this.velocity.horizontalDistanceSqr() < 9.0E-6) {
			this.velocity = new Vec3(0.0, this.velocity.y, 0.0);
		}
	}

	private void receive() {
		for (Object message; (message = this.channel.readOutbound()) != null; ) {
			if (message instanceof Packet<?> packet) {
				this.handle(packet);
			}
		}
	}

	private void handle(Packet<?> packet) {
		if (packet instanceof BundlePacket<?> bundle) {
			bundle.subPackets().forEach(this::handle);
			return;
		}
		if (this.checkCodec) {
			this.writeAndRead(packet);
		}
		switch (packet) {
			case ClientboundPlayerPositionPacket teleport -> {
				this.velocity = Vec3.ZERO;
				this.listener.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(teleport.id()));
			}
			case ClientboundKeepAlivePacket ping -> this.listener.handleKeepAlive(new ServerboundKeepAlivePacket(ping.getId()));
			case ClientboundChunkBatchFinishedPacket ignored -> this.listener.handleChunkBatchReceived(new ServerboundChunkBatchReceivedPacket(64.0F));
			case ClientboundSystemChatPacket line -> this.chat.add(line.content().getString());
			case ClientboundSetEntityMotionPacket motion when motion.id() == this.player().getId() -> this.velocity = motion.movement();
			case ClientboundExplodePacket blast -> blast.playerKnockback().ifPresent(push -> this.velocity = this.velocity.add(push));
			case ClientboundDisconnectPacket bye -> this.kicked = bye.reason().getString();
			default -> {
			}
		}
	}

	@SuppressWarnings("unchecked")
	private void writeAndRead(Packet<?> packet) {
		String type = packet.type().id().getPath();
		this.packets.merge(type, 1, Integer::sum);
		ByteBuf buf = Unpooled.buffer();
		try {
			this.codec.encode(buf, (Packet<? super ClientGamePacketListener>)packet);
			this.codec.decode(buf);
			if (buf.isReadable()) {
				this.badPackets.add(type + ": " + buf.readableBytes() + " bayt okunmadı");
			}
		} catch (RuntimeException e) {
			this.badPackets.add(type + ": " + e);
		} finally {
			buf.release();
		}
	}
}
