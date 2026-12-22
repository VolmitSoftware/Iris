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

package art.arcane.iris.pack.schema;

import art.arcane.iris.generation.decoration.tree.IrisTree;
import art.arcane.iris.generation.mantle.ComponentFlag;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.schema.annotation.StringOptions;
import art.arcane.iris.world.entity.IrisAttributeModifier;
import art.arcane.iris.world.entity.IrisEntity;
import art.arcane.iris.world.loot.IrisLoot;
import org.bukkit.DyeColor;
import org.bukkit.TreeType;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Panda;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.inventory.ItemFlag;
import org.junit.Test;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;

public class StringOptionsBukkitTest {
    /** Tree types newer than the Bukkit API these tests compile against. */
    private static final Set<String> NEWER_TREE_TYPES = Set.of("RED_POPLAR", "ORANGE_POPLAR", "YELLOW_POPLAR");

    @Test
    public void listsNameEveryBukkitConstant() throws ReflectiveOperationException {
        assertEquals(names(DyeColor.values()), options(IrisLoot.class, "dyeColor"));
        assertEquals(names(ItemFlag.values()), options(IrisLoot.class, "itemFlags"));
        assertEquals(names(CreatureSpawnEvent.SpawnReason.values()), options(IrisEntity.class, "reason"));
        assertEquals(names(Panda.Gene.values()), options(IrisEntity.class, "pandaMainGene"));
        assertEquals(names(Panda.Gene.values()), options(IrisEntity.class, "pandaHiddenGene"));
        assertEquals(names(AttributeModifier.Operation.values()), options(IrisAttributeModifier.class, "operation"));
    }

    @Test
    public void treeTypesNameEveryBukkitConstantAndTheNewerOnes() throws ReflectiveOperationException {
        Set<String> expected = names(TreeType.values());
        expected.addAll(NEWER_TREE_TYPES);

        assertEquals(expected, options(IrisTree.class, "treeTypes"));
    }

    @Test
    public void disabledComponentsNameEveryComponentFlag() throws Exception {
        assertEquals(componentFlags(), options(IrisDimension.class, "disabledComponents"));
    }

    private static Set<String> componentFlags() throws IOException, URISyntaxException, ClassNotFoundException {
        Set<String> flags = new TreeSet<>();
        Path packageFolder = Path.of(ComponentFlag.class.getResource("ComponentFlag.class").toURI()).getParent();
        try (Stream<Path> files = Files.list(packageFolder)) {
            for (Path file : files.filter((Path path) -> path.toString().endsWith(".class")).toList()) {
                String name = file.getFileName().toString().replace(".class", "");
                Class<?> type = Class.forName(ComponentFlag.class.getPackageName() + "." + name, false, ComponentFlag.class.getClassLoader());
                ComponentFlag flag = type.getDeclaredAnnotation(ComponentFlag.class);
                if (flag != null) {
                    flags.add(flag.value().name());
                }
            }
        }
        return flags;
    }

    private static Set<String> options(Class<?> type, String field) throws ReflectiveOperationException {
        List<String> values = List.of(type.getDeclaredField(field).getAnnotation(StringOptions.class).value());
        Set<String> unique = new TreeSet<>(values);
        assertEquals(field + " repeats a value", values.size(), unique.size());
        return unique;
    }

    private static Set<String> names(Enum<?>[] constants) {
        return new TreeSet<>(Arrays.stream(constants).map((Enum<?> constant) -> constant.name()).toList());
    }
}
