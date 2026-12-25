package proje.crystalbot.bot;

import com.mojang.authlib.GameProfile;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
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
		// aynı adlı gerçek oyuncunun kimliği (ve dosyaları) ile çakışmasın
		UUID id = UUID.nameUUIDFromBytes(("crystalbot:" + name).getBytes(StandardCharsets.UTF_8));
		GameProfile profile = new GameProfile(id, name);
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
			// /reload başarımları yeniden açar
			this.getAdvancements().stopListening();
		}
		// istemci yeni boyutu yüklediğini bildirene dek vanilla hasar aldırmaz
		this.hasChangedDimension();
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

	/** Yerdeki eşyayı ve okları almaz: bot ölünce ya da silinince onlar da yok olurdu. */
	@Override
	protected void touch(Entity entity) {
		if (!(entity instanceof ItemEntity) && !(entity instanceof AbstractArrow)) {
			super.touch(entity);
		}
	}

	/** End çıkışı istemciye jenerik gösterip cevap bekler, bot orada kalırdı; oyuncusunun peşinden boyut da değiştirmesin. */
	@Override
	public boolean canUsePortal(boolean ignorePassenger) {
		return false;
	}

	/** İstemci, bir bloğa gömülen oyuncuyu (inci duvar dibine inince olur) boşluğa iter; bkz. LocalPlayer.moveTowardsClosestSpace. */
	@Override
	public void aiStep() {
		double side = this.getBbWidth() * 0.35;
		this.pushOut(this.getX() - side, this.getZ() + side);
		this.pushOut(this.getX() - side, this.getZ() - side);
		this.pushOut(this.getX() + side, this.getZ() - side);
		this.pushOut(this.getX() + side, this.getZ() + side);
		super.aiStep();
	}

	private void pushOut(double x, double z) {
		BlockPos pos = BlockPos.containing(x, this.getY(), z);
		if (!this.blocked(pos)) {
			return;
		}
		Direction out = null;
		double closest = Double.MAX_VALUE;
		for (Direction side : Direction.Plane.HORIZONTAL) {
			double inside = side.getAxis().choose(x - pos.getX(), 0.0, z - pos.getZ());
			double distance = side.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1.0 - inside : inside;
			if (distance < closest && !this.blocked(pos.relative(side))) {
				closest = distance;
				out = side;
			}
		}
		if (out != null) {
			this.setDeltaMovement(this.getDeltaMovement().with(out.getAxis(), 0.1 * out.getAxisDirection().getStep()));
		}
	}

	private boolean blocked(BlockPos pos) {
		AABB body = this.getBoundingBox();
		return this.level().collidesWithSuffocatingBlock(
			this, new AABB(pos.getX(), body.minY, pos.getZ(), pos.getX() + 1.0, body.maxY, pos.getZ() + 1.0).deflate(1.0E-7)
		);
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
