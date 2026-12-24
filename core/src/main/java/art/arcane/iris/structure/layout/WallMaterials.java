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

import art.arcane.iris.generation.procedural.part.ProceduralMaterial;
import art.arcane.iris.generation.procedural.part.ProceduralTheme;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.structure.layout.Masonry.Stone;

/**
 * What a wall is built of, from the site's theme where it has the wall's role and from the wall's settings where not.
 *
 * @param roof   null for towers without roofs
 * @param base   holds up a palisade where the ground falls away
 * @param bars   closes openings that nobody goes through
 * @param bed    the ground under the fluid of a moat
 * @param lamp   stands beside gates without towers
 */
record WallMaterials(Stone main, Stone trim, Stone base, Stone floor, Stone roof, Stone bars, Stone ladder, Stone bridge, IrisMaterialPalette fluid,
                     IrisMaterialPalette bed, Stone lamp) {
    static WallMaterials of(IrisLayoutWall settings, ProceduralTheme theme) {
        Usual usual = settings.usual();
        boolean timber = settings.getKind() == WallKind.PALISADE;
        IrisMaterialPalette themed = themed(theme, settings.getRole(), WallRole.MAIN);
        IrisMaterialPalette main = themed != null ? themed : settings.getBlocks() != null ? settings.getBlocks() : timber ? usual.logs : usual.bricks;
        IrisMaterialPalette trim = themed(theme, settings.getRole(), WallRole.TRIM);
        IrisMaterialPalette floor = themed(theme, settings.getRole(), WallRole.FLOOR);
        IrisMaterialPalette base = trim != null ? trim : timber && settings.getTrim() == null ? usual.rubble : settings.getTrim();
        if (trim == null) {
            trim = themed != null || settings.getTrim() == null ? main : settings.getTrim();
        }
        if (floor == null) {
            floor = themed == null && settings.getFloor() != null ? settings.getFloor() : timber ? usual.planks : main;
        }
        IrisMaterialPalette roof = settings.getTowers().getRoof();
        IrisWallMoat moat = settings.getMoat();
        IrisMaterialPalette bridge = moat == null || moat.getBridge() == null ? usual.planks : moat.getBridge();
        IrisMaterialPalette fluid = moat == null || moat.getFluid() == null ? usual.water : moat.getFluid();
        IrisMaterialPalette bed = moat == null || moat.getBed() == null ? usual.bed : moat.getBed();
        return new WallMaterials(Stone.of(main), Stone.of(trim), base == null ? Stone.of(trim) : Stone.of(base), Stone.of(floor), roof == null ? null : Stone.of(roof), Stone.of(usual.bars),
                Stone.of(usual.ladder), Stone.of(bridge), fluid, bed, Stone.of(usual.lamp));
    }

    private static IrisMaterialPalette themed(ProceduralTheme theme, String role, WallRole part) {
        if (theme == null || role == null) {
            return null;
        }
        for (ProceduralMaterial material : theme.materials()) {
            if (material.role().equals(part.key(role))) {
                return material.blocks();
            }
        }
        return null;
    }

    /** The blocks walls are built of when a pack names none. A palette keeps what it resolved, so a wall's settings hold one set. */
    static final class Usual {
        private final IrisMaterialPalette bricks = palette("stone_bricks", "stone_bricks", "stone_bricks", "stone_bricks", "cobblestone", "andesite", "cracked_stone_bricks");
        private final IrisMaterialPalette logs = palette("spruce_log");
        private final IrisMaterialPalette rubble = palette("cobblestone", "cobblestone", "cobblestone", "stone", "andesite", "mossy_cobblestone");
        private final IrisMaterialPalette planks = palette("spruce_planks");
        private final IrisMaterialPalette bars = palette("iron_bars");
        private final IrisMaterialPalette ladder = palette("ladder");
        private final IrisMaterialPalette water = palette("water");
        private final IrisMaterialPalette bed = palette("gravel", "gravel", "coarse_dirt", "clay");
        private final IrisMaterialPalette lamp = palette("lantern");

        private static IrisMaterialPalette palette(String... blocks) {
            IrisMaterialPalette palette = new IrisMaterialPalette().qclear();
            for (String block : blocks) {
                palette.qadd("minecraft:" + block);
            }
            return palette;
        }
    }
}
