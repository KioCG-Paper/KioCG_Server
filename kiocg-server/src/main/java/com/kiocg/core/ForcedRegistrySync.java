package com.kiocg.core;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Set;

/**
 * 注册表强制同步名单：维护"修改过的内置数据包（vanilla 核心包）注册表条目"。
 *
 * <p>背景：vanilla 核心包（jar 内的 {@code data/minecraft/...}，对应 {@code kiocg-server/src/minecraft/resources/...}）
 * 属于客户端已知的 known pack（{@code minecraft:core}）。正常情况下
 * {@code RegistrySynchronization} 会跳过下发这些注册表条目的内容，客户端会继续使用自己客户端 jar 里的原版数据，
 * 于是出现"服务端改了资源、客户端仍显示原版"的问题。本名单里的条目会被强制编码并下发给客户端。</p>
 *
 * <p>维护方式（以后在 vanilla 核心包里改动了数据时）：</p>
 * <ul>
 *     <li>只改了个别条目：把对应条目的 {@link ResourceKey} 加到 {@link #FORCED_ENTRIES}；</li>
 *     <li>整张注册表都改了：把注册表 key 加到 {@link #FORCED_REGISTRIES}。请谨慎：
 *     biome 之类的大注册表全量下发会明显增加每名玩家进服时的流量；</li>
 *     <li>只对 {@code RegistryDataLoader.SYNCHRONIZED_REGISTRIES} 里的注册表有意义
 *     （其它注册表本来就不下发给客户端）；</li>
 *     <li>只改 tags（{@code data/minecraft/tags/...}）不需要加这里，tags 每次进服都会整体下发。</li>
 * </ul>
 */
public final class ForcedRegistrySync {
    private static final Logger LOGGER = LoggerFactory.getLogger(ForcedRegistrySync.class);

    private ForcedRegistrySync() {
        throw new AssertionError("no instances");
    }

    /**
     * 整张注册表强制下发，仅当整张表都被改动时才使用。
     */
    private static final Set<ResourceKey<?>> FORCED_REGISTRIES = Set.of();

    /**
     * 需要强制下发的单个注册表条目。
     */
    private static final Set<ResourceKey<?>> FORCED_ENTRIES = Set.of(
            // mending（电荷修补）：vanilla 核心包里的 enchantment/mending.json
            Enchantments.MENDING,
            // overworld: 洞穴黑暗相关的 ambient_light_color / block_light_tint / night_vision_color
            BuiltinDimensionTypes.OVERWORLD,
            // the_nether: coordinate_scale = 1.0（下界与主世界 1:1）、height = 128
            BuiltinDimensionTypes.NETHER
    );

    /**
     * @param registryKey 正在同步的注册表 key（来自 RegistryDataLoader.RegistryData#key）
     * @param entryKey    当前要同步的注册表条目 key
     * @return true 表示该条目必须完整下发（即使它属于客户端已知的 known pack）
     */
    public static boolean isForced(final ResourceKey<?> registryKey, final ResourceKey<?> entryKey) {
        return FORCED_REGISTRIES.contains(registryKey) || FORCED_ENTRIES.contains(entryKey);
    }
}
