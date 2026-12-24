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
package art.arcane.iris.structure.layout;

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.built.BuildBlock;

/** Hollows out the clefts of a dungeon and lays the bridges over them. */
final class ChasmMason {
    /** A bridge longer than this stands on a pier. */
    private static final int FREE_SPAN = 6;
    private static final double MISSING_FENCE = 0.2D;
    private static final double DARK = 0.6D;
    private static final double RUBBLE = 0.2D;
    private static final long FENCE_SALT = 71L;
    private static final long LIGHT_SALT = 73L;
    private static final long RUBBLE_SALT = 75L;

    private final DungeonMason mason;
    private final DungeonMaterials materials;
    private final double decay;

    ChasmMason(DungeonMason mason) {
        this.mason = mason;
        this.materials = mason.materials;
        this.decay = mason.set.decay;
    }

    void hollow(DungeonLink link) {
        Chasm chasm = link.chasm();
        boolean pool = link.corridor().design().getFluid() != null;
        chasm.open((along, aside, up) -> {
            int x = chasm.x(along, aside);
            int z = chasm.z(along, aside);
            if (pool && chasm.isPool(up)) {
                mason.flood(x, chasm.floor() + up, z, false);
            } else {
                mason.open(x, chasm.floor() + up, z, false);
            }
        });
    }

    void finish(DungeonLink link) {
        Chasm chasm = link.chasm();
        String fluid = link.corridor().design().getFluid();
        boolean climbs = !DungeonMaterials.isHot(fluid);
        ledges(chasm, climbs);
        bridge(chasm);
        if (chasm.length() - 2 * Chasm.LEDGE > FREE_SPAN) {
            pier(chasm);
        }
        if (climbs) {
            ladder(chasm, fluid);
        }
        bottom(chasm, fluid);
    }

    private void ledges(Chasm chasm, boolean climbs) {
        for (int along = 0; along < chasm.length(); along++) {
            if (chasm.isBridge(along)) {
                continue;
            }
            boolean edge = chasm.isBridge(along - 1) || chasm.isBridge(along + 1);
            for (int aside = chasm.least() - 1; aside <= chasm.most() + 1; aside++) {
                put(chasm, along, aside, 0, edge ? materials.border() : materials.floor());
                boolean ladder = climbs && along < Chasm.LEDGE && aside >= chasm.most();
                if (edge && !ladder && (aside <= chasm.least() || aside >= chasm.most())) {
                    put(chasm, along, aside, 1, materials.fence());
                }
            }
        }
    }

    private void bridge(Chasm chasm) {
        int last = chasm.length() - 1;
        for (int along = Chasm.LEDGE; along <= last - Chasm.LEDGE; along++) {
            boolean post = along == Chasm.LEDGE || along == last - Chasm.LEDGE || chasm.length() > 2 * FREE_SPAN && along == chasm.length() / 2;
            for (int aside = chasm.least(); aside <= chasm.most(); aside++) {
                put(chasm, along, aside, 0, materials.boards());
                if (aside != chasm.least() && aside != chasm.most()) {
                    continue;
                }
                put(chasm, along, aside, -1, materials.beam(chasm.ahead()));
                if (!post && mason.roll(chasm.x(along, aside), 1, chasm.z(along, aside), FENCE_SALT) < decay * MISSING_FENCE) {
                    continue;
                }
                put(chasm, along, aside, 1, materials.fence());
                if (post && mason.roll(chasm.x(along, aside), 2, chasm.z(along, aside), LIGHT_SALT) < mason.set.layout.getLights() * (1 - DARK * decay)) {
                    put(chasm, along, aside, 2, DungeonMaterials.light(false));
                }
            }
        }
    }

    private void pier(Chasm chasm) {
        int along = chasm.length() / 2;
        for (int aside = chasm.least(); aside <= chasm.most(); aside++) {
            boolean column = aside == chasm.least() || aside == chasm.most();
            put(chasm, along, aside, -1, materials.beam(chasm.ahead().turned(1)));
            for (int up = -2; column && up > -chasm.depth(); up--) {
                put(chasm, along, aside, up, up == -2 || up == 1 - chasm.depth() ? materials.trim() : materials.pillar());
            }
        }
    }

    private void ladder(Chasm chasm, String fluid) {
        int aside = chasm.most() + 1;
        for (int up = 0; up > -chasm.depth(); up--) {
            if (up < 0) {
                mason.inlay(chasm.x(Chasm.LEDGE - 1, aside), chasm.floor() + up, chasm.z(Chasm.LEDGE - 1, aside), materials.wall());
            }
            boolean wet = DungeonMaterials.WATER.equals(fluid) && chasm.isPool(up);
            put(chasm, Chasm.LEDGE, aside, up, wet ? DungeonMaterials.wetLadder(chasm.ahead()) : DungeonMaterials.ladder(chasm.ahead()));
        }
    }

    /** What lies or stands at the bottom. */
    private void bottom(Chasm chasm, String fluid) {
        BuildBlock pool = fluid == null ? null : DungeonMaterials.fluid(fluid);
        chasm.open((along, aside, up) -> {
            int x = chasm.x(along, aside);
            int y = chasm.floor() + up;
            int z = chasm.z(along, aside);
            if (mason.isBuilt(x, y, z)) {
                return;
            }
            if (pool != null && chasm.isPool(up)) {
                put(chasm, along, aside, up, pool);
                return;
            }
            boolean besideWall = !mason.isOpen(x + chasm.ahead().stepX(), y, z + chasm.ahead().stepZ()) || !mason.isOpen(x - chasm.ahead().stepX(), y, z - chasm.ahead().stepZ());
            double stone = mason.roll(x, y, z, RUBBLE_SALT) / RUBBLE;
            boolean outside = aside < chasm.least() - 1 || aside > chasm.most() + 2;
            if (pool == null && up == 1 - chasm.depth() && besideWall && outside && stone < 1 && 2 * along != chasm.length() && 2 * along != chasm.length() - 1) {
                put(chasm, along, aside, up, materials.rubble(stone, chasm.ahead()));
            }
        });
    }

    private void put(Chasm chasm, int along, int aside, int up, BuildBlock block) {
        mason.put(chasm.x(along, aside), chasm.floor() + up, chasm.z(along, aside), block);
    }
}
