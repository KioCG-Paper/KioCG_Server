package com.kiocg.world.item.enchantment;

import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.functions.SmeltItemFunction;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Optional;

public class Blazing {
    private static final SmeltItemFunction SMELT_ITEM_FUNCTION = new SmeltItemFunction(Optional.empty(), true);

    private static final Registry<Enchantment> ENCHANTMENT = MinecraftServer.getServer().registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
    private static final Identifier KEY_BLAZING = Identifier.fromNamespaceAndPath(Identifier.KIOCG_NAMESPACE, "blazing");
    private static final Holder.@Nullable Reference<Enchantment> BLAZING;

    static {
        BLAZING = ENCHANTMENT.get(KEY_BLAZING).orElse(null);
    }

    public static List<ItemStack> onGetDrops(final List<ItemStack> drops, final BlockState state, final LootParams.Builder params) {
        if (BLAZING == null) return drops;
        if (drops.isEmpty()) return drops;

        ItemInstance tool = params.getOptionalParameter(LootContextParams.TOOL);
        if (tool instanceof ItemStack itemStack) {
            int blazingLevel = EnchantmentHelper.getItemEnchantmentLevel(BLAZING, tool);
            if (blazingLevel > 0) {
                if (itemStack.isCorrectToolForDrops(state)) {
                    drops.replaceAll(drop -> SMELT_ITEM_FUNCTION.run(drop, params.getLevel()));
                }
            }
        }

        return drops;
    }
}
