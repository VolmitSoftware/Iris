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

import java.util.List;

/** The settings of one kind of layout, able to plan a site from them. */
public interface LayoutPlanner {
    /**
     * Plans the site, or null when it does not fit here; the placement is then skipped. Everything is drawn from the
     * context's seed and read from its terrain, so the same context always gives the same plan. Objects the catalog has no
     * size for are left out.
     */
    LayoutPlan plan(LayoutContext context);

    /** Every entry the layout may draw objects from, so a pack can be checked and exported without planning a site. */
    List<IrisLayoutPiece> pieces();

    /** Whether the layout is nothing without at least one of its objects. */
    default boolean needsObjects() {
        return true;
    }
}
