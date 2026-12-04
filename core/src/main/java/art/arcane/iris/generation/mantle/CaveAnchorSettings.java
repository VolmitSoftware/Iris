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
 */

package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.cave.IrisCaveAnchorMode;
import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.ObjectPlaceMode;

/**
 * How a cave placement looks for its anchor: which carved blocks qualify, how coarsely each column is scanned,
 * how far below the surface the object must stay and how many random columns are tried.
 */
record CaveAnchorSettings(IrisCaveAnchorMode mode, int scanStep, int minDepthBelowSurface, int searchAttempts) {
    private static final int DEFAULT_SCAN_STEP_BLOCKS = 1;
    private static final int DEFAULT_MIN_DEPTH_BELOW_SURFACE_BLOCKS = 6;
    private static final int DEFAULT_SEARCH_ATTEMPTS = 6;
    private static final int MAXIMUM_CACHEABLE_FIELD = 65535;

    static CaveAnchorSettings resolve(IrisObjectPlacement placement, IrisCaveProfile caveProfile) {
        IrisCaveAnchorMode mode = anchorMode(placement, caveProfile);
        if (placement.getMode() == ObjectPlaceMode.CEILING_HANG) {
            mode = IrisCaveAnchorMode.CEILING;
        }
        if (caveProfile == null) {
            return new CaveAnchorSettings(mode, DEFAULT_SCAN_STEP_BLOCKS, DEFAULT_MIN_DEPTH_BELOW_SURFACE_BLOCKS, DEFAULT_SEARCH_ATTEMPTS);
        }
        return new CaveAnchorSettings(
                mode,
                Math.max(1, caveProfile.getAnchorScanStep()),
                Math.max(0, caveProfile.getObjectMinDepthBelowSurface()),
                Math.max(1, caveProfile.getAnchorSearchAttempts()));
    }

    boolean cacheable() {
        return scanStep <= MAXIMUM_CACHEABLE_FIELD && minDepthBelowSurface <= MAXIMUM_CACHEABLE_FIELD;
    }

    long cacheKey() {
        return ((long) mode.ordinal() << 32) | ((long) scanStep << 16) | minDepthBelowSurface;
    }

    private static IrisCaveAnchorMode anchorMode(IrisObjectPlacement placement, IrisCaveProfile caveProfile) {
        IrisCaveAnchorMode placementMode = placement.getCaveAnchorMode();
        if (placementMode != null && !placementMode.equals(IrisCaveAnchorMode.PROFILE_DEFAULT)) {
            return placementMode;
        }
        if (caveProfile == null) {
            return IrisCaveAnchorMode.FLOOR;
        }
        IrisCaveAnchorMode profileMode = caveProfile.getDefaultObjectAnchor();
        if (profileMode == null || profileMode.equals(IrisCaveAnchorMode.PROFILE_DEFAULT)) {
            return IrisCaveAnchorMode.FLOOR;
        }
        return profileMode;
    }
}
