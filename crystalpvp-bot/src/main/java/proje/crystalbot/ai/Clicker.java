package proje.crystalbot.ai;

import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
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

/** Vanilla istemcinin nişangâhı ve fare tıkları. Bot buradan geçmeyen hiçbir şeye dokunamaz: duvar arkası, menzil dışı yok. */
final class Clicker {
	private static final double[] FACE_SAMPLES = {0.5, 0.2, 0.8};

	private Clicker() {
	}

	/** Nişangâhın altında ne var (LocalPlayer.pick ile aynı kural). */
	static HitResult crosshair(BotPlayer bot) {
		// getViewVector oyuncularda bir tick geriden gelen kafa yönünü verir, istemci kendi bakış yönünü kullanır
		return trace(bot, Vec3.directionFromRotation(bot.getXRot(), bot.getYRot()), 0.0);
	}

	/** Göz, verilen noktaya baksaydı nişangâhın altında ne olurdu. */
	static HitResult lookingAt(BotPlayer bot, Vec3 point) {
		// aynı uzaklıktaki blokla varlıktan hangisinin öne çıkacağı yuvarlamaya kalır; plan buna güvenmesin
		return trace(bot, point.subtract(bot.getEyePosition()).normalize(), 0.001);
	}

	/** @param margin varlık, arkasındaki bloktan en az bu kadar önde olmalı (uzaklığın karesi) */
	private static HitResult trace(BotPlayer bot, Vec3 dir, double margin) {
		double blockRange = bot.blockInteractionRange();
		double entityRange = bot.entityInteractionRange();
		double range = Math.max(blockRange, entityRange);
		Vec3 eye = bot.getEyePosition();
		BlockHitResult block = bot.level().clip(new ClipContext(eye, eye.add(dir.scale(range)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, bot));
		double blockDistSq = block.getLocation().distanceToSqr(eye);
		if (block.getType() != HitResult.Type.MISS) {
			range = Math.sqrt(blockDistSq);
		}
		AABB box = bot.getBoundingBox().expandTowards(dir.scale(range)).inflate(1.0);
		EntityHitResult entity = ProjectileUtil.getEntityHitResult(bot, eye, eye.add(dir.scale(range)), box, EntitySelector.CAN_BE_PICKED, range * range);
		if (entity != null && entity.getLocation().distanceToSqr(eye) < blockDistSq - margin) {
			return within(entity, eye, entityRange);
		}
		return within(block, eye, blockRange);
	}

	private static HitResult within(HitResult hit, Vec3 eye, double range) {
		Vec3 at = hit.getLocation();
		if (hit.getType() != HitResult.Type.MISS && at.closerThan(eye, range)) {
			return hit;
		}
		return BlockHitResult.miss(at, Direction.getApproximateNearest(at.x - eye.x, at.y - eye.y, at.z - eye.z), BlockPos.containing(at));
	}

	/** Bloğun, botun şu an tıklayabileceği bir noktasını bulur. */
	static @Nullable BlockHitResult findFace(BotPlayer bot, BlockPos pos, Predicate<Direction> faces) {
		Vec3 eye = bot.getEyePosition();
		double reach = bot.blockInteractionRange();
		BlockHitResult best = null;
		double bestDist = reach * reach;
		for (Direction face : Direction.values()) {
			if (!faces.test(face)) {
				continue;
			}
			Vec3 normal = Vec3.atLowerCornerOf(face.getUnitVec3i());
			Vec3 center = Vec3.atCenterOf(pos).add(normal.scale(0.5));
			if (eye.subtract(center).dot(normal) <= 0.01) {
				continue;
			}
			for (double a : FACE_SAMPLES) {
				for (double b : FACE_SAMPLES) {
					Vec3 point = facePoint(pos, face, a, b);
					double dist = point.distanceToSqr(eye);
					if (dist >= bestDist) {
						continue;
					}
					// yüzeyin hemen içini hedefle ki ışın tam sınırda kaybolmasın
					if (lookingAt(bot, point.subtract(normal.scale(0.002))) instanceof BlockHitResult hit
						&& hit.getType() == HitResult.Type.BLOCK
						&& hit.getBlockPos().equals(pos)
						&& hit.getDirection() == face) {
						best = hit;
						bestDist = dist;
						break;
					}
				}
			}
		}
		return best;
	}

	private static Vec3 facePoint(BlockPos pos, Direction face, double a, double b) {
		double plane = face.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1.0 : 0.0;
		return switch (face.getAxis()) {
			case X -> new Vec3(pos.getX() + plane, pos.getY() + a, pos.getZ() + b);
			case Y -> new Vec3(pos.getX() + a, pos.getY() + plane, pos.getZ() + b);
			case Z -> new Vec3(pos.getX() + a, pos.getY() + b, pos.getZ() + plane);
		};
	}

	/** Varlığın, botun şu an vurabileceği bir noktası; yoksa null. */
	static @Nullable Vec3 findBody(BotPlayer bot, Entity entity) {
		AABB box = entity.getBoundingBox();
		Vec3 eye = bot.getEyePosition();
		double range = bot.entityInteractionRange();
		if (box.distanceToSqr(eye) >= range * range) {
			return null;
		}
		Vec3 nearest = new Vec3(
			Math.clamp(eye.x, box.minX + 0.05, box.maxX - 0.05),
			Math.clamp(eye.y, box.minY + 0.05, box.maxY - 0.05),
			Math.clamp(eye.z, box.minZ + 0.05, box.maxZ - 0.05)
		);
		Vec3 center = box.getCenter();
		for (Vec3 point : new Vec3[] {
			nearest,
			center,
			new Vec3(center.x, box.maxY - 0.1, center.z),
			new Vec3(center.x, box.minY + 0.15, center.z),
			new Vec3(box.minX + 0.1, center.y, box.minZ + 0.1),
			new Vec3(box.maxX - 0.1, center.y, box.minZ + 0.1),
			new Vec3(box.minX + 0.1, center.y, box.maxZ - 0.1),
			new Vec3(box.maxX - 0.1, center.y, box.maxZ - 0.1)
		}) {
			if (lookingAt(bot, point) instanceof EntityHitResult hit && hit.getEntity() == entity) {
				return point;
			}
		}
		return null;
	}

	/** Sol tık. */
	static void attack(BotPlayer bot, Entity entity) {
		bot.attack(entity);
		bot.resetAttackStrengthTicker();
		bot.swing(InteractionHand.MAIN_HAND);
	}

	/** Bloğa sağ tık. */
	static boolean useOn(BotPlayer bot, BlockHitResult hit) {
		ItemStack stack = bot.getMainHandItem();
		if (bot.level().getServer().isUnderSpawnProtection(bot.level(), hit.getBlockPos(), bot) || !bot.level().mayInteract(bot, hit.getBlockPos())) {
			return false;
		}
		InteractionResult result = bot.gameMode.useItemOn(bot, bot.level(), stack, InteractionHand.MAIN_HAND, hit);
		if (result.consumesAction()) {
			bot.swing(InteractionHand.MAIN_HAND);
			return true;
		}
		return false;
	}

	/** Havaya sağ tık (yemek, inci). */
	static boolean use(BotPlayer bot) {
		InteractionResult result = bot.gameMode.useItem(bot, bot.level(), bot.getMainHandItem(), InteractionHand.MAIN_HAND);
		if (result instanceof InteractionResult.Success success && success.swingSource() != InteractionResult.SwingSource.NONE) {
			bot.swing(InteractionHand.MAIN_HAND);
		}
		return result.consumesAction();
	}
}
