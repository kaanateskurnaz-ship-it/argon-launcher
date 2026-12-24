package proje.crystalbot.ai;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.jspecify.annotations.Nullable;

/** Dünyanın, tek bir bloğu değişmiş gibi görünen hali: "şuraya obsidyen koysam" hesabı için. */
record OverlayView(Level level, BlockPos pos, BlockState state) implements BlockGetter {
	@Override
	public @Nullable BlockEntity getBlockEntity(BlockPos p) {
		return p.equals(this.pos) ? null : this.level.getBlockEntity(p);
	}

	@Override
	public BlockState getBlockState(BlockPos p) {
		return p.equals(this.pos) ? this.state : this.level.getBlockState(p);
	}

	@Override
	public FluidState getFluidState(BlockPos p) {
		return this.getBlockState(p).getFluidState();
	}

	@Override
	public int getHeight() {
		return this.level.getHeight();
	}

	@Override
	public int getMinY() {
		return this.level.getMinY();
	}
}
