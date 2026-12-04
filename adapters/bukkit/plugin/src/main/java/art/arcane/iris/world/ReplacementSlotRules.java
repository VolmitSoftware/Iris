/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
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

package art.arcane.iris.world;

import art.arcane.iris.world.ExactWorldSlotPathPolicy.SlotKind;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import java.io.IOException;
import java.util.Locale;
import java.util.Objects;

/** The world-slot rules a replacement must satisfy before it is staged and after it loads. */
final class ReplacementSlotRules {
    private ReplacementSlotRules() {
    }

    static void requireCompatibleEnvironment(SlotKind slotKind, IrisEnvironment environment) {
        IrisEnvironment expected = switch (slotKind) {
            case VANILLA_OVERWORLD -> IrisEnvironment.NORMAL;
            case VANILLA_NETHER -> IrisEnvironment.NETHER;
            case VANILLA_END -> IrisEnvironment.THE_END;
            case IRIS_MANAGED -> null;
        };
        if (expected != null && environment != expected) {
            throw new IllegalArgumentException("The " + slotKind.name().toLowerCase(Locale.ENGLISH)
                    + " slot requires a pack environment of " + expected.name() + ".");
        }
    }

    static void requireVanillaSlotEnabled(SlotKind slotKind, boolean allowNether, boolean allowEnd)
            throws IOException {
        if (slotKind == SlotKind.VANILLA_NETHER && !allowNether) {
            throw new IOException("allow-nether must be true before the vanilla Nether can be replaced.");
        }
        if (slotKind == SlotKind.VANILLA_END && !allowEnd) {
            throw new IOException("Bukkit allow-end must be true before the vanilla End can be replaced.");
        }
    }

    static World.Environment expectedEnvironment(WorldSlotKey worldKey) {
        if (WorldSlotKey.minecraft("overworld").equals(worldKey)) {
            return World.Environment.NORMAL;
        }
        if (WorldSlotKey.minecraft("the_nether").equals(worldKey)) {
            return World.Environment.NETHER;
        }
        if (WorldSlotKey.minecraft("the_end").equals(worldKey)) {
            return World.Environment.THE_END;
        }
        return null;
    }

    static WorldSlotKey toWorldSlotKey(NamespacedKey worldKey) {
        NamespacedKey requiredWorldKey = Objects.requireNonNull(worldKey, "worldKey");
        return new WorldSlotKey(requiredWorldKey.getNamespace(), requiredWorldKey.getKey());
    }

    static NamespacedKey toNamespacedKey(WorldSlotKey worldKey) {
        WorldSlotKey requiredWorldKey = Objects.requireNonNull(worldKey, "worldKey");
        return new NamespacedKey(requiredWorldKey.namespace(), requiredWorldKey.key());
    }
}
