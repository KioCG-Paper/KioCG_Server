package com.kiocg.world.level.block.entity.hopper;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Container;
import net.minecraft.world.WorldlyContainerHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

public final class StateData {
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private final IntArrayList sourceEntityContainers = new IntArrayList(2);
    private final IntArrayList destinationEntityContainers = new IntArrayList(2);
    private int sourceEntityContainerTick = -1;
    private int destinationEntityContainerTick = -1;

    private boolean pending = true;
    private BlockState aboveState = AIR;
    private BlockState facingState = AIR;

    public boolean canSuckInItems = false;
    public boolean canEjectItems = false;
    public boolean canPickupItems = false;
    public boolean doDropItems = false; // TODO 未完成，漏斗内的物品变成掉落物掉落出来

    public StateData() {
    }

    public boolean addSourceContainerEntity(final int entityId) {
        if (canSuckInItems) return false;
        if (this.sourceEntityContainerTick != MinecraftServer.currentTick) {
            this.sourceEntityContainerTick = MinecraftServer.currentTick;
            this.sourceEntityContainers.clear();
        }
        this.sourceEntityContainers.add(entityId);
        return true;
    }

    public boolean addDestinationContainerEntity(final int entityId) {
        if (canEjectItems) return false;
        if (this.destinationEntityContainerTick != MinecraftServer.currentTick) {
            this.destinationEntityContainerTick = MinecraftServer.currentTick;
            this.destinationEntityContainers.clear();
        }
        this.destinationEntityContainers.add(entityId);
        return true;
    }

    public @Nullable Container getActiveSourceContainerEntity(final Level level, final BlockPos pos) {
        if (!this.hasSourceContainerEntity()) return null;
        return getRandomActiveContainerEntity(level, pos, this.sourceEntityContainers);
    }

    public @Nullable Container getActiveDestinationContainerEntity(final Level level, final BlockPos pos) {
        if (!this.hasDestinationContainerEntity()) return null;
        return getRandomActiveContainerEntity(level, pos, this.destinationEntityContainers);
    }

    public boolean hasSourceContainerEntity() {
        return this.sourceEntityContainerTick == MinecraftServer.currentTick;
    }

    public boolean hasDestinationContainerEntity() {
        return this.destinationEntityContainerTick == MinecraftServer.currentTick;
    }

    public boolean hasAnyContainerEntity() {
        return this.hasSourceContainerEntity() || this.hasDestinationContainerEntity();
    }

    private static @Nullable Container getRandomActiveContainerEntity(final Level level, final BlockPos pos, final IntArrayList containerIds) {
        final int randomId = containerIds.getInt(level.getRandom().nextInt(containerIds.size()));
        final Entity entity = level.getEntity(randomId);
        if (entity != null && EntitySelector.CONTAINER_ENTITY_SELECTOR.test(entity) && new AABB(pos).intersects(entity.getBoundingBox())) {
            return (Container) entity;
        }
        return null;
    }

    public void ensureResolved(final Level level, final BlockPos pos, final BlockState state) {
        if (!this.pending) return;
        this.refresh(level, pos, state, true);
    }

    public boolean relevantNeighborChanged(final Level level, final BlockPos pos, final BlockState state) {
        return this.refresh(level, pos, state, false);
    }

    private boolean refresh(final Level level, final BlockPos pos, final BlockState state, final boolean force) {
        final BlockPos abovePos = pos.above();
        final BlockPos facingPos = pos.relative(state.getValue(HopperBlock.FACING));
        final BlockState aboveState = level.getBlockState(abovePos);
        final BlockState facingState = level.getBlockState(facingPos); // 当前未判断 hopper.canLoadChunks
        if (!force && this.aboveState == aboveState && this.facingState == facingState) {
            return false;
        }

        this.pending = false;
        this.aboveState = aboveState;
        this.facingState = facingState;

        boolean canSuck = false;
        boolean canEject = false;
        boolean canPickup = false;
        boolean doDrop = false;

        if (isContainer(level, abovePos, aboveState)) {
            canSuck = true;
        } else if (!(aboveState.isCollisionShapeFullBlock(level, abovePos) && !aboveState.is(BlockTags.DOES_NOT_BLOCK_HOPPERS))) {
            // canSuck = true; // item search hopper
            canPickup = true;
        }

        if (isContainer(level, facingPos, facingState)) {
            canEject = true;
        } else if (facingState.getCollisionShape(level, facingPos).isEmpty()) {
            // canEject = true; // TODO
            // doDrop = true; // TODO
        }

        this.canSuckInItems = canSuck;
        this.canEjectItems = canEject;
        this.canPickupItems = canPickup;
        this.doDropItems = doDrop;

        return true;
    }

    private static boolean isContainer(final Level level, final BlockPos pos, final BlockState state) {
        return state.getBlock() instanceof WorldlyContainerHolder || state.hasBlockEntity() && level.getBlockEntity(pos) instanceof Container;
    }
}
