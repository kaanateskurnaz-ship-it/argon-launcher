package proje.crystalbot.bot;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import org.jspecify.annotations.Nullable;

/** Botun doğacağı yer: sığdığı, ayağını bastığı ya da yüzdüğü, yanmadığı bir nokta. */
public final class Spot {
	private static final double FAR = 7.0;
	private static final int RADIUS = 8;
	private static final int[] STEPS = {0, 1, -1, 2, -2, 3, -3};

	private Spot() {
	}

	/** Oyuncunun önünde, arada duvar olmayan en uzak yer; oyuncu havadaysa altındaki zemin. Yoksa null. */
	public static @Nullable Vec3 before(ServerPlayer player) {
		ServerLevel level = player.level();
		Vec3 eye = player.getEyePosition();
		for (boolean fall : new boolean[] {false, true}) {
			for (int turn : new int[] {0, 45, -45, 90, -90, 135, -135, 180}) {
				Vec3 look = Vec3.directionFromRotation(0.0F, player.getYRot() + turn);
				for (double d = FAR; d >= 2.0; d--) {
					for (int dy : fall ? new int[] {0} : STEPS) {
						Vec3 at = player.position().add(look.x * d, dy, look.z * d);
						Vec3 spot = land(level, at, fall ? level.getHeight() : 1);
						if (spot != null && level.clip(new ClipContext(eye, at.add(0.0, player.getEyeHeight(), 0.0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player)).getType() == HitResult.Type.MISS) {
							return spot;
						}
					}
				}
			}
		}
		return land(level, player.position(), 1);
	}

	/** Verilen noktaya en yakın uygun yer; yakında yoksa noktanın kendisi. */
	public static Vec3 near(ServerLevel level, Vec3 home) {
		Vec3 spot = land(level, home, 1);
		if (spot != null) {
			return spot;
		}
		for (BlockPos pos : BlockPos.withinManhattan(BlockPos.containing(home), RADIUS, RADIUS, RADIUS)) {
			spot = land(level, Vec3.atBottomCenterOf(pos), 1);
			if (spot != null) {
				return spot;
			}
		}
		return home;
	}

	/** Buradan en çok bu kadar düşen botun duracağı yer; sığmıyorsa, zemin yoksa ya da yanacaksa null. */
	private static @Nullable Vec3 land(ServerLevel level, Vec3 at, int depth) {
		AABB body = EntityType.PLAYER.getDimensions().makeBoundingBox(at);
		if (!level.noCollision(body) || !level.getWorldBorder().isWithinBounds(body)) {
			return null;
		}
		for (int i = 0; i < depth; i++) {
			if (level.getFluidState(BlockPos.containing(at)).is(FluidTags.WATER)) {
				return at;
			}
			double drop = Shapes.collide(Direction.Axis.Y, body, level.getBlockCollisions(null, body.expandTowards(0.0, -1.0, 0.0)), -1.0);
			at = at.add(0.0, drop, 0.0);
			BlockPos feet = BlockPos.containing(at.x, at.y + 0.1, at.z);
			if (hazard(level, feet) || hazard(level, feet.above()) || hazard(level, feet.below())) {
				return null;
			}
			if (drop > -1.0) {
				return at;
			}
			body = body.move(0.0, drop, 0.0);
		}
		return null;
	}

	/** Yakan, batıran ya da tutan blok mu. */
	public static boolean hazard(ServerLevel level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		return state.is(BlockTags.FIRE)
			|| state.is(Blocks.MAGMA_BLOCK)
			|| state.is(Blocks.CACTUS)
			|| state.is(Blocks.COBWEB)
			|| state.getFluidState().is(FluidTags.LAVA);
	}
}
