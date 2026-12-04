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

import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.structure.object.IrisObjectTranslate;
import art.arcane.iris.structure.object.IrisObjectVacuum;

/**
 * Keeps new objects out of chunks that predate the current generation: an object may only be placed when the
 * whole horizontal footprint it could touch, after rotation, translation, warp and vacuum, is new terrain.
 */
final class ObjectTransitionGuard {
    private ObjectTransitionGuard() {
    }

    static boolean allowsObjectPlacement(
            IrisComplex complex,
            IrisObject object,
            IrisObjectPlacement placement,
            int anchorX,
            int anchorZ
    ) {
        if (complex == null || object == null) {
            return true;
        }
        int reach = transitionFootprint(object, placement);
        return complex.allowsNewGenerationFootprint(
                saturatedOffset(anchorX, -reach),
                saturatedOffset(anchorZ, -reach),
                saturatedOffset(anchorX, reach),
                saturatedOffset(anchorZ, reach));
    }

    private static int transitionFootprint(IrisObject object, IrisObjectPlacement placement) {
        int width = Math.abs(object.getW());
        int height = Math.abs(object.getH());
        int depth = Math.abs(object.getD());
        if (placement == null) {
            return Math.max(width, depth);
        }
        IrisObjectRotation rotation = placement.getRotation();
        boolean rotateX = rotation != null && rotation.isEnabled() && rotation.getXAxis() != null && rotation.getXAxis().isEnabled();
        boolean rotateZ = rotation != null && rotation.isEnabled() && rotation.getZAxis() != null && rotation.getZAxis().isEnabled();
        int footprint = rotateX || rotateZ ? Math.max(width, Math.max(height, depth)) : Math.max(width, depth);
        int translation = transitionTranslation(placement.getTranslate(), rotation, rotateX || rotateZ);
        int warp = placement.getWarp() != null && !placement.getWarp().isFlat()
                ? (int) Math.ceil(Math.abs(placement.getWarp().getMultiplier()) / 2D)
                : 0;
        int vacuum = IrisObjectVacuum.isVacuumMode(placement.getMode())
                ? 2 * IrisObjectVacuum.resolveRadius(placement.getMode(), placement.getVacuumSettings())
                : 0;
        long reach = (long) footprint + translation + warp + vacuum;
        return reach > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) reach;
    }

    private static int saturatedOffset(int coordinate, int offset) {
        long result = (long) coordinate + offset;
        return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, result));
    }

    private static int transitionTranslation(IrisObjectTranslate translate, IrisObjectRotation rotation, boolean rotateVertically) {
        if (translate == null || !translate.canTranslate()) {
            return 0;
        }
        double x = translate.getX();
        double y = translate.getY();
        double z = translate.getZ();
        if (rotateVertically) {
            return (int) Math.ceil(Math.sqrt((x * x) + (y * y) + (z * z)));
        }
        boolean rotateY = rotation != null && rotation.isEnabled() && rotation.getYAxis() != null && rotation.getYAxis().isEnabled();
        return rotateY ? (int) Math.ceil(Math.hypot(x, z)) : (int) Math.max(Math.abs(x), Math.abs(z));
    }
}
