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

import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.ObjectPlaceMode;

import java.util.Locale;

/**
 * Turns an authored placement into the one actually used for a picked object: imported objects stand on stilts,
 * the dimension's surface support rules apply as a floor, and cave placements take the cave profile's mode.
 */
final class ObjectPlacementResolver {
    private final EngineMantle engineMantle;

    ObjectPlacementResolver(EngineMantle engineMantle) {
        this.engineMantle = engineMantle;
    }

    IrisObjectPlacement resolveEffectivePlacement(IrisObjectPlacement objectPlacement, IrisObject object) {
        if (objectPlacement == null || object == null) {
            return objectPlacement;
        }
        return applyDimensionSurfaceSupport(resolveImportedPlacement(objectPlacement, object));
    }

    IrisObjectPlacement resolveCavePlacement(IrisObjectPlacement objectPlacement, IrisObject object, IrisCaveProfile caveProfile) {
        IrisObjectPlacement resolvedPlacement = resolveEffectivePlacement(objectPlacement, object);
        if (resolvedPlacement.getMode() != ObjectPlaceMode.CENTER_HEIGHT || caveProfile == null) {
            return resolvedPlacement;
        }
        ObjectPlaceMode profileMode = caveProfile.getDefaultObjectPlaceMode();
        if (profileMode == null) {
            return resolvedPlacement;
        }
        String loadKey = object.getLoadKey();
        if (loadKey == null || loadKey.isBlank()) {
            resolvedPlacement = resolvedPlacement.toPlacement();
        } else {
            resolvedPlacement = resolvedPlacement.toPlacement(loadKey);
        }
        resolvedPlacement.setMode(profileMode);
        return resolvedPlacement;
    }

    /** The first enabled profile of the two, else the dimension's, else the defaults. */
    IrisCaveProfile resolveCaveProfile(IrisCaveProfile preferred, IrisCaveProfile secondary) {
        IrisCaveProfile dimensionProfile = dimension().getCaveProfile();
        if (preferred != null && preferred.isEnabled()) {
            return preferred;
        }
        if (secondary != null && secondary.isEnabled()) {
            return secondary;
        }
        if (dimensionProfile != null) {
            return dimensionProfile;
        }
        return new IrisCaveProfile();
    }

    /** Dimension acts as the floor: it can force support on and widen the buffer, never weaken either. */
    private IrisObjectPlacement applyDimensionSurfaceSupport(IrisObjectPlacement placement) {
        IrisDimension dimension = dimension();
        boolean require = placement.isRequireSurfaceSupport() && dimension.isRequireObjectSurfaceSupport();
        int buffer = Math.max(placement.getSurfaceSupportBuffer(), dimension.getObjectSurfaceSupportBuffer());
        if (require == placement.isRequireSurfaceSupport() && buffer == placement.getSurfaceSupportBuffer()) {
            return placement;
        }
        IrisObjectPlacement resolved = placement.toPlacement(placement.getPlace().toArray(new String[0]));
        resolved.setRequireSurfaceSupport(require);
        resolved.setSurfaceSupportBuffer(buffer);
        return resolved;
    }

    private static IrisObjectPlacement resolveImportedPlacement(IrisObjectPlacement objectPlacement, IrisObject object) {
        String loadKey = object.getLoadKey();
        if (loadKey == null || loadKey.isBlank() || !isImported(loadKey)) {
            return objectPlacement;
        }
        ObjectPlaceMode mode = objectPlacement.getMode();
        if (mode == ObjectPlaceMode.FLOATING || mode == ObjectPlaceMode.STRUCTURE_PIECE || mode == ObjectPlaceMode.FAST_MIN_STILT) {
            return objectPlacement;
        }
        IrisObjectPlacement effectivePlacement = objectPlacement.toPlacement(loadKey);
        effectivePlacement.setMode(ObjectPlaceMode.FAST_MIN_STILT);
        return effectivePlacement;
    }

    private static boolean isImported(String loadKey) {
        return loadKey.toLowerCase(Locale.ROOT).contains("imports/");
    }

    private IrisDimension dimension() {
        return engineMantle.getEngine().getDimension();
    }
}
