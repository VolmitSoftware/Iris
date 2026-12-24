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
package art.arcane.iris.probe;

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.structure.layout.LayoutBounds;
import art.arcane.iris.structure.layout.SiteDrawing;
import art.arcane.iris.studio.map.SheetRenderer;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Pictures of single rooms and corridors under the ground: cut open from outside, and as one sees them walking in. */
final class PlaceViews {
    private static final double EYES = 1.62D;
    /** How far beyond a room one sees through its doors. */
    private static final int BEYOND = 14;
    private static final double LOOK_DOWN = 4D;

    private final SheetRenderer renderer;
    private final SheetLand land;
    private final int size;

    PlaceViews(SheetRenderer renderer, SheetLand land, int size) {
        this.renderer = renderer;
        this.land = land;
        this.size = size;
    }

    /** Whether the names, comma separated, ask for the place; {@code all} asks for every one and null for none. */
    static boolean isAsked(SiteDrawing.Place place, String rooms, String corridors) {
        String names = place.passage() ? corridors : rooms;
        String name = " " + place.name().toLowerCase(Locale.ROOT) + " ";
        return names != null && Arrays.stream(names.split(",")).map(word -> word.trim().toLowerCase(Locale.ROOT)).anyMatch(word -> word.equals("all") || name.contains(" " + word + " "));
    }

    List<BufferedImage> draw(String label, SiteDrawing.Place place) {
        List<BufferedImage> pictures = new ArrayList<>();
        Map<IrisBlockVector, NativeBlockState> open = land.cutOpen(place.columns(), place.minY(), place.maxY());
        pictures.add(renderer.draw(List.of(new SheetRenderer.Cell(label + ": " + place.name() + ", cut open", open)), 1, size,
                Double.parseDouble(System.getProperty("sheet.yaw", "38")), Double.parseDouble(System.getProperty("sheet.roomPitch", "42"))));
        LayoutBounds columns = place.columns().grown(BEYOND);
        Map<IrisBlockVector, NativeBlockState> around = land.around(columns, place.minY() - BEYOND, place.maxY() + BEYOND);
        double yaw = Math.toDegrees(Math.atan2(place.look().stepX(), place.look().stepZ()));
        double eyeX = place.x() + 0.5 - 0.4 * place.look().stepX();
        double eyeZ = place.z() + 0.5 - 0.4 * place.look().stepZ();
        pictures.add(renderer.look(new SheetRenderer.Cell("walking in", around), eyeX, place.floor() + 1 + EYES, eyeZ, yaw, LOOK_DOWN, size * 3 / 2, size));
        if (!place.passage()) {
            pictures.add(corner(place, around));
        }
        return pictures;
    }

    /** The room seen from under its ceiling in the corner one walks toward, back to the way in and down. */
    private BufferedImage corner(SiteDrawing.Place place, Map<IrisBlockVector, NativeBlockState> around) {
        LayoutBounds inside = place.columns().grown(-2);
        double middleX = (inside.minX() + inside.maxX() + 1) / 2D;
        double middleZ = (inside.minZ() + inside.maxZ() + 1) / 2D;
        int highest = place.maxY() - 2;
        double eyeX = middleX;
        double eyeZ = middleZ;
        double farthest = 0;
        for (int x = inside.minX(); x <= inside.maxX(); x++) {
            for (int z = inside.minZ(); z <= inside.maxZ(); z++) {
                double away = (x + 0.5 - middleX) * place.look().stepX() + (z + 0.5 - middleZ) * place.look().stepZ() + 0.7 * Math.abs((x + 0.5 - middleX) * place.look().stepZ() - (z + 0.5 - middleZ) * place.look().stepX());
                for (int y = Math.min(highest, place.floor() + 9); y > place.floor() + 2; y--) {
                    if (land.get(x, y, z).isAir() && land.get(x, y - 1, z).isAir() && away > farthest) {
                        farthest = away;
                        eyeX = x + 0.5;
                        eyeZ = z + 0.5;
                        highest = y;
                    }
                }
            }
        }
        double yaw = Math.toDegrees(Math.atan2(middleX - eyeX, middleZ - eyeZ));
        return renderer.look(new SheetRenderer.Cell("from the far corner", around), eyeX, highest, eyeZ, yaw, 26, size * 3 / 2, size);
    }
}
