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

package art.arcane.iris.probe.studio;

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.probe.StudioBlocks;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Writes every variant of a pack object as text for Iris Studio: pack folder, object key, output file.
 */
public final class StudioObjects {
    static final Comparator<IrisBlockVector> DRAW_ORDER = Comparator.comparingInt(IrisBlockVector::getBlockY)
            .thenComparingInt(position -> position.getBlockX() + position.getBlockZ())
            .thenComparingInt(IrisBlockVector::getBlockX);

    private StudioObjects() {
    }

    public static void main(String[] args) {
        try {
            StudioPlatform.bind(Path.of(".").toAbsolutePath());
            StudioBlocks.load(Path.of(args[0]));
            IrisData pack = IrisData.get(new File(args[0]));
            try (BufferedWriter out = Files.newBufferedWriter(Path.of(args[2]))) {
                write(pack, args[1], out);
            } finally {
                pack.close();
            }
        } catch (Throwable error) {
            error.printStackTrace();
            System.exit(1);
        }
        System.exit(0);
    }

    private static void write(IrisData pack, String key, BufferedWriter out) throws IOException {
        List<IrisObject> variants = pack.objectVariants(key);
        if (variants.isEmpty()) {
            throw new IOException("No loadable model for " + key);
        }
        for (IrisObject variant : variants) {
            out.write("variant\n");
            List<IrisBlockVector> positions = new ArrayList<>();
            variant.getBlocks().keys().forEach(positions::add);
            positions.sort(DRAW_ORDER);
            for (IrisBlockVector position : positions) {
                NativeBlockState block = variant.getBlocks().get(position);
                if (!block.isAir()) {
                    out.write(position.getBlockX() + " " + position.getBlockY() + " " + position.getBlockZ() + " " + block.key() + "\n");
                }
            }
        }
    }
}
