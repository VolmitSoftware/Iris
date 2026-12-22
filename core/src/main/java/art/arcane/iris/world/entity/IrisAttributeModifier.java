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
 */

package art.arcane.iris.world.entity;

import art.arcane.volmlib.util.documentation.Description;
import art.arcane.iris.pack.schema.annotation.FreeText;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.RegistryKey;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.iris.pack.schema.annotation.StringOptions;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.util.math.RNG;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;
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

@Snippet("attribute-modifier")
@Accessors(chain = true)
@AllArgsConstructor
@NoArgsConstructor
@Description("Represents an attribute modifier for an item or an entity. This allows you to create modifications to basic game attributes such as MAX_HEALTH or ARMOR_VALUE.")
@Data
public class IrisAttributeModifier {
    private static final Set<String> WARNED_ATTRIBUTES = ConcurrentHashMap.newKeySet();

    @Required
    @RegistryKey("attribute")
    @Description("The Attribute type key such as max_health or minecraft:armor. This type is pulled from the game attributes. Zombie & Horse attributes will not work on non-zombie/horse entities.\nUsing an attribute on an item will have affects when held, or worn. There is no way to specify further granularity as the game picks this depending on the item type.")
    private String attribute = null;

    @MinNumber(2)
    @Required
    @FreeText
    @Description("The Attribute Name is used internally only for the game. This value should be unique to all other attributes applied to this item/entity. It is not shown in game.")
    private String name = "";

    @StringOptions({"ADD_NUMBER", "ADD_SCALAR", "MULTIPLY_SCALAR_1"})
    @Description("The application operation: ADD_NUMBER (default), ADD_SCALAR or MULTIPLY_SCALAR_1. Add Number adds to the default value. \nAdd scalar_1 will multiply by 1 for example if the health is 20 and you multiply_scalar_1 by 0.5, the health will result in 30, not 10. Use negative values to achieve that.")
    private String operation = "ADD_NUMBER";

    @Description("Minimum amount for this modifier. Iris randomly chooses an amount, this is the minimum it can choose randomly for this attribute.")
    private double minAmount = 1;

    @Description("Maximum amount for this modifier Iris randomly chooses an amount, this is the maximum it can choose randomly for this attribute.")
    private double maxAmount = 1;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("The chance that this attribute is applied (0 to 1). If the chance is 0.5 (50%), then Iris will only apply this attribute 50% of the time.")
    private double chance = 1;

    public void apply(RNG rng, ItemMeta meta) {
        if (rng.nextDouble() < getChance()) {
            Attribute resolved = resolveAttribute();
            if (resolved == null) {
                return;
            }
            meta.addAttributeModifier(resolved, createModifier(rng));
        }
    }

    public void apply(RNG rng, Attributable meta) {
        if (rng.nextDouble() < getChance()) {
            Attribute resolved = resolveAttribute();
            if (resolved == null) {
                return;
            }
            meta.getAttribute(resolved).addModifier(createModifier(rng));
        }
    }

    public double getAmount(RNG rng) {
        return rng.d(getMinAmount(), getMaxAmount());
    }

    private Attribute resolveAttribute() {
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
            IrisLogging.warn("Unknown attribute '" + attribute + "' in attribute-modifier '" + name + "'");
        }
        return resolved;
    }

    private Operation resolveOperation() {
        if (operation == null || operation.isBlank()) {
            return Operation.ADD_NUMBER;
        }
        try {
            return Operation.valueOf(operation.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return Operation.ADD_NUMBER;
        }
    }

    AttributeModifier createModifier(RNG rng) {
        NamespacedKey key = NamespacedKey.minecraft(generateModifierKey(rng));
        return new AttributeModifier(key, getAmount(rng), resolveOperation(), EquipmentSlotGroup.ANY);
    }

    private String generateModifierKey(RNG rng) {
        String source = getName() == null ? "modifier" : getName();
        String normalized = source.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9/._-]", "_");
        if (normalized.isBlank()) {
            normalized = "modifier";
        }
        if (normalized.length() > 32) {
            normalized = normalized.substring(0, 32);
        }
        String random = Long.toUnsignedString(rng.nextLong(), 16)
                + "_" + Long.toUnsignedString(rng.nextLong(), 16);
        return normalized + "_" + random;
    }
}
