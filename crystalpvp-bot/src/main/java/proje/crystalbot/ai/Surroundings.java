package proje.crystalbot.ai;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Botun çevresinin tek tick'lik kopyası: her bloğa dünyadan en çok bir kez bakılır. Patlama ışınlarını
 * {@code BlockGetter.clip} ile aynı yoldan ve aynı yuvarlamayla izler, sonuç birebir aynıdır.
 */
final class Surroundings {
	static final byte EMPTY = 1;
	static final byte FULL = 2;
	/** Yarım blok, çit gibi: şekline ayrıca bakılır. */
	private static final byte OTHER = 3;
	/** Kopyanın kenarı, 2'nin kuvveti; dışarıda kalan blok her seferinde dünyadan okunur. */
	private static final int SIZE = 32;

	private final CollisionGetter level;
	private final int minX;
	private final int minY;
	private final int minZ;
	private final byte[] cells = new byte[SIZE * SIZE * SIZE];
	private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

	Surroundings(CollisionGetter level, BlockPos center) {
		this.level = level;
		this.minX = center.getX() - SIZE / 2;
		this.minY = center.getY() - SIZE / 2;
		this.minZ = center.getZ() - SIZE / 2;
	}

	/** "Şurada blok olsaydı / olmasaydı" hesabı için bir bloğu değiştirir; eskisini döndürür. */
	byte swap(BlockPos pos, byte cell) {
		int index = this.index(pos.getX(), pos.getY(), pos.getZ());
		byte old = this.cells[index];
		this.cells[index] = cell;
		return old;
	}

	/** Kopyanın dışındaysa -1. */
	private int index(int x, int y, int z) {
		int i = x - this.minX;
		int j = y - this.minY;
		int k = z - this.minZ;
		return ((i | j | k) & -SIZE) != 0 ? -1 : (j * SIZE + k) * SIZE + i;
	}

	private byte cell(int x, int y, int z) {
		int index = this.index(x, y, z);
		if (index < 0) {
			return this.look(x, y, z);
		}
		byte cell = this.cells[index];
		if (cell == 0) {
			cell = this.look(x, y, z);
			this.cells[index] = cell;
		}
		return cell;
	}

	private byte look(int x, int y, int z) {
		BlockState state = this.level.getBlockState(this.cursor.set(x, y, z));
		if (state.getBlock().hasDynamicShape()) {
			return OTHER;
		}
		VoxelShape shape = state.getCollisionShape(this.level, this.cursor);
		return shape.isEmpty() ? EMPTY : shape == Shapes.block() ? FULL : OTHER;
	}

	/** Bloğun üst yüzünün yüksekliği; çarpılacak yeri yoksa NaN. */
	double top(int x, int y, int z) {
		byte cell = this.cell(x, y, z);
		if (cell != OTHER) {
			return cell == FULL ? y + 1.0 : Double.NaN;
		}
		VoxelShape shape = this.level.getBlockState(this.cursor.set(x, y, z)).getCollisionShape(this.level, this.cursor);
		return shape.isEmpty() ? Double.NaN : y + shape.max(Direction.Axis.Y);
	}

	/** Kutu hiçbir bloğa değmiyor mu; CollisionGetter.noBlockCollision ile aynı sonuç. */
	boolean free(AABB box, Entity entity) {
		int x0 = Mth.floor(box.minX - 1.0E-7) - 1;
		int x1 = Mth.floor(box.maxX + 1.0E-7) + 1;
		int y0 = Mth.floor(box.minY - 1.0E-7) - 1;
		int y1 = Mth.floor(box.maxY + 1.0E-7) + 1;
		int z0 = Mth.floor(box.minZ - 1.0E-7) - 1;
		int z1 = Mth.floor(box.maxZ + 1.0E-7) + 1;
		boolean other = false;
		for (int y = y0; y <= y1; y++) {
			for (int z = z0; z <= z1; z++) {
				for (int x = x0; x <= x1; x++) {
					byte cell = this.cell(x, y, z);
					if (cell == FULL && box.intersects(x, y, z, x + 1.0, y + 1.0, z + 1.0)) {
						return false;
					}
					other |= cell == OTHER;
				}
			}
		}
		// çit gibi şekiller komşu bloğa taşabilir; onları oyunun kendisi hesaplasın
		return !other || this.level.noBlockCollision(entity, box);
	}

