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

package art.arcane.iris.testsupport;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.decoration.tree.TreeBlockMaterial;
import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.iris.generation.mantle.MantleComponent;
import art.arcane.iris.generation.mantle.MantleWriter;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EngineMode;
import art.arcane.iris.generation.runtime.GenerationSessionManager;
import art.arcane.iris.generation.runtime.GenerationTransitionGate;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.PlatformRegistries;
import art.arcane.iris.structure.object.IObjectPlacer;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter.SavedChunkMantle;
import art.arcane.iris.generation.block.TileData;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.mantle.flag.ReservedFlag;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** A loaded world of level grass, whose trees generation recorded, and what it takes to undo the writes to it. */
public final class RecordedWorld implements IObjectPlacer {
    public static final int BOTTOM = -64;
    public static final int HEIGHT = 256;
    public static final int LAND = 70;
    /** The lowest leaves of a {@link #tree}. */
    public static final int CROWN = 80;
    public static final String AIR = "minecraft:air";
    public static final String CAVE_AIR = "minecraft:cave_air";
    public static final String LOG = "minecraft:oak_log[axis=y]";
    private static final String BRANCH = "minecraft:oak_log[axis=x]";
    private static final String LEAVES = "minecraft:oak_leaves[distance=1,persistent=false,waterlogged=false]";
    private static final Set<String> OPEN_PLANTS = Set.of("minecraft:snow", "minecraft:vine", "minecraft:large_fern");

    private final MantleChunks records = new MantleChunks(HEIGHT);
    private final Map<Cell, String> blocks = new ConcurrentHashMap<>();
    private final Map<Cell, String> before = new ConcurrentHashMap<>();
    private final Set<Cell> caves = ConcurrentHashMap.newKeySet();
    private final Map<String, NativeBlockState> states = new ConcurrentHashMap<>();
    private final IrisEngine engine = mock(IrisEngine.class);
    private final EngineMantle engineMantle = mock(EngineMantle.class);

    /** Bind the platform's blocks first, as mocks. From here on a block looked up by name is one of this world. */
    public RecordedWorld() {
        PlatformRegistries registries = IrisPlatforms.get().registries();
        when(registries.blockOrNull(anyString(), anyBoolean())).thenAnswer(call -> state(call.getArgument(0)));
        EngineMode mode = mock(EngineMode.class);
        doAnswer(call -> {
            Hunk<NativeBlockState> column = call.getArgument(3);
            for (int y = 0; y <= LAND - BOTTOM; y++) {
                column.setRaw(0, y, 0, state(land(y + BOTTOM)));
            }
            return null;
        }).when(mode).paintTerrainColumn(anyInt(), anyInt(), anyInt(), any());
        when(engine.getGenerationHistoryRuntimeRouter()).thenReturn(Optional.empty());
        when(engineMantle.getMantle()).thenReturn(records.mantle());
        when(engineMantle.trueHeight(anyInt(), anyInt())).thenReturn(LAND - BOTTOM);
        when(engine.getMantle()).thenReturn(engineMantle);
        when(engine.getMinHeight()).thenReturn(BOTTOM);
        when(engine.getHeight()).thenReturn(HEIGHT);
        when(engine.getMode()).thenReturn(mode);
        IrisComplex complex = mock(IrisComplex.class);
        HydrologyRuntime hydrology = mock(HydrologyRuntime.class);
        when(complex.getHydrologyRuntime()).thenReturn(hydrology);
        when(engine.getComplex()).thenReturn(complex);
        when(engineMantle.getEngine()).thenReturn(engine);
        when(engineMantle.getComplex()).thenReturn(complex);
        MantleComponent carver = carver();
        when(engineMantle.getRegisteredComponents()).thenReturn(Map.of(ReservedFlag.CARVED, carver));
    }

    private MantleComponent carver() {
        MantleComponent carver = mock(MantleComponent.class);
        when(carver.isEnabled()).thenReturn(true);
        doAnswer(call -> {
            MantleWriter writer = call.getArgument(0);
            int chunkX = call.getArgument(1);
            int chunkZ = call.getArgument(2);
            for (Cell cell : caves) {
                if (cell.x() >> 4 == chunkX && cell.z() >> 4 == chunkZ) {
                    writer.setData(cell.x(), cell.y() - BOTTOM, cell.z(), new MatterCavern(true, "", (byte) 0));
                }
            }
            return null;
        }).when(carver).generateLayer(any(), anyInt(), anyInt(), any());
        return carver;
    }

    /** As if the pack was updated after everything here was generated. */
    public void updatePack() {
        SavedChunkMantle saved = mock(SavedChunkMantle.class);
        when(saved.mantle()).thenReturn(records.mantle());
        GenerationHistoryRuntimeRouter history = mock(GenerationHistoryRuntimeRouter.class);
        try {
            when(history.openSavedChunkMantle(anyInt(), anyInt())).thenReturn(saved);
        } catch (IOException impossible) {
            throw new AssertionError(impossible);
        }
        GenerationSessionManager sessions = mock(GenerationSessionManager.class);
        when(sessions.transitionGate()).thenReturn(new GenerationTransitionGate(true));
        Mantle<Matter> current = new MantleChunks(HEIGHT).mantle();
        when(engineMantle.getMantle()).thenReturn(current);
        when(engine.getGenerationSessions()).thenReturn(sessions);
        when(engine.getGenerationHistoryRuntimeRouter()).thenReturn(Optional.of(history));
    }

