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

/**
 * The cave density specialised once per profile for warped or unwarped sampling. Module presence is handled per
 * height by {@link CaveModuleBand}, so every call site sees at most these two implementations.
 */
sealed interface CaveDensitySampler permits UnwarpedCaveDensity, WarpedCaveDensity {
    double sample(CaveCarveScratch scratch, int x, int y, int z);

    /**
     * The density stored at plane and lattice anchors. Unwarped profiles leave their modules out of it and add them
     * at exact columns instead; see {@link #modulesOutsidePlane}.
     */
    double samplePlane(CaveCarveScratch scratch, int x, int y, int z);

    /** Fills {@code batch.density} with {@link #samplePlane} at the batch's lattice corners and rows. */
    void samplePlaneLattice(CaveLatticeBatch batch, CaveDensityLattice lattice, int x0, int z0, int count);

    /** Compares the unnormalised density against a limit already scaled by the normalisation factor. */
    boolean isCarved(CaveCarveScratch scratch, int x, int y, int z, double thresholdLimit);

    int modulesOutsidePlane(CaveCarveScratch scratch, int y);

    boolean isCarvedFromPlaneDensity(CaveCarveScratch scratch, int x, int y, int z, double threshold, double planeDensity);
}
