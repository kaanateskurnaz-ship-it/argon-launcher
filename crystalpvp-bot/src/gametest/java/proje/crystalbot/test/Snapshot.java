package proje.crystalbot.test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import proje.crystalbot.bot.BotPlayer;

/** Kilitlenen dövüşün fotoğrafı: iki bot ne istiyor, ne görüyor, aralarında hangi bloklar var. */
final class Snapshot {
	private Snapshot() {
	}

	static String of(Arena arena, BotPlayer a, BotPlayer b) {
		return "\n" + describe(arena, a, b) + "\n" + describe(arena, b, a) + "\n" + map(arena, a, b);
	}

	private static String describe(Arena arena, BotPlayer bot, ServerPlayer foe) {
		var at = arena.helper.relativeVec(bot.position());
		String option;
		String state;
		try {
			Class<?> tactics = Class.forName("proje.crystalbot.ai.Tactics");
			Constructor<?> make = tactics.getDeclaredConstructor(BotPlayer.class, ServerPlayer.class, boolean.class);
			make.setAccessible(true);
			Method best = tactics.getDeclaredMethod("best", boolean.class, boolean.class);
			best.setAccessible(true);
			option = "anchor yokken " + shorten(arena, best.invoke(make.newInstance(bot, foe, true), false, false)) + ", anchor varken "
				+ shorten(arena, best.invoke(make.newInstance(bot, foe, true), true, false)) + ", kılıç hazırken "
				+ shorten(arena, best.invoke(make.newInstance(bot, foe, true), false, true));
			state = "bekleme " + read(bot.brain(), "clickTimer") + ", anchor hevesi " + read(bot.brain(), "anchorMood") + ", kaçıyor " + read(bot.brain(), "retreating") + ", takılma "
				+ read(read(bot.brain(), "mover"), "stuckTicks");
		} catch (ReflectiveOperationException e) {
			option = e.toString();
			state = "?";
		}
		BlockState atHead = bot.level().getBlockState(BlockPos.containing(bot.getEyePosition()));
		state += ", bu canı " + bot.tickCount + " tick'tir sürüyor, gözü " + (bot.isInWall() ? "BLOĞUN İÇİNDE: " : "açıkta: ") + atHead.getBlock().getName().getString()
			+ String.format(Locale.ROOT, ", evine uzaklığı %.2f", bot.position().distanceTo(bot.settings().home));
		return String.format(Locale.ROOT, "%s %s: yer %.2f/%.2f/%.2f yaw %.1f pitch %.1f tuş ileri %.0f yan %.0f, elinde %s, güç %.2f, %s\n   görüyor: %s\n   istiyor: %s", bot.getGameProfile().name(),
			bot.settings().skill.id, at.x, at.y, at.z, bot.getYRot(), bot.getXRot(), bot.zza, bot.xxa, bot.getMainHandItem(), bot.getAttackStrengthScale(0.5F), state,
			see(arena, Referee.crosshair(bot)), option);
	}

	private static String shorten(Arena arena, Object option) throws ReflectiveOperationException {
		if (option == null) {
			return "HİÇBİR ŞEY";
		}
		Object pos = call(option, "pos");
		Object click = call(option, "click");
		return String.format(Locale.ROOT, "%s puan %.2f%s%s", call(option, "kind"), (double)call(option, "score"), pos == null ? "" : " yer " + relative(arena, (BlockPos)pos),
			click == null ? "" : " tık " + see(arena, (HitResult)click));
	}

	private static Object call(Object record, String name) throws ReflectiveOperationException {
		Method method = record.getClass().getDeclaredMethod(name);
		method.setAccessible(true);
		return method.invoke(record);
	}

	private static Object read(Object owner, String name) throws ReflectiveOperationException {
		Field field = owner.getClass().getDeclaredField(name);
		field.setAccessible(true);
		return field.get(owner);
	}

	/** GameTestHelper.relativePos dönmemiş yapıda bile 180 derece dönük sonuç veriyor. */
	private static BlockPos local(Arena arena, BlockPos pos) {
		return pos.subtract(arena.block(0, 0, 0));
	}

	private static String relative(Arena arena, BlockPos pos) {
		return local(arena, pos).toShortString();
	}

	private static String see(Arena arena, HitResult hit) {
		return switch (hit) {
			case EntityHitResult e -> e.getEntity().getPlainTextName();
			case BlockHitResult b when b.getType() == HitResult.Type.BLOCK -> relative(arena, b.getBlockPos()) + " " + b.getDirection();
			default -> "boşluk";
		};
	}

	/** Kat kat kuşbakışı: # obsidyen, . zemin/taş, A anchor, C crystal, 1/2 botlar, boşluk hava. */
	private static String map(Arena arena, BotPlayer a, BotPlayer b) {
		BlockPos p = local(arena, a.blockPosition());
		BlockPos q = local(arena, b.blockPosition());
		StringBuilder text = new StringBuilder();
		int x1 = Math.min(p.getX(), q.getX()) - 3;
		int x2 = Math.max(p.getX(), q.getX()) + 3;
		int z1 = Math.min(p.getZ(), q.getZ()) - 3;
		int z2 = Math.max(p.getZ(), q.getZ()) + 3;
		for (int y = Math.min(p.getY(), q.getY()) - 1; y <= Math.max(p.getY(), q.getY()) + 2; y++) {
			text.append("y=").append(y).append(" x=").append(x1).append("..").append(x2).append('\n');
			for (int z = z1; z <= z2; z++) {
				text.append(String.format("%3d |", z));
				for (int x = x1; x <= x2; x++) {
					BlockPos pos = new BlockPos(x, y, z);
					text.append(pos.equals(p) || pos.equals(p.above()) ? '1' : pos.equals(q) || pos.equals(q.above()) ? '2' : letter(arena.helper.getLevel().getBlockState(arena.block(x, y, z))));
				}
				text.append("|\n");
			}
		}
		return text.toString();
	}

	private static char letter(BlockState state) {
		return state.isAir() ? ' ' : state.is(Blocks.OBSIDIAN) ? '#' : state.is(Blocks.RESPAWN_ANCHOR) ? 'A' : state.is(Blocks.BARRIER) ? 'B' : state.liquid() ? '~' : state.is(Blocks.FIRE) ? 'f' : '.';
	}
}
