package proje.crystalbot.ai;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** Ender incisi için atış açısı (hız 1.5, yerçekimi 0.03, sürtünme 0.99). */
final class PearlAim {
	private static final double SPEED = 1.5;
	private static final double GRAVITY = 0.03;
	private static final double DRAG = 0.99;

	private PearlAim() {
	}

	/** En düz yörüngenin pitch açısı; menzil dışındaysa null. */
	static @Nullable Float pitch(Vec3 from, Vec3 to) {
		double range = Math.hypot(to.x - from.x, to.z - from.z);
		double best = Double.MAX_VALUE;
		float bestPitch = 0.0F;
		for (float pitch = 30.0F; pitch >= -45.0F; pitch -= 0.5F) {
			double error = Math.abs(from.y + heightAt(pitch, range) - to.y);
			if (error < best) {
				best = error;
				bestPitch = pitch;
			}
		}
		return best < 1.0 ? bestPitch : null;
	}

	private static double heightAt(float pitch, double range) {
		double vx = SPEED * Mth.cos(pitch * Mth.DEG_TO_RAD);
		double vy = -SPEED * Mth.sin(pitch * Mth.DEG_TO_RAD);
		double x = 0.0;
		double y = 0.0;
		for (int t = 0; t < 120; t++) {
			vy -= GRAVITY;
			vx *= DRAG;
			vy *= DRAG;
			if (x + vx >= range) {
				return y + vy * (range - x) / vx;
			}
			x += vx;
			y += vy;
		}
		return Double.NEGATIVE_INFINITY;
	}
}
