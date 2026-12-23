package dev.rightshand.render;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.material.FluidState;

/** A copy of one chunk section and the six around it, so another thread can read it while the game changes the original. */
final class BlockSnapshot implements BlockGetter {
	private static final BlockState AIR = Blocks.AIR.defaultBlockState();

	private final int minY;
	private final int height;
	private final int x;
	private final int y;
	private final int z;
	/** Null where there is only air. */
	private final PalettedContainer<BlockState> center;
	private final PalettedContainer<BlockState>[] around;

	@SuppressWarnings("unchecked")
	BlockSnapshot(ClientLevel level, int sectionX, int sectionY, int sectionZ) {
		this.minY = level.getMinY();
		this.height = level.getHeight();
		this.x = sectionX;
		this.y = sectionY;
		this.z = sectionZ;
		this.center = copy(level, sectionX, sectionY, sectionZ);
		this.around = new PalettedContainer[6];
		if (this.center == null) return;
		for (Direction side : Direction.values()) {
			this.around[side.ordinal()] = copy(level, sectionX + side.getStepX(), sectionY + side.getStepY(), sectionZ + side.getStepZ());
		}
	}

	private static PalettedContainer<BlockState> copy(ClientLevel level, int x, int y, int z) {
		if (y < level.getMinSectionY() || y > level.getMaxSectionY() || !level.getChunkSource().hasChunk(x, z)) return null;
		LevelChunkSection section = level.getChunk(x, z).getSection(level.getSectionIndexFromSectionY(y));
		return section.hasOnlyAir() ? null : section.getStates().copy();
	}

	boolean isEmpty() {
		return this.center == null;
	}

	/** @param x from 0 to 15, or one outside of the section in only one direction */
	BlockState at(int x, int y, int z) {
		PalettedContainer<BlockState> blocks;
		if (((x | y | z) & ~15) == 0) {
			blocks = this.center;
		} else {
			Direction side = x < 0 ? Direction.WEST : x > 15 ? Direction.EAST : y < 0 ? Direction.DOWN : y > 15 ? Direction.UP : z < 0 ? Direction.NORTH : Direction.SOUTH;
			blocks = this.around[side.ordinal()];
		}
		return blocks == null ? AIR : blocks.get(x & 15, y & 15, z & 15);
	}

	@Override
	public BlockState getBlockState(BlockPos position) {
		int x = position.getX() - SectionPos.sectionToBlockCoord(this.x);
		int y = position.getY() - SectionPos.sectionToBlockCoord(this.y);
		int z = position.getZ() - SectionPos.sectionToBlockCoord(this.z);
		int outside = ((x & ~15) == 0 ? 0 : 1) + ((y & ~15) == 0 ? 0 : 1) + ((z & ~15) == 0 ? 0 : 1);
		boolean known = outside <= 1 && Math.min(x, Math.min(y, z)) >= -16 && Math.max(x, Math.max(y, z)) < 32;
		return known ? this.at(x, y, z) : AIR;
	}

	@Override
	public FluidState getFluidState(BlockPos position) {
		return this.getBlockState(position).getFluidState();
	}

	/** Belongs to the game's thread. Blocks have a sensible shape without it. */
	@Override
	public BlockEntity getBlockEntity(BlockPos position) {
		return null;
	}

	@Override
	public int getHeight() {
		return this.height;
	}

	@Override
	public int getMinY() {
		return this.minY;
	}
}
