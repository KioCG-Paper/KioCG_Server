package com.kiocg.server.level;

import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;

import java.util.Collection;
import java.util.List;

public final class EntityHealthHiding {
    private EntityHealthHiding() {
    }

    public static boolean isVisibleTo(final ServerPlayer receiver, final Entity entity) {
        return receiver == entity || receiver.getVehicle() == entity;
    }

    public static boolean isHidingApplicable(final Entity entity) {
        return entity instanceof LivingEntity livingEntity && livingEntity.isAlive();
    }

    public static void filterEntityData(final List<SynchedEntityData.DataValue<?>> values) {
        values.removeIf(value -> value.id() == LivingEntity.DATA_HEALTH_ID.id());
    }

    public static void filterAttributes(final Collection<AttributeInstance> attributes) {
        attributes.removeIf(attribute -> attribute.getAttribute() == Attributes.MAX_HEALTH);
    }

    public static void syncVehicleHealth(final ServerPlayer rider, final LivingEntity mount, final boolean hiding) {
        final double maxHealth;
        final double health;

        if (hiding) {
            if (!mount.isAlive()) return;
            maxHealth = defaultMaxHealth(mount);
            health = maxHealth;
        } else {
            maxHealth = mount.getMaxHealth();
            health = mount.getHealth();
        }

        rider.connection.send(new ClientboundUpdateAttributesPacket(mount.getId(), List.of(maxHealthAttribute(maxHealth))));
        rider.connection.send(new ClientboundSetEntityDataPacket(mount.getId(), List.of(SynchedEntityData.DataValue.create(LivingEntity.DATA_HEALTH_ID, (float) health))));
    }

    @SuppressWarnings("unchecked")
    private static double defaultMaxHealth(final LivingEntity entity) {
        final EntityType<? extends LivingEntity> type = (EntityType<? extends LivingEntity>) entity.getType();
        return DefaultAttributes.hasSupplier(type) ? DefaultAttributes.getSupplier(type).getBaseValue(Attributes.MAX_HEALTH) : 20.0;
    }

    private static AttributeInstance maxHealthAttribute(final double baseValue) {
        final AttributeInstance attribute = new AttributeInstance(Attributes.MAX_HEALTH, _ -> {
        });
        attribute.setBaseValue(baseValue);
        return attribute;
    }
}
