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
package art.arcane.iris.generation.procedural.built;

/**
 * A small roof that runs around walls and slopes away from them, as between the floors of a pagoda. It is as many blocks
 * high as it reaches out; where its corners curl up they rise higher.
 */
final class RoofSkirt implements RoofVolume.Shell {
    private static final double SLOPE = 0.75;
    private static final double EAVE = 0.3;
    private static final double THICK = 0.5;
    private static final double BEYOND = 1.3;

    private final RoofVolume.Columns walls;
    private final BuildBox around;
    private final int y;
    private final int reach;
    private final double sweep;

    /**
     * @param around the box of the walls
     * @param y      the row its eaves are in
     */
    private RoofSkirt(RoofVolume.Columns walls, BuildBox around, int y, int reach, int sweep) {
        this.walls = walls;
        this.around = around;
        this.y = y;
        this.reach = reach;
        this.sweep = Math.min(sweep, reach + 1);
    }

    /**
     * Draws a roof around walls of any plan.
     *
     * @param plot   what it may not leave
     * @param walls  the columns of the house, walls and rooms
     * @param around the box of those columns
     * @param y      the row its eaves are in; it meets the walls {@code reach - 1} rows higher
     * @param reach  how many blocks it reaches out
     * @param look   the roof of the house, whose sweep and lanterns it takes
     * @param taken  what stands in its way, such as a porch
     * @return the height of its highest block
     */
    static int draw(Mason mason, BuildBox plot, RoofVolume.Columns walls, BuildBox around, int y, int reach, RoofStyle look, RoofDrawing.Taken taken) {
        RoofSkirt skirt = new RoofSkirt(walls, around, y, reach, look.curves().sweep());
        RoofVolume volume = new RoofVolume(plot, walls, Integer.MAX_VALUE / 4);
        volume.fillShell(around.grown(reach), skirt);
        volume.join();
        int[] highest = {y};
        volume.eachBlock((x, blockY, z, shape) -> {
            if (!taken.at(x, blockY, z)) {
                mason.put(x, blockY, z, skirt.away(x + 0.5, z + 0.5) > reach - 1 ? BuildRole.TRIM : BuildRole.ROOF, shape);
                highest[0] = Math.max(highest[0], blockY);
            }
        });
        if (look.ornaments().lanterns()) {
            skirt.hangLanterns(mason, taken);
        }
        return highest[0];
    }

    private void hangLanterns(Mason mason, RoofDrawing.Taken taken) {
        int out = Math.max(1, reach - 1);
        for (int corner = 0; corner < 4; corner++) {
            boolean east = (corner & 1) == 1;
            boolean south = (corner & 2) == 2;
            if (!walls.at(east ? around.maxX() : around.minX(), south ? around.maxZ() : around.minZ())) {
                continue;
            }
            int x = east ? around.maxX() + out : around.minX() - out;
            int z = south ? around.maxZ() + out : around.minZ() - out;
            int at = y - 1;
            while (at < y + reach + sweep && !mason.has(x, at, z)) {
                at++;
            }
            if (mason.has(x, at, z) && !mason.has(x, at - 1, z) && !taken.at(x, at - 1, z)) {
                mason.full(x, at, z, BuildRole.TRIM);
                mason.put(x, at - 1, z, BuildRole.LIGHT, BlockShape.FULL.with("hanging", "true"));
            }
        }
    }

    @Override
    public boolean covers(int x, int z) {
        return walls.at(x, z);
    }

    @Override
    public double from() {
        return y - 2;
    }

    @Override
    public double to() {
        return y + reach + sweep + 1;
    }

    @Override
    public RoofVolume.Column at(double x, double z) {
        double away = away(x, z);
        if (away > reach) {
            return height -> RoofVolume.Part.OUTSIDE;
        }
        double curl = curlAt(x, z);
        double least = Math.min(Math.min(curlAt(x - 0.5, z), curlAt(x + 0.5, z)), Math.min(curlAt(x, z - 0.5), curlAt(x, z + 0.5)));
        double top = y + EAVE + SLOPE * (reach - away) + curl;
        double bottom = y + curl - Math.max(0, curl - least);
        if (away <= 0) {
            return height -> height < y + reach ? RoofVolume.Part.BEYOND : RoofVolume.Part.OUTSIDE;
        }
        return height -> height > Math.max(top, bottom + THICK) ? RoofVolume.Part.OUTSIDE : height >= bottom ? RoofVolume.Part.INSIDE
                : height > bottom - BEYOND ? RoofVolume.Part.BEYOND : RoofVolume.Part.OUTSIDE;
    }

    /** How far a point is from the walls, along the axis it is further from them; 0 inside. */
    private double away(double x, double z) {
        int blockX = (int) Math.floor(x);
        int blockZ = (int) Math.floor(z);
        double nearest = reach + 1;
        for (int wallX = blockX - reach; wallX <= blockX + reach; wallX++) {
            for (int wallZ = blockZ - reach; wallZ <= blockZ + reach; wallZ++) {
                double awayX = Math.max(0, Math.max(wallX - x, x - wallX - 1));
                double awayZ = Math.max(0, Math.max(wallZ - z, z - wallZ - 1));
                if (Math.max(awayX, awayZ) < nearest && walls.at(wallX, wallZ)) {
                    nearest = Math.max(awayX, awayZ);
                }
            }
        }
        return nearest;
    }

    private double curlAt(double x, double z) {
        boolean east = x > (around.minX() + around.maxX() + 1) / 2D;
        boolean south = z > (around.minZ() + around.maxZ() + 1) / 2D;
        if (sweep == 0 || !walls.at(east ? around.maxX() : around.minX(), south ? around.maxZ() : around.minZ())) {
            return 0;
        }
        double inwardX = east ? around.maxX() + 1 + reach - x : x - around.minX() + reach;
        double inwardZ = south ? around.maxZ() + 1 + reach - z : z - around.minZ() + reach;
        return sweep * RoofCurves.curl(sweep, around.width() + 2 * reach, inwardX) * RoofCurves.curl(sweep, around.depth() + 2 * reach, inwardZ);
    }
}
