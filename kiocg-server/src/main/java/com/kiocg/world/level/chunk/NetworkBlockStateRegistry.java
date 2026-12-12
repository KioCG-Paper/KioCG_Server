package com.kiocg.world.level.chunk;

import net.minecraft.core.IdMap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

import java.util.Iterator;

/**
 * 发给客户端的方块状态 id 映射：把 cave_air 归一成 air。
 *
 * <p>注意：GlobalPalette 的区段（单个 16³ 区段超过 256 种方块状态）调色板为空、方块 id 直接存在
 * storage 里，本映射不会处理；自然地形和结构区段达不到这个门槛。</p>
 */
public final class NetworkBlockStateRegistry implements IdMap<BlockState> {
    /**
     * 方块状态容器序列化时使用的"客户端视角"方块状态表。
     */
    public static final NetworkBlockStateRegistry BLOCK_STATE_REGISTRY = new NetworkBlockStateRegistry();

    private static final ThreadLocal<Boolean> BYPASS = ThreadLocal.withInitial(() -> Boolean.FALSE);

    public static void setBypass(final boolean bypass) {
        BYPASS.set(bypass ? Boolean.TRUE : Boolean.FALSE);
    }

    /**
     * 全局方块状态 id -&gt; 发给客户端的方块状态 id，默认是恒等映射，只有 cave_air 被改写。
     */
    private final int[] networkIds;

    private NetworkBlockStateRegistry() {
        IdMap<BlockState> registry = Block.BLOCK_STATE_REGISTRY;
        int size = registry.size();
        this.networkIds = new int[size];

        for (int id = 0; id < size; id++) {
            this.networkIds[id] = id;
        }

        int caveAirId = registry.getId(Blocks.CAVE_AIR.defaultBlockState());
        if (caveAirId >= 0) {
            this.networkIds[caveAirId] = registry.getId(Blocks.AIR.defaultBlockState());
        }
    }

    /**
     * 把方块状态容器的全局 id 表换成 {@link #BLOCK_STATE_REGISTRY}；生物群系等其它容器原样返回。
     */
    @SuppressWarnings("unchecked")
    public static <T> IdMap<T> of(final IdMap<T> globalMap) {
        if (!BYPASS.get() && globalMap == Block.BLOCK_STATE_REGISTRY) {
            return (IdMap<T>) BLOCK_STATE_REGISTRY;
        }

        return globalMap;
    }

    @Override
    public int getId(final BlockState state) {
        int id = Block.BLOCK_STATE_REGISTRY.getId(state);
        return id >= 0 && id < this.networkIds.length ? this.networkIds[id] : id;
    }

    @Override
    public @Nullable BlockState byId(final int id) {
        return Block.BLOCK_STATE_REGISTRY.byId(id);
    }

    @Override
    public int size() {
        return Block.BLOCK_STATE_REGISTRY.size();
    }

    @Override
    public Iterator<BlockState> iterator() {
        return Block.BLOCK_STATE_REGISTRY.iterator();
    }
}