	/** İki nokta arasında çarpılacak blok yok mu. */
	boolean clear(Vec3 from, Vec3 to, Entity entity) {
		Vec3 diff = to.subtract(from);
		if (diff.lengthSqr() < 1.0E-7) {
			return true;
		}
		double toX = Mth.lerp(-1.0E-7, to.x, from.x);
		double toY = Mth.lerp(-1.0E-7, to.y, from.y);
		double toZ = Mth.lerp(-1.0E-7, to.z, from.z);
		double fromX = Mth.lerp(-1.0E-7, from.x, to.x);
		double fromY = Mth.lerp(-1.0E-7, from.y, to.y);
		double fromZ = Mth.lerp(-1.0E-7, from.z, to.z);
		int x = Mth.floor(fromX);
		int y = Mth.floor(fromY);
		int z = Mth.floor(fromZ);
		double dx = toX - fromX;
		double dy = toY - fromY;
		double dz = toZ - fromZ;
		int signX = Mth.sign(dx);
		int signY = Mth.sign(dy);
		int signZ = Mth.sign(dz);
		double stepX = signX == 0 ? Double.MAX_VALUE : signX / dx;
		double stepY = signY == 0 ? Double.MAX_VALUE : signY / dy;
		double stepZ = signZ == 0 ? Double.MAX_VALUE : signZ / dz;
		double nextX = stepX * (signX > 0 ? 1.0 - Mth.frac(fromX) : Mth.frac(fromX));
		double nextY = stepY * (signY > 0 ? 1.0 - Mth.frac(fromY) : Mth.frac(fromY));
		double nextZ = stepZ * (signZ > 0 ? 1.0 - Mth.frac(fromZ) : Mth.frac(fromZ));
		while (true) {
			byte cell = this.cell(x, y, z);
			if (cell != EMPTY && (cell == FULL ? hitsCube(x, y, z, from, diff) : this.hitsShape(x, y, z, from, to, entity))) {
				return false;
			}
			if (nextX > 1.0 && nextY > 1.0 && nextZ > 1.0) {
				return true;
			}
			if (nextX < nextY && nextX < nextZ) {
				x += signX;
				nextX += stepX;
			} else if (nextX >= nextY && nextY < nextZ) {
				y += signY;
				nextY += stepY;
			} else {
				z += signZ;
				nextZ += stepZ;
			}
		}
	}

	private boolean hitsShape(int x, int y, int z, Vec3 from, Vec3 to, Entity entity) {
		BlockPos pos = new BlockPos(x, y, z);
		return this.level.getBlockState(pos).getCollisionShape(this.level, pos, CollisionContext.of(entity)).clip(from, to, pos) != null;
	}

	/** VoxelShape.clip'in tam blok hali: köşeyi sıyıran ışın değmemiş sayılabilir. */
	private static boolean hitsCube(int x, int y, int z, Vec3 from, Vec3 diff) {
		double startX = from.x + diff.x * 0.001 - x;
		double startY = from.y + diff.y * 0.001 - y;
		double startZ = from.z + diff.z * 0.001 - z;
		if (startX >= 0.0 && startX < 1.0 && startY >= 0.0 && startY < 1.0 && startZ >= 0.0 && startZ < 1.0) {
			return true;
		}
		return hitsFace(diff.x, diff.y, diff.z, x, y, z, from.x, from.y, from.z)
			|| hitsFace(diff.y, diff.z, diff.x, y, z, x, from.y, from.z, from.x)
			|| hitsFace(diff.z, diff.x, diff.y, z, x, y, from.z, from.x, from.y);
	}

	private static boolean hitsFace(double da, double db, double dc, int a, int b, int c, double fromA, double fromB, double fromC) {
		if (Math.abs(da) <= 1.0E-7) {
			return false;
		}
		double s = ((da > 0.0 ? a : a + 1.0) - fromA) / da;
		double atB = fromB + s * db;
		double atC = fromC + s * dc;
		return 0.0 < s && s < 1.0 && b - 1.0E-7 < atB && atB < b + 1.0 + 1.0E-7 && c - 1.0E-7 < atC && atC < c + 1.0 + 1.0E-7;
	}
}
