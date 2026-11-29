package com.kiocg.server.commands;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.math.Transformation;
import io.papermc.paper.adventure.PaperAdventure;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.util.Brightness;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.*;

/**
 * 方块实体刻（block entity ticking）可视化。
 *
 * <p>被观测的方块实体每次 ticking 时，会向 64 格内、同一世界的观测者发送一个纯客户端的
 * {@link Display.BlockDisplay 假 BlockDisplay}（不加入世界、不参与实体追踪、不写入存档）：
 * 在方块所在位置渲染红/绿染色玻璃，并强制满亮度。连续 ticking 时红色与绿色逐 tick 交替，
 * 形成闪烁；方块实体一旦停止 ticking，下一 tick 立即发送移除包。</p>
 *
 * <p>假实体只对开启 {@code /ticking} 的观测者可见，且只有附近确实存在观测者时才会创建；
 * 观测者离开 64 格、关闭 /ticking、退出、重生或切换维度时会立即清理，附近没有任何观测者的
 * 状态也会被回收。</p>
 *
 * <p>注意：每个附近 ticking 的方块实体每 tick 都会向观测者发送一次实体元数据包，机器密集区
 * 的包量会比较大，建议只用于短时间排查。因此每个观测者开启 10 分钟后会自动关闭。</p>
 */
public final class TickingViewerCommand {
    private static final int VIEW_DISTANCE = 64;
    private static final int VIEW_DISTANCE_SQR = VIEW_DISTANCE * VIEW_DISTANCE;
    // 单个观测者开启后自动关闭的时间（10 分钟）
    private static final long AUTO_DISABLE_MILLIS = 10L * 60L * 1000L;

    // 观测者（UUID -> 观测者状态：当前 ServerPlayer 实例 + 自动关闭时间）
    private static final Map<UUID, Observer> observers = new HashMap<>();
    // 正在 ticking 的方块实体状态：世界 -> 方块位置 -> 状态
    private static final Map<ResourceKey<Level>, Map<BlockPos, TickingState>> tickingStates = new HashMap<>();

    // 假实体元数据（红/绿），由模板实体一次性构造，之后所有假实体复用
    private static DisplayData redData;
    private static DisplayData greenData;

    private TickingViewerCommand() {
        throw new AssertionError("no instances");
    }

