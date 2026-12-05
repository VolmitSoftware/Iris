/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */package art.arcane.iris.world.entity;

import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.loot.IrisItemRecipe;
import art.arcane.volmlib.util.math.RNG;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attributable;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.attribute.AttributeModifier.Operation;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Applies pack {@link IrisAttributeModifier}s to Bukkit items and entities.
 */
public final class BukkitAttributes {
    private static final Set<String> WARNED_ATTRIBUTES = ConcurrentHashMap.newKeySet();

    private BukkitAttributes() {
    }

    /**
     * Applies one rolled attribute of a loot entry when its chance roll passes.
     */
    public static void apply(IrisItemRecipe recipe, IrisItemRecipe.AttributeRecipe attribute, ItemMeta meta) {
        if (recipe.chance() < attribute.chance()) {
            Attribute resolved = resolveAttribute(attribute.modifier());
            if (resolved == null) {
                return;
            }
            meta.addAttributeModifier(resolved, createModifier(attribute));
        }
    }

    public static void apply(IrisAttributeModifier modifier, RNG rng, Attributable entity) {
        if (rng.nextDouble() < modifier.getChance()) {
            Attribute resolved = resolveAttribute(modifier);
            if (resolved == null) {
                return;
            }
            entity.getAttribute(resolved).addModifier(createModifier(new IrisItemRecipe.AttributeRecipe(modifier, rng)));
        }
    }

    private static Attribute resolveAttribute(IrisAttributeModifier modifier) {
        String attribute = modifier.getAttribute();
        if (attribute == null || attribute.isBlank()) {
            return null;
        }
        String value = attribute.trim().toLowerCase(Locale.ROOT);
        Attribute resolved;
        if (value.contains(":")) {
            NamespacedKey key = NamespacedKey.fromString(value);
            resolved = key == null ? null : Registry.ATTRIBUTE.get(key);
        } else {
            resolved = Registry.ATTRIBUTE.get(NamespacedKey.minecraft(value));
            if (resolved == null && value.startsWith("generic_")) {
                resolved = Registry.ATTRIBUTE.get(NamespacedKey.minecraft(value.substring("generic_".length())));
            }
            if (resolved == null && value.startsWith("generic.")) {
                resolved = Registry.ATTRIBUTE.get(NamespacedKey.minecraft(value.substring("generic.".length())));
            }
        }
        if (resolved == null && WARNED_ATTRIBUTES.add(value)) {
            IrisLogging.warn("Unknown attribute '" + attribute + "' in attribute-modifier '" + modifier.getName() + "'");
        }
        return resolved;
    }

    private static Operation resolveOperation(IrisAttributeModifier modifier) {
        String operation = modifier.getOperation();
        if (operation == null || operation.isBlank()) {
            return Operation.ADD_NUMBER;
        }
        try {
            return Operation.valueOf(operation.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return Operation.ADD_NUMBER;
        }
    }

    static AttributeModifier createModifier(IrisItemRecipe.AttributeRecipe attribute) {
        NamespacedKey key = NamespacedKey.minecraft(attribute.key());
        return new AttributeModifier(key, attribute.amount(), resolveOperation(attribute.modifier()), EquipmentSlotGroup.ANY);
    }
}