    /** An oak whose crown reaches six blocks from its trunk, with branches in it. */
    public void tree(int x, int z, String marker) {
        for (int dx = -6; dx <= 6; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                for (int y = CROWN; y <= CROWN + 2; y++) {
                    grow(new Cell(x + dx, y, z + dz), dz == 0 && y == CROWN + 1 ? BRANCH : LEAVES, marker);
                }
            }
        }
        for (int y = LAND + 1; y <= CROWN; y++) {
            grow(new Cell(x, y, z), LOG, marker);
        }
    }

    /** Puts a block generation recorded. Only trees are recorded with their materials. */
    public void grow(Cell cell, String block, String marker) {
        blocks.put(cell, block);
        record(cell, marker, marker.startsWith("trees/") ? TreeBlockMaterial.of(block) : null);
    }

    /** Takes a block and its record away, as if its chunk was not generated yet. */
    public void ungrow(Cell cell) {
        blocks.remove(cell);
        record(cell, null, null);
    }

    private void record(Cell cell, String marker, TreeBlockMaterial material) {
        records.set(cell.x(), cell.y() - BOTTOM, cell.z(), String.class, marker);
        records.set(cell.x(), cell.y() - BOTTOM, cell.z(), TreeBlockMaterial.class, material);
    }

    /** Leaves a column open between the two heights, both included, as the caves of the seed do. */
    public void cave(int x, int z, int from, int to) {
        for (int y = from; y <= to; y++) {
            caves.add(new Cell(x, y, z));
            build(x, y, z, AIR);
        }
    }

    /** Puts a block nobody recorded. */
    public void build(int x, int y, int z, String block) {
        blocks.put(new Cell(x, y, z), block);
    }

    public String at(int x, int y, int z) {
        return blocks.getOrDefault(new Cell(x, y, z), y > LAND ? AIR : land(y));
    }

    /** What stands above the land between two x. */
    public Map<Cell, String> standing(int fromX, int toX) {
        Map<Cell, String> standing = new TreeMap<>(blocks);
        standing.entrySet().removeIf(entry -> entry.getValue().equals(AIR) || entry.getKey().y() <= LAND
                || entry.getKey().x() < fromX || entry.getKey().x() > toX);
        return standing;
    }

    /** Puts back what every write replaced, as both undos do. */
    public void undo() {
        blocks.putAll(before);
        before.clear();
    }

    private static String land(int y) {
        return y == LAND ? "minecraft:grass_block" : y > LAND - 4 ? "minecraft:dirt" : "minecraft:stone";
    }

    private NativeBlockState state(String key) {
        if (key.equals(AIR)) {
            return B.getAirState();
        }
        return states.computeIfAbsent(key, ignored -> {
            NativeBlockState state = mock(NativeBlockState.class);
            when(state.key()).thenReturn(key);
            boolean open = key.equals(CAVE_AIR) || key.startsWith("minecraft:water") || key.startsWith("minecraft:lava");
            when(state.isSolid()).thenReturn(!open && OPEN_PLANTS.stream().noneMatch(key::startsWith));
            when(state.isLeaves()).thenReturn(key.contains("_leaves"));
            when(state.isWater()).thenReturn(key.startsWith("minecraft:water"));
            when(state.isAirOrFluid()).thenReturn(open);
            when(state.isFluid()).thenReturn(open && !key.equals(CAVE_AIR));
            when(state.isTreeBlock()).thenReturn(key.contains("_log") || key.contains("_leaves"));
            return state;
        });
    }

    @Override
    public void set(int x, int y, int z, NativeBlockState state) {
        before.putIfAbsent(new Cell(x, y, z), at(x, y, z));
        blocks.put(new Cell(x, y, z), state.key());
    }

    @Override
    public NativeBlockState get(int x, int y, int z) {
        return state(at(x, y, z));
    }

    @Override
    public int getHighest(int x, int z, IrisData data) {
        return getHighest(x, z, data, false);
    }

    @Override
    public int getHighest(int x, int z, IrisData data, boolean ignoreFluid) {
        int y = BOTTOM + HEIGHT - 1;
        while (!isSolid(x, y, z)) {
            y--;
        }
        return y;
    }

    @Override
    public boolean isSolid(int x, int y, int z) {
        return get(x, y, z).isSolid();
    }

    @Override
    public boolean isPreventingDecay() {
        return false;
    }

    @Override
    public boolean isCarved(int x, int y, int z) {
        return false;
    }

    @Override
    public boolean isUnderwater(int x, int z) {
        return false;
    }

    @Override
    public int getFluidHeight() {
        return 0;
    }

    @Override
    public boolean isDebugSmartBore() {
        return false;
    }

    @Override
    public void setTile(int x, int y, int z, TileData tile) {
    }

    @Override
    public <T> void setData(int x, int y, int z, T data) {
    }

    @Override
    public <T> T getData(int x, int y, int z, Class<T> type) {
        return null;
    }

    @Override
    public Engine getEngine() {
        return engine;
    }

    public record Cell(int x, int y, int z) implements Comparable<Cell> {
        @Override
        public int compareTo(Cell other) {
            return x != other.x ? Integer.compare(x, other.x) : y != other.y ? Integer.compare(y, other.y) : Integer.compare(z, other.z);
        }
    }
}