    public static void register(final CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("ticking")
                .requires(listener -> listener.hasPermission(Permissions.COMMANDS_GAMEMASTER, "bukkit.command.ticking"))
                .executes(context -> execute(context.getSource(), Collections.singleton(context.getSource().getPlayerOrException())))
                .then(Commands.argument("targets", EntityArgument.players())
                        .requires(listener -> listener.hasPermission(Permissions.COMMANDS_GAMEMASTER, "bukkit.command.ticking.other"))
                        .executes(context -> execute(context.getSource(), EntityArgument.getPlayers(context, "targets")))
                )
        );
    }

    private static int execute(final CommandSourceStack sender, final Collection<ServerPlayer> targets) {
        for (final ServerPlayer player : targets) {
            final boolean enabled;
            final UUID uuid = player.getUUID();
            if (!observers.containsKey(uuid)) {
                observers.put(uuid, new Observer(player, Util.getMillis() + AUTO_DISABLE_MILLIS));
                enabled = true;
            } else {
                observers.remove(uuid);
                dropObserverDisplays(uuid, player);
                enabled = false;
            }
            final Component component = MiniMessage.miniMessage().deserialize("<green>[<aqua>豆渣子<green>] <gold>已<onoff>玩家 <target> 的方块实体刻监测.",
                    Placeholder.parsed("target", player.getGameProfile().name()),
                    Placeholder.parsed("onoff", enabled ? "<green>开启</green>" : "<red>关闭</red>"));
            sender.sendSuccess(() -> PaperAdventure.asVanilla(component), false);
        }
        return targets.size();
    }

    /**
     * 方块实体成功 ticking 一次时调用（{@code LevelChunk} 的方块实体刻钩子）。
     */
    public static void onBlockEntityTicking(final ServerLevel level, final BlockPos pos) {
        if (observers.isEmpty()) {
            return;
        }

        final Map<BlockPos, TickingState> levelStates = tickingStates.get(level.dimension());
        final TickingState existing = levelStates == null ? null : levelStates.get(pos);

        final long tick = MinecraftServer.getServer().getTickCount();
        final TickingState ticking;
        if (existing == null) {
            // 附近没有观测者时不创建状态；已有状态统一交给 tickEnd 回收。
            if (!hasNearbyObserver(level, pos)) {
                return;
            }
            ensureMetadata(level);
            ticking = new TickingState(level, pos.immutable());
            tickingStates.computeIfAbsent(level.dimension(), _ -> new HashMap<>()).put(ticking.pos, ticking);
        } else {
            ticking = existing;
        }

        // 只有紧邻的上一 tick 也 ticking 才算连续，否则重新从红色开始。
        ticking.green = ticking.lastTick == tick - 1L && !ticking.green;
        ticking.lastTick = tick;

        // 只遍历 /ticking 观测者（通常很少）；离开范围 / 切维度 / 退出的显示由 tickEnd 统一清理。
        for (final Observer observer : observers.values()) {
            final ServerPlayer player = observer.player();
            if (!isNear(player, level, pos)) {
                continue;
            }

            final FakeDisplay display = ticking.displays.get(player.getUUID());
            if (display == null) {
                // 新观测者：add + 完整 metadata（亮度/缩放/当前颜色）
                ticking.displays.put(player.getUUID(), spawn(player, ticking));
            } else {
                // 已有观测者：只发变化的玻璃方块状态
                send(player, new ClientboundSetEntityDataPacket(display.entityId(), ticking.blockStateMetadata()));
            }
        }
    }

    /**
     * 玩家退出时调用（{@code PlayerList#remove}）。
     */
    public static void onPlayerQuit(final ServerPlayer player) {
        if (observers.remove(player.getUUID()) != null) {
            // 连接即将关闭，无需再发移除包，只清理服务端状态。
            dropObserverDisplays(player.getUUID(), null);
        }
    }

    /**
     * 玩家重生 / 切换维度后调用：客户端会重建世界实体列表，旧的假实体已经不存在，
     * 因此只丢弃服务端追踪，等对应世界的方块实体下一次 ticking 时重新创建。
     */
    public static void onPlayerReset(final ServerPlayer player) {
        if (observers.containsKey(player.getUUID())) {
            dropObserverDisplays(player.getUUID(), null);
        }
    }

    /**
     * 每个服务器 tick 结束时调用（{@code MinecraftServer} 在 {@code tickChildren} 之后）。
     * 负责清理"这一 tick 没有 ticking"的方块实体的假实体。
     */
    public static void tickEnd() {
        final MinecraftServer server = MinecraftServer.getServer();
        if (observers.isEmpty()) {
            tickingStates.clear();
            return;
        }

        final long tick = server.getTickCount();

        // 刷新观测者实例（重生/重登可能更换 ServerPlayer 实例），移除离线观测者，并处理 10 分钟自动关闭。
        final long now = Util.getMillis();
        final Iterator<Map.Entry<UUID, Observer>> observerIterator = observers.entrySet().iterator();
        while (observerIterator.hasNext()) {
            final Map.Entry<UUID, Observer> entry = observerIterator.next();
            final Observer observer = entry.getValue();
            final ServerPlayer current = server.getPlayerList().getPlayer(entry.getKey());
            if (current == null) {
                observerIterator.remove();
                dropObserverDisplays(entry.getKey(), null);
                continue;
            }

            if (observer.expireAt() <= now) {
                // 开启满 10 分钟：自动关闭并清理该观测者的显示。
                observerIterator.remove();
                dropObserverDisplays(entry.getKey(), current);
                notifyAutoDisabled(current);
                continue;
            }

            if (current != observer.player()) {
                // 新实例的客户端已经重建实体列表，旧的假实体无需移除包。
                dropObserverDisplays(entry.getKey(), null);
                entry.setValue(new Observer(current, observer.expireAt()));
            }
        }

        if (observers.isEmpty()) {
            tickingStates.clear();
            return;
        }
        if (tickingStates.isEmpty()) {
            return;
        }

        // 同一 tick 内所有需要移除的假实体按观测者合并，最后每个观测者只发一个移除包。
        final Map<ServerPlayer, IntList> removals = new HashMap<>(2);
        final Iterator<Map.Entry<ResourceKey<Level>, Map<BlockPos, TickingState>>> levelIterator = tickingStates.entrySet().iterator();
        while (levelIterator.hasNext()) {
            final Map<BlockPos, TickingState> levelStates = levelIterator.next().getValue();
            final Iterator<TickingState> stateIterator = levelStates.values().iterator();
            while (stateIterator.hasNext()) {
                final TickingState ticking = stateIterator.next();
                if (ticking.lastTick != tick) {
                    // 本 tick 没有 ticking：被移除、区块不再 ticking、被保护跳过等，下一 tick 立即移除显示。
                    collectStateRemovals(removals, ticking);
                    stateIterator.remove();
                    continue;
                }

                final Iterator<Map.Entry<UUID, FakeDisplay>> displayIterator = ticking.displays.entrySet().iterator();
                while (displayIterator.hasNext()) {
                    final Map.Entry<UUID, FakeDisplay> entry = displayIterator.next();
                    final Observer observer = observers.get(entry.getKey());
                    if (observer == null) {
                        displayIterator.remove();
                        continue;
                    }
                    final ServerPlayer player = observer.player();
                    if (player.level() != ticking.level) {
                        // 跨维度：客户端已重建实体列表，丢弃追踪即可。
                        displayIterator.remove();
                        continue;
                    }
                    if (!isNear(player, ticking.level, ticking.pos)) {
                        addRemoval(removals, player, entry.getValue());
                        displayIterator.remove();
                    }
                }

                if (ticking.displays.isEmpty()) {
                    // 附近没有任何观测者，回收状态。
                    stateIterator.remove();
                }
            }
            if (levelStates.isEmpty()) {
                levelIterator.remove();
            }
        }
        sendRemovals(removals);
    }

    private static void notifyAutoDisabled(final ServerPlayer player) {
        player.getBukkitEntity().sendMessage(MiniMessage.miniMessage().deserialize("<green>[<aqua>豆渣子<green>] <gold>方块实体刻监测已自动关闭."));
    }

    private static boolean hasNearbyObserver(final ServerLevel level, final BlockPos pos) {
        for (final Observer observer : observers.values()) {
            if (isNear(observer.player(), level, pos)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isNear(final ServerPlayer observer, final ServerLevel level, final BlockPos pos) {
        return observer.level() == level
                && observer.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= VIEW_DISTANCE_SQR;
    }

    private static FakeDisplay spawn(final ServerPlayer observer, final TickingState ticking) {
        final int entityId = Entity.nextEntityId();
        final UUID uuid = UUID.randomUUID();
        final BlockPos pos = ticking.pos;
        send(observer, new ClientboundAddEntityPacket(
                entityId,
                uuid,
                pos.getX(), pos.getY(), pos.getZ(),
                0.0F, 0.0F,
                EntityType.BLOCK_DISPLAY,
                0,
                Vec3.ZERO,
                0.0
        ));
        send(observer, new ClientboundSetEntityDataPacket(entityId, ticking.metadata()));
        return new FakeDisplay(entityId);
    }

    private static void send(final ServerPlayer observer, final Packet<?> packet) {
        observer.connection.send(packet);
    }

    private static void ensureMetadata(final ServerLevel level) {
        if (redData != null && greenData != null) {
            return;
        }
        redData = createMetadata(level, Blocks.RED_STAINED_GLASS.defaultBlockState());
        greenData = createMetadata(level, Blocks.GREEN_STAINED_GLASS.defaultBlockState());
    }

    private static DisplayData createMetadata(final ServerLevel level, final BlockState blockState) {
        final Display.BlockDisplay template = new Display.BlockDisplay(EntityType.BLOCK_DISPLAY, level);
        // 先只设置方块状态并捕获它：packDirty 此时只会包含 block_state 一项
        template.setBlockState(blockState);
        final List<SynchedEntityData.DataValue<?>> blockStateData = template.getEntityData().packDirty();
        template.setBrightnessOverride(Brightness.FULL_BRIGHT);
        // 稍微放大一点，避免和真实方块表面 z-fighting
        template.setTransformation(new Transformation(
                new Vector3f(-0.005F, -0.005F, -0.005F),
                new Quaternionf(),
                new Vector3f(1.01F, 1.01F, 1.01F),
                new Quaternionf()));
        final List<SynchedEntityData.DataValue<?>> fullData = template.getEntityData().getNonDefaultValues();
        return new DisplayData(fullData, blockStateData);
    }

    /**
     * 把一个状态的假实体按观测者合并进待移除表，并清空状态里的显示记录。
     * 调用方负责在合适的时候调用 {@link #sendRemovals(Map)}。
     */
    private static void collectStateRemovals(final Map<ServerPlayer, IntList> removals, final TickingState ticking) {
        for (final Map.Entry<UUID, FakeDisplay> entry : ticking.displays.entrySet()) {
            final Observer observer = observers.get(entry.getKey());
            if (observer != null) {
                addRemoval(removals, observer.player(), entry.getValue());
            }
        }
        ticking.displays.clear();
    }

    private static void addRemoval(final Map<ServerPlayer, IntList> removals, final ServerPlayer observer, final FakeDisplay display) {
        removals.computeIfAbsent(observer, _ -> new IntArrayList()).add(display.entityId());
    }

    private static void sendRemovals(final Map<ServerPlayer, IntList> removals) {
        if (removals.isEmpty()) {
            return;
        }
        for (final Map.Entry<ServerPlayer, IntList> entry : removals.entrySet()) {
            send(entry.getKey(), new ClientboundRemoveEntitiesPacket(entry.getValue()));
        }
    }

    private static void dropObserverDisplays(final UUID uuid, final ServerPlayer notify) {
        IntList ids = null;
        final Iterator<Map.Entry<ResourceKey<Level>, Map<BlockPos, TickingState>>> levelIterator = tickingStates.entrySet().iterator();
        while (levelIterator.hasNext()) {
            final Map<BlockPos, TickingState> levelStates = levelIterator.next().getValue();
            final Iterator<TickingState> stateIterator = levelStates.values().iterator();
            while (stateIterator.hasNext()) {
                final TickingState ticking = stateIterator.next();
                final FakeDisplay display = ticking.displays.remove(uuid);
                if (display != null && notify != null) {
                    if (ids == null) {
                        ids = new IntArrayList();
                    }
                    ids.add(display.entityId());
                }
                if (ticking.displays.isEmpty()) {
                    stateIterator.remove();
                }
            }
            if (levelStates.isEmpty()) {
                levelIterator.remove();
            }
        }
        if (ids != null) {
            send(notify, new ClientboundRemoveEntitiesPacket(ids));
        }
    }

    private static final class TickingState {
        private final ServerLevel level;
        private final BlockPos pos;
        private final Map<UUID, FakeDisplay> displays = new HashMap<>(2);

        private long lastTick = Long.MIN_VALUE;
        private boolean green;

        private TickingState(final ServerLevel level, final BlockPos pos) {
            this.level = level;
            this.pos = pos;
        }

        private List<SynchedEntityData.DataValue<?>> metadata() {
            return (this.green ? greenData : redData).full();
        }

        private List<SynchedEntityData.DataValue<?>> blockStateMetadata() {
            return (this.green ? greenData : redData).blockState();
        }
    }

    private record Observer(ServerPlayer player, long expireAt) {
    }

    private record DisplayData(List<SynchedEntityData.DataValue<?>> full, List<SynchedEntityData.DataValue<?>> blockState) {
    }

    private record FakeDisplay(int entityId) {
    }
}
