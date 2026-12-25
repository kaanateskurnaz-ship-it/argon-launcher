package proje.crystalbot.test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import proje.crystalbot.bot.BotPlayer;

/**
 * Hakem: botun her tıkını oyunun kendi olaylarından yakalar ve gerçek bir istemci o tıkı yapabilir miydi diye denetler.
 * Hesap botun kodundan bağımsızdır (istemcideki LocalPlayer.pick kuralı, vanilla menziller sabit yazılı).
 */
final class Referee {
	private static final double BLOCK_REACH = 4.5;
	private static final double ENTITY_REACH = 3.0;
	private static final Map<UUID, Referee> WATCHED = new HashMap<>();

	static {
		AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			Referee referee = of(player);
			if (referee != null) {
				referee.onAttack((BotPlayer)player, entity);
			}
			return InteractionResult.PASS;
		});
		UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
			Referee referee = of(player);
			if (referee != null) {
				referee.onUseBlock((BotPlayer)player, hit);
				if (referee.buildingForbidden) {
					return InteractionResult.FAIL;
				}
			}
			return InteractionResult.PASS;
		});
		UseItemCallback.EVENT.register((player, level, hand) -> {
			Referee referee = of(player);
			if (referee != null) {
				referee.onUse((BotPlayer)player);
			}
			return InteractionResult.PASS;
		});
		ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
			Referee referee = WATCHED.get(entity.getUUID());
			if (referee != null && taken > 0.0F) {
				referee.hurtBy.merge(source.getMsgId(), 1, Integer::sum);
			}
		});
	}

	/** Tıkın ne olduğu; testler sayıp süzebilsin diye. */
	record Click(int tick, String kind, @Nullable Entity target, @Nullable BlockHitResult block, ItemStack item) {
	}

	private final @Nullable UUID opponent;
	/** Bölge koruması varmış gibi bloklara sağ tıkı boşa çıkarır. */
	boolean buildingForbidden;
	final List<String> faults = new ArrayList<>();
	/** Yanlış nişanlı tıklardan kaçı, bir tick geriden gelen baş yönüyle (yHeadRot) bakınca doğru çıkıyor. */
	int explainedByHead;
	final List<Click> clicks = new ArrayList<>();
	/** İzlenenin aldığı hasarlar: tür adı (lava, drown, inWall, explosion.player...) -> kaç kez. */
	final Map<String, Integer> hurtBy = new TreeMap<>();

	private Referee(@Nullable UUID opponent) {
		this.opponent = opponent;
	}

	private static @Nullable Referee of(Player player) {
		return player instanceof BotPlayer ? WATCHED.get(player.getUUID()) : null;
	}

	/** Botu (ölüp dirilse de) test bitene kadar izler. */
	static Referee watch(Arena arena, BotPlayer bot) {
		Referee referee = new Referee(bot.settings().opponent);
		WATCHED.put(bot.getUUID(), referee);
		arena.cleanup(() -> WATCHED.remove(bot.getUUID()));
		return referee;
	}

	/** Yalnız aldığı hasarı saymak için bir oyuncuyu izler. */
	static Referee watch(Arena arena, MockPlayer player) {
		Referee referee = new Referee(null);
		WATCHED.put(player.profile.id(), referee);
		arena.cleanup(() -> WATCHED.remove(player.profile.id()));
		return referee;
	}

	int count(String kind) {
		return (int)this.clicks.stream().filter(c -> c.kind.equals(kind)).count();
	}

	/** Verilen tick'ten sonraki tıklar. */
	int since(int tick) {
		return (int)this.clicks.stream().filter(c -> c.tick > tick).count();
	}

	String summary() {
		String text = this.clicks.size() + " tık, " + this.faults.size() + " ihlal";
		String first = String.join(" | ", this.faults.subList(0, Math.min(3, this.faults.size())));
		return this.faults.isEmpty() ? text : text + " (" + this.explainedByHead + " tanesi baş yönüyle bakınca doğru): " + first;
	}

	private void onAttack(BotPlayer bot, Entity target) {
		this.timing(bot, "vurma");
		if (!(target instanceof EndCrystal) && !target.getUUID().equals(this.opponent)) {
			this.fault(bot, "rakibi olmayan birine vurdu: " + target.getPlainTextName());
		}
		HitResult seen = crosshair(bot);
		if (!sees(seen, target)) {
			this.explainedByHead += sees(crosshair(bot, bot.getYHeadRot()), target) ? 1 : 0;
			this.fault(bot, "nişangâhında olmayan şeye vurdu: " + target.getPlainTextName() + ", uzaklık "
				+ num(Math.sqrt(target.getBoundingBox().distanceToSqr(bot.getEyePosition()))) + ", gördüğü " + describe(seen) + head(bot));
		}
		this.clicks.add(new Click(bot.level().getServer().getTickCount(), "vur", target, null, bot.getMainHandItem().copy()));
	}

	private void onUseBlock(BotPlayer bot, BlockHitResult click) {
		this.timing(bot, "sağ tık");
		HitResult seen = crosshair(bot);
		if (!sees(seen, click)) {
			this.explainedByHead += sees(crosshair(bot, bot.getYHeadRot()), click) ? 1 : 0;
			this.fault(bot, "nişangâhında olmayan bloğa tıkladı: " + click.getBlockPos().toShortString() + " " + click.getDirection() + ", uzaklık "
				+ num(click.getLocation().distanceTo(bot.getEyePosition())) + ", gördüğü " + describe(seen) + head(bot));
		}
		this.clicks.add(new Click(bot.level().getServer().getTickCount(), "koy", null, click, bot.getMainHandItem().copy()));
	}

	private void onUse(BotPlayer bot) {
		this.timing(bot, "eşya kullanma");
		this.clicks.add(new Click(bot.level().getServer().getTickCount(), "kullan", null, null, bot.getMainHandItem().copy()));
	}

	private static boolean sees(HitResult seen, Entity target) {
		return seen instanceof EntityHitResult hit && hit.getEntity() == target;
	}

	private static boolean sees(HitResult seen, BlockHitResult click) {
		return seen instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(click.getBlockPos()) && hit.getDirection() == click.getDirection();
	}

	private void timing(BotPlayer bot, String what) {
		if (bot.isUsingItem()) {
			this.fault(bot, what + ": elindekini yerken/kullanırken yaptı");
		}
		if (bot.isSpectator()) {
			this.fault(bot, what + ": izleyici kipinde yaptı");
		}
		if (!this.clicks.isEmpty()) {
			int gap = bot.level().getServer().getTickCount() - this.clicks.getLast().tick;
			int least = bot.settings().skill.clickDelay;
			if (gap < least) {
				this.fault(bot, what + ": önceki tıktan " + gap + " tick sonra (en az " + least + ")");
			}
		}
	}

	private void fault(BotPlayer bot, String message) {
		this.faults.add("[" + bot.settings().skill.id + " t" + bot.tickCount + "] " + message);
	}

	/** Gövde yönü ile baş yönü ayrıysa onu da yaz: başkaları botu gövde yönüyle görür. */
	private static String head(BotPlayer bot) {
		return ", yaw " + num(bot.getYRot()) + " baş " + num(bot.getYHeadRot()) + " pitch " + num(bot.getXRot());
	}

	private static String num(double value) {
		return String.format(Locale.ROOT, "%.2f", value);
	}

	private static String describe(HitResult hit) {
		return switch (hit) {
			case EntityHitResult e -> e.getEntity().getPlainTextName();
			case BlockHitResult b when b.getType() == HitResult.Type.BLOCK -> "blok " + b.getBlockPos().toShortString() + " " + b.getDirection();
			default -> "boşluk";
		};
	}

	/** LocalPlayer.pick(26.1): bakış yönü getYRot/getXRot, blok 4,5, varlık 3 blok. */
	static HitResult crosshair(Player player) {
		return crosshair(player, player.getYRot());
	}

	private static HitResult crosshair(Player player, float yaw) {
		Vec3 eye = player.getEyePosition();
		Vec3 look = Vec3.directionFromRotation(player.getXRot(), yaw);
		BlockHitResult block = player.level().clip(new ClipContext(eye, eye.add(look.scale(BLOCK_REACH)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
		double blockDistance = block.getLocation().distanceToSqr(eye);
		double reach = block.getType() == HitResult.Type.MISS ? BLOCK_REACH : Math.sqrt(blockDistance);
		AABB area = player.getBoundingBox().expandTowards(look.scale(reach)).inflate(1.0);
		EntityHitResult entity = ProjectileUtil.getEntityHitResult(player, eye, eye.add(look.scale(reach)), area, EntitySelector.CAN_BE_PICKED, reach * reach);
		HitResult hit = entity != null && entity.getLocation().distanceToSqr(eye) < blockDistance ? entity : block;
		if (hit.getLocation().closerThan(eye, hit instanceof EntityHitResult ? ENTITY_REACH : BLOCK_REACH)) {
			return hit;
		}
		return BlockHitResult.miss(hit.getLocation(), Direction.UP, BlockPos.containing(hit.getLocation()));
	}
}
