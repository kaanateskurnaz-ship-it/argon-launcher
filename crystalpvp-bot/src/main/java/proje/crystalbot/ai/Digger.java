package proje.crystalbot.ai;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import org.jspecify.annotations.Nullable;
import proje.crystalbot.bot.BotPlayer;

/** Sol tuşu basılı tutup blok kırar; süresi ve kuralları vanilla istemcininkiyle (MultiPlayerGameMode) aynıdır. */
final class Digger {
	/** İstemcinin iki kazı arasında beklediği tick. */
	static final int PAUSE = 5;

	private final BotPlayer bot;
	private @Nullable BlockPos target;
	private float progress;
	private boolean held;

	Digger(BotPlayer bot) {
		this.bot = bot;
	}

	/** Tuş geçen tick basılı tutulmadıysa yarım kalan kazı silinir. */
	void tick() {
		if (!this.held && this.target != null) {
			this.send(Action.ABORT_DESTROY_BLOCK, this.target, Direction.DOWN);
			this.target = null;
		}
		this.held = false;
	}

	/** Nişangâhtaki bloğu kazmayı sürdürür; blok bu tick'te kırıldıysa true. */
	boolean dig(BlockHitResult hit) {
		BlockPos pos = hit.getBlockPos();
		this.held = true;
		this.bot.swing(InteractionHand.MAIN_HAND);
		if (!pos.equals(this.target)) {
			this.target = pos;
			this.progress = 0.0F;
			this.send(Action.START_DESTROY_BLOCK, pos, hit.getDirection());
			return false;
		}
		this.progress += this.bot.level().getBlockState(pos).getDestroyProgress(this.bot, this.bot.level(), pos);
		if (this.progress < 1.0F) {
			return false;
		}
		this.send(Action.STOP_DESTROY_BLOCK, pos, hit.getDirection());
		this.target = null;
		return true;
	}

	private void send(Action action, BlockPos pos, Direction face) {
		this.bot.gameMode.handleBlockBreakAction(pos, action, face, this.bot.level().getMaxY(), 0);
	}
}
