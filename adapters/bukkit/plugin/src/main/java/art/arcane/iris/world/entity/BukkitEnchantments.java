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
import art.arcane.volmlib.util.math.RNG;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.Locale;

/**
 * Applies pack {@link IrisEnchantment}s to Bukkit item meta.
 */
public final class BukkitEnchantments {
    private BukkitEnchantments() {
    }

    public static void apply(IrisEnchantment enchantment, RNG rng, ItemMeta meta) {
        try {
            Enchantment enchant = resolve(enchantment);
            if (enchant == null) {
                IrisLogging.warn("Unknown Enchantment: " + enchantment.getEnchantment());
                return;
            }
            if (rng.nextDouble() < enchantment.getChance()) {
                if (meta instanceof EnchantmentStorageMeta) {
                    ((EnchantmentStorageMeta) meta).addStoredEnchant(enchant, enchantment.getLevel(rng), true);
                    return;
                }
                meta.addEnchant(enchant, enchantment.getLevel(rng), true);
            }
        } catch (Exception e) {
            IrisLogging.reportError(e);

        }
    }

    /**
     * Resolves the authored key against the live enchantment registry. Accepts a bare path
     * ({@code sharpness}) or a full namespaced key ({@code mymod:vorpal}) - parity with the modded resolver.
     */
    // Spigot has no replacement for this Paper-deprecated API.
    @SuppressWarnings("deprecation")
    private static Enchantment resolve(IrisEnchantment enchantment) {
        String raw = enchantment.getEnchantment();
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim().toLowerCase(Locale.ROOT).replace(' ', '_');
        NamespacedKey key = value.indexOf(':') >= 0 ? NamespacedKey.fromString(value) : NamespacedKey.minecraft(value);
        return key == null ? null : Registry.ENCHANTMENT.get(key);
    }
}
