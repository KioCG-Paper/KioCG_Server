package com.kiocg.world;

import net.minecraft.world.item.ItemStack;

import java.util.List;

public interface CachedContainer {
    int STATE_DIRTY = 0;
    int STATE_EMPTY = 1;
    int STATE_HAS_ITEMS = 2;
    int STATE_FULL = 3;

    List<ItemStack> getContents();

    int getContentCacheState();

    void setContentCacheState(int state);

    /**
     * 判断容器是否为空
     *
     * @return true 表示容器一定为空，false 表示不保证为空（可能为空也可能有东西）
     */
    default boolean isContainerEmptyCached() {
        return this.getContentCacheState() == STATE_EMPTY;
    }

    /**
     * 判断容器是否为满
     *
     * @return true 表示容器一定为满，false 表示不保证为满（可能为满也可能有空位）
     */
    default boolean isContainerFullCached() {
        return this.getContentCacheState() == STATE_FULL;
    }

    default void invalidateContentCache() {
        this.setContentCacheState(STATE_DIRTY);
    }

    default void updateContentCache() {
        if (this.getContentCacheState() != STATE_DIRTY) return;
        this.setContentCacheState(getFullState(this));
    }

    static int getFullState(final CachedContainer container) {
        final List<ItemStack> containerItems = container.getContents();

        boolean empty = true;
        boolean full = true;

        for (int i = 0, len = containerItems.size(); i < len; ++i) {
            final ItemStack stack = containerItems.get(i);
            if (stack.isEmpty()) {
                full = false;
                continue;
            }

            if (!full) {
                // can't be full
                return STATE_HAS_ITEMS;
            }

            empty = false;

            if (stack.getCount() < stack.getMaxStackSize()) { // KioCG - optimize block entity: != → <
                // can't be full or empty
                return STATE_HAS_ITEMS;
            }
        }

        return empty ? STATE_EMPTY : (full ? STATE_FULL : STATE_HAS_ITEMS);
    }
}
