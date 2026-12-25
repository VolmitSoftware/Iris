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

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.runtime.GenerationMeter;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.volmlib.util.documentation.ChunkCoordinates;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.mantle.flag.MantleFlag;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.iris.generation.concurrent.BurstExecutor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public interface MantleComponent extends Comparable<MantleComponent> {
    int getPriority();

    default MatterGenerationPhase getGenerationPhase() {
        return MatterGenerationPhase.CONTENT;
    }

    int getRadius();

    default int getOutputRadius() {
        return getRadius();
    }

    /** How far around every chunk this component has to run. What it writes from farther away are its {@link #getDistantInvocations}. */
    default int getCommonOutputRadius() {
        return getOutputRadius();
    }

    /**
     * The invocations past the common radius that touch the chunk, and the chunk's own when it touches others. Every
     * earlier component runs in all they touch before them, so only the last pass can have any.
     */
    default List<DistantInvocation> getDistantInvocations(int chunkX, int chunkZ) {
        return List.of();
    }

    /**
     * The part of an area this component runs in where it still has blocks to read or write, null when there is none. The
     * components before it only have to be done there.
     */
    default @Nullable ChunkArea getBusyArea(ChunkArea area, IrisComplex complex) {
        return area;
    }

    /** Whether this component still has to run past its common radius and will then read or write what the chunk stores. */
    default boolean awaits(int chunkX, int chunkZ) {
        return false;
    }

    default int getWriteRadius() {
        return getOutputRadius();
    }

    default int getInputRadius() {
        return 0;
    }

    /**
     * The part of {@code inputRadius} generated before this component runs. Content writers generate the
     * terrain of any chunk read beyond it on first access, so this sizes the eager window, not what may be read.
     */
    default int getEagerInputRadius(int inputRadius) {
        return inputRadius;
    }

    /** How far around a chunk it runs in it asks which structures are there before it writes, in chunks; -1 when it never does. */
    default int getStructureReach() {
        return -1;
    }

    default IrisData getData() {
        return getEngineMantle().getData();
    }

    default IrisDimension getDimension() {
        return getEngineMantle().getEngine().getDimension();
    }

    default IrisComplex getComplex() {
        return getEngineMantle().getComplex();
    }

    default long seed() {
        return getEngineMantle().getEngine().getSeedManager().getMantle();
    }

    default BurstExecutor burst() {
        return getEngineMantle().getEngine().burst().burst();
    }

    EngineMantle getEngineMantle();

    default Mantle<Matter> getMantle() {
        return getEngineMantle().getMantle();
    }

    MantleFlag getFlag();

    default MantleFlag[] getPrerequisiteFlags() {
        return EMPTY_PREREQUISITES;
    }

    MantleFlag[] EMPTY_PREREQUISITES = new MantleFlag[0];

    boolean isEnabled();

    void setEnabled(boolean b);

    void hotload();

    @ChunkCoordinates
    void generateLayer(MantleWriter writer, int x, int z, ChunkContext context);

    /** What the time of this component counts for. */
    default GenerationMeter.Stage getStage() {
        return GenerationMeter.Stage.OTHER;
    }

    @ChunkCoordinates
    static void generate(MantleComponent component, MantleWriter writer, int x, int z, ChunkContext context) {
        try (GenerationMeter.Section ignored = GenerationMeter.stage(component.getStage(), x, z)) {
            component.generateLayer(writer, x, z, context);
        }
    }

    @Override
    default int compareTo(@NotNull MantleComponent o) {
        return Integer.compare(getPriority(), o.getPriority());
    }
}
