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

package art.arcane.iris.pack.datapack;

import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.validation.KeyStatus;
import art.arcane.iris.world.loot.IrisLootTable;
import art.arcane.iris.world.loot.MinecraftLootTable;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.function.Predicate;

/** Puts the loot tables of a pack into the datapack, where containers find them by key. */
public final class LootTableInstaller {
    private static final Path NAMESPACE = Path.of("data", "iris");

    private LootTableInstaller() {
    }

    /** The pack of a world comes after the installed one and wins over it. */
    public static void install(IrisDimension dimension, IrisData data, Collection<File> datapackRoots, IDataFixer fixer,
                               Predicate<String> items) throws IOException {
        String[] keys = data.getLootLoader().getPossibleKeys();
        if (keys == null) {
            return;
        }
        for (String key : keys) {
            IrisLootTable table = data.getLootLoader().load(key);
            if (table == null || table.isCompatExcluded()) {
                continue;
            }
            String id = MinecraftLootTable.id(dimension.getLoadKey(), key);
            String json = MinecraftLootTable.obstacle(table, items) == null
                    ? fixer.fixLootTable(MinecraftLootTable.write(table, items,
                    name -> data.getContentGate().enchantment(name) != KeyStatus.MISSING)).toString() : null;
            for (File root : datapackRoots) {
                Path output = output(root.toPath(), fixer.lootFolder(), id);
                if (json == null) {
                    Files.deleteIfExists(output);
                    continue;
                }
                Files.createDirectories(output.getParent());
                Files.writeString(output, json, StandardCharsets.UTF_8);
            }
        }
    }

    /** @param file a path inside a datapack */
    public static boolean isLootTable(Path file) {
        return file.startsWith(NAMESPACE.resolve("loot_table")) || file.startsWith(NAMESPACE.resolve("loot_tables"));
    }

    private static Path output(Path datapackRoot, String folder, String id) {
        return datapackRoot.resolve(NAMESPACE).resolve(folder).resolve(id.substring(id.indexOf(':') + 1) + ".json");
    }
}
