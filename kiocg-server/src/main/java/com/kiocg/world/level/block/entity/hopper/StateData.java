package com.kiocg.world.level.block.entity.hopper;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Container;
import net.minecraft.world.WorldlyContainerHolder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.state.BlockState;

public final class StateData {
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();

    private boolean pending = true;
    private BlockState aboveState = AIR;
    private BlockState belowState = AIR;
    private BlockState facingState = AIR;

    public boolean canSuckInItems = false;
    public boolean canEjectItems = false;
    public boolean canEjectItemsToBelowHopper = false; // hopper push to hopper
    public boolean canPickupItems = false;
    public boolean doDropItems = false; // TODO 未完成，漏斗内的物品变成掉落物掉落出来

    public boolean keepTickingWhenNotFull = false;
    public boolean keepTickingWhenNotEmpty = false;

    public void ensureResolved(final Level level, final BlockPos pos, final BlockState state) {
        if (!this.pending) return;
        this.refresh(level, pos, state, true);
    }

    public boolean relevantNeighborChanged(final Level level, final BlockPos pos, final BlockState state) {
        return this.refresh(level, pos, state, false);
    }

    private boolean refresh(final Level level, final BlockPos pos, final BlockState state, final boolean force) {
        final BlockPos abovePos = pos.above();
        final BlockPos belowPos = pos.below();
        final BlockPos facingPos = pos.relative(state.getValue(HopperBlock.FACING));
        final BlockState aboveState = level.getBlockState(abovePos);
        final BlockState belowState = level.getBlockState(belowPos);
        final BlockState facingState = level.getBlockState(facingPos); // 当前未判断 hopper.canLoadChunks
        if (!force && this.aboveState == aboveState && this.belowState == belowState && this.facingState == facingState) {
            return false;
        }

        this.pending = false;
        this.aboveState = aboveState;
        this.belowState = belowState;
        this.facingState = facingState;

        boolean canSuck = false;
        boolean canEject = false;
        boolean canEjectToBelowHopper = false;
        boolean canPickup = false;
        boolean doDrop = false;

        final boolean aboveRails = aboveState.is(BlockTags.RAILS);
        final boolean facingRails = facingState.is(BlockTags.RAILS);

        if (aboveRails) {
            canSuck = true;
            canPickup = true;
        } else if (aboveState.is(Blocks.HOPPER)) {
            // hopper push to hopper
            canSuck = !aboveState.getValue(HopperBlock.ENABLED);
        } else if (isContainer(level, abovePos, aboveState)) {
            canSuck = true;
        } else if (!(aboveState.isCollisionShapeFullBlock(level, abovePos) && !aboveState.is(BlockTags.DOES_NOT_BLOCK_HOPPERS))) {
            // canSuck = true; // item search hopper
            canPickup = true;
        }

        if (belowState.is(Blocks.HOPPER) && belowState.getValue(HopperBlock.ENABLED)) {
            // hopper push to hopper
            canEjectToBelowHopper = true;
        }

        if (facingRails || isContainer(level, facingPos, facingState)) {
            canEject = true;
        } else if (facingState.getCollisionShape(level, facingPos).isEmpty()) {
            canEject = true;
            doDrop = true;
        }

        this.canSuckInItems = canSuck;
        this.canEjectItems = canEject;
        this.canEjectItemsToBelowHopper = canEjectToBelowHopper;
        this.canPickupItems = canPickup;
        this.doDropItems = doDrop;

        this.keepTickingWhenNotFull = aboveRails;
        this.keepTickingWhenNotEmpty = facingRails;
        return true;
    }

    private static boolean isContainer(final Level level, final BlockPos pos, final BlockState state) {
        return state.getBlock() instanceof WorldlyContainerHolder || state.hasBlockEntity() && level.getBlockEntity(pos) instanceof Container;
    }
}
