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

import art.arcane.volmlib.util.math.PowerOfTwoCoordinates;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.matter.MatterSlice;

/**
 * Carves a chunk one horizontal plane at a time, classifying every carving column of a height together. Large
 * chunks are classified in parallel bands of heights first and only written here.
 */
final class CavePlanePass {
    private final CavePlaneClassifier planes;
    private final CaveParallelDensity parallel;
    private final CaveMatterResolver matter;
    private final double normalizationFactor;
    private final double inverseNormalization;

    CavePlanePass(CavePlaneClassifier planes, CaveParallelDensity parallel, CaveMatterResolver matter, CaveDensityField field) {
        this.planes = planes;
        this.parallel = parallel;
        this.matter = matter;
        this.normalizationFactor = field.normalizationFactor;
        this.inverseNormalization = field.inverseNormalization;
    }

    int carve(CaveCarveScratch scratch, CavePlaneSampling sampling) {
        CaveColumnPlan columns = scratch.columns;
        int passMaxY = columns.passMaxY();
        byte[] classified = parallel.classifyRows(columns, passMaxY,
                (fromY, toY, rows) -> classifyRows(scratch, sampling, fromY, toY, rows));
        int carved = 0;
        int minSection = PowerOfTwoCoordinates.floorDivPow2(columns.minY, 4);
        int maxSection = PowerOfTwoCoordinates.floorDivPow2(passMaxY, 4);
        for (int section = minSection; section <= maxSection; section++) {
            MatterSlice<MatterCavern> slice = columns.slice(section);
            int fromY = Math.max(columns.minY, PowerOfTwoCoordinates.chunkToBlock(section));
            int toY = Math.min(passMaxY, PowerOfTwoCoordinates.chunkToBlock(section) + 15);
            for (int y = fromY; y <= toY; y++) {
                carved += classified == null
                        ? carvePlane(scratch, sampling, slice, y)
                        : matter.writeClassifiedRow(columns, slice, classified, y);
            }
        }
        return carved;
    }

    private int carvePlane(CaveCarveScratch scratch, CavePlaneSampling sampling, MatterSlice<MatterCavern> slice, int y) {
        CaveColumnPlan columns = scratch.columns;
        CaveDensityPlane plane = scratch.plane;
        if (columns.fillPlane(plane, y, normalizationFactor) == 0) {
            return 0;
        }
        planes.classify(scratch, sampling);
        int carved = 0;
        for (int index = 0; index < plane.count; index++) {
            if (!plane.carved[index]) {
                continue;
            }
            int column = plane.columns[index];
            double threshold = plane.thresholdLimits[index] * inverseNormalization;
            matter.write(columns, slice, column, y, matter.resolve(scratch, columns, column, y, threshold));
            carved++;
        }
        return carved;
    }

    /** Runs on a worker: classifies heights {@code fromY..toY} of the carving thread's plan into {@code classified}. */
    private void classifyRows(CaveCarveScratch plan, CavePlaneSampling sampling, int fromY, int toY, byte[] classified) {
        CaveCarveScratch scratch = new CaveCarveScratch();
        CaveDensityPlane plane = scratch.plane;
        CaveColumnPlan columns = plan.columns;
        for (int y = fromY; y <= toY; y++) {
            if (columns.fillPlane(plane, y, normalizationFactor) == 0) {
                continue;
            }
            planes.classify(scratch, sampling);
            int offset = (y - columns.minY) * 256;
            for (int index = 0; index < plane.count; index++) {
                if (!plane.carved[index]) {
                    continue;
                }
                int column = plane.columns[index];
                double threshold = plane.thresholdLimits[index] * inverseNormalization;
                classified[offset + column] = matter.classifiedFlags(matter.resolve(scratch, columns, column, y, threshold));
            }
        }
    }
}
