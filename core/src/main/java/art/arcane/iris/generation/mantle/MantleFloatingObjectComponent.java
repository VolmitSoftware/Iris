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

import java.io.UncheckedIOException;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.runtime.GenerationMeter;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.generation.biome.FloatingIslandBoundarySampler;
import art.arcane.iris.generation.biome.FloatingIslandSample;
import art.arcane.iris.generation.stage.FloatingIslandColumnPainter;
import art.arcane.iris.structure.object.FloatingObjectFootprint;
import art.arcane.iris.structure.object.IObjectPlacer;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisFloatingChildBiomes;
import art.arcane.iris.generation.biome.IslandList;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.structure.object.IrisObjectTranslate;
import art.arcane.iris.generation.decoration.IrisProceduralBlocks;
import art.arcane.iris.structure.object.ObjectPlaceMode;
import art.arcane.iris.structure.object.ObjectWaterRule;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KSet;
import art.arcane.volmlib.util.documentation.ChunkCoordinates;
import art.arcane.volmlib.util.mantle.flag.ReservedFlag;
import art.arcane.volmlib.util.math.BlockPosition;
import art.arcane.volmlib.util.math.RNG;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

@ComponentFlag(ReservedFlag.FLOATING_OBJECT)
public class MantleFloatingObjectComponent extends IrisMantleComponent {
    private static final int MINIMUM_PLACEMENT_RADIUS = 16;
    private static final int INVERTED_PICK_ATTEMPTS = 8;
    /** How far the ground under an object may lie above or below the column it stands on. */
    private static final int FOOTPRINT_TOLERANCE = 4;
    private static final IrisObjectRotation ROTATION_NONE = IrisObjectRotation.of(0, 0, 0);

    private final ObjectSourcePlanCache sourcePlans;
    private final IslandChunks islandChunks;
    private volatile boolean collisionRules;
    private volatile Map<IslandList, List<IrisObjectPlacement>> separated = Map.of();

    public MantleFloatingObjectComponent(EngineMantle engineMantle) {
        super(engineMantle, ReservedFlag.FLOATING_OBJECT, 4);
        this.sourcePlans = new ObjectSourcePlanCache("Floating object source plans", ObjectContinuationBundle.Kind.FLOATING, MemoryBudget.get());
        this.islandChunks = new IslandChunks(MemoryBudget.get());
    }

    @Override
    public int getOutputRadius() {
        return 0;
    }

    @Override
    public int getInputRadius() {
        int radius = getRadius();
        return radius == 0 ? 0 : MantleObjectComponent.calculateInputRadius(radius, 0, collisionRules);
    }

    /** The passes before this one only have to be done where it writes; the terrain its plans read is generated on first access. */
    @Override
    public int getEagerInputRadius(int inputRadius) {
        return 0;
    }

    @Override
    public void hotload() {
        super.hotload();
        sourcePlans.clear();
        islandChunks.clear();
    }

    /** Only islands get objects here, and most chunks are out of reach of one. */
    @Override
    public @Nullable ChunkArea getBusyArea(ChunkArea area, IrisComplex complex) {
        int radius = getRadius();
        if (radius == 0) {
            return null;
        }
        int reach = MantleObjectComponent.sourceChunkRadius(radius);
        ChunkArea sources = area.grown(reach);
        ChunkArea busy = null;
        for (int sourceX = sources.minX(); sourceX <= sources.maxX(); sourceX++) {
            for (int sourceZ = sources.minZ(); sourceZ <= sources.maxZ(); sourceZ++) {
                ChunkArea reached = unfinished(area, ChunkArea.around(sourceX, sourceZ, reach), busy);
                if (reached != null && mayPlace(complex, sourceX, sourceZ)) {
                    busy = busy == null ? reached : busy.union(reached);
                }
            }
        }
        return busy;
    }

    private boolean mayPlace(IrisComplex complex, int chunkX, int chunkZ) {
        return complex.allowsNewGenerationChunk(chunkX, chunkZ) && islandChunks.has(complex, chunkX, chunkZ);
    }

    /** The chunks both areas share that still lack their objects and are not in the known area, null when there are none. */
    private @Nullable ChunkArea unfinished(ChunkArea area, ChunkArea reached, @Nullable ChunkArea known) {
        ChunkArea unfinished = null;
        for (int chunkX = Math.max(area.minX(), reached.minX()); chunkX <= Math.min(area.maxX(), reached.maxX()); chunkX++) {
            for (int chunkZ = Math.max(area.minZ(), reached.minZ()); chunkZ <= Math.min(area.maxZ(), reached.maxZ()); chunkZ++) {
                if ((known == null || !known.contains(chunkX, chunkZ)) && !getMantle().hasLoadedFlag(chunkX, chunkZ, getFlag())) {
                    ChunkArea chunk = ChunkArea.around(chunkX, chunkZ, 0);
                    unfinished = unfinished == null ? chunk : unfinished.union(chunk);
                }
            }
        }
        return unfinished;
    }

    @Override
    public GenerationMeter.Stage getStage() {
        return GenerationMeter.Stage.FLOATING_OBJECTS;
    }

    @Override
    public void generateLayer(MantleWriter writer, int x, int z, ChunkContext context) {
        int radius = getRadius();
        if (radius > 0) {
            IrisComplex complex = context.getComplex();
            int reach = MantleObjectComponent.sourceChunkRadius(radius);
            sourcePlans.write(writer, x, z, radius, (sourceX, sourceZ) -> mayPlace(complex, sourceX, sourceZ) ? reach : ObjectSourcePlanCache.NOWHERE,
                    collisionRules, (plan, sourceX, sourceZ) -> generateOrigin(plan, sourceX, sourceZ, context));
        }
    }

    void generateOrigin(ObjectPassPlacer plan, int x, int z, ChunkContext context) {
        IrisComplex complex = context.getComplex();
        if (!complex.allowsNewGenerationChunk(x, z)) {
            return;
        }
        FloatingIslandSampleResolver samples = new FloatingIslandSampleResolver(getEngineMantle(), context.getFloatingIslandBoundarySampler());
        FloatingIslandTerrain terrain = new FloatingIslandTerrain(
                new FloatingIslandColumnPainter(getEngineMantle().getEngine()), context.getFloatingIslandBoundarySampler(),
                samples.runtime(), getEngineMantle().getEngine().getHeight());
        forEachSpot(complex, samples, x, z, spot -> place(plan, spot, samples, terrain));
    }

    /** The objects the islands of a chunk have room for. What stands there already can still keep one out. */
    @ChunkCoordinates
    public Set<String> guess(int x, int z) {
        Set<String> keys = new KSet<>();
        IrisComplex complex = getComplex();
        if (getRadius() > 0 && mayPlace(complex, x, z)) {
            FloatingIslandBoundarySampler boundary = new FloatingIslandBoundarySampler((wx, wz) -> complex.getTrueBiomeStream().get(wx, wz));
            forEachSpot(complex, new FloatingIslandSampleResolver(getEngineMantle(), boundary), x, z, spot -> keys.add(spot.object().getLoadKey()));
        }
        return keys;
    }

    private void forEachSpot(IrisComplex complex, FloatingIslandSampleResolver samples, int x, int z, Consumer<Spot> action) {
        FloatingIslandSample.clearChunkMemo(samples.runtime());
        List<Column> chunk = columns(samples, x, z);
        for (IslandList list : IslandList.values()) {
            IslandRules rules = new IslandRules(list, separated.getOrDefault(list, List.of()), complex, getData(), samples);
            ObjectRolls rolls = new ObjectRolls(new ObjectSeparation(seed() + list.seedSalt(), samples.runtime(), rules), getData(), x, z);
            for (Area area : areas(list, chunk)) {
                IrisFloatingChildBiomes entry = area.entry();
                Column first = area.columns().getFirst();
                List<IrisObjectPlacement> placements = list.placements(entry, entry.getRealBiome(samples.parent(first.x(), first.z()), getData()));
                if (placements.isEmpty()) {
                    continue;
                }
                List<Column> pool = switch (list) {
                    case FLOATING -> area.columns();
                    case TOP -> inside(area, samples, IslandObjectPlacer.AnchorFace.TOP);
                    case BOTTOM -> inside(area, samples, IslandObjectPlacer.AnchorFace.BOTTOM);
                };
                for (IrisObjectPlacement placement : placements) {
                    ObjectSeparation.Roll roll = placement == null ? null : rolls.next(placement).orElse(null);
                    for (int i = 0; roll != null && i < roll.count(); i++) {
                        find(list, entry, placement, roll, pool, samples)
                                .filter(spot -> MantleObjectComponent.allowsObjectPlacement(complex, spot.object(), spot.config(), spot.x(), spot.z()))
                                .ifPresent(action);
                    }
                }
            }
        }
    }

    private static List<Column> columns(FloatingIslandSampleResolver samples, int chunkX, int chunkZ) {
        List<Column> columns = new ArrayList<>();
        for (int z = chunkZ << 4; z < (chunkZ + 1) << 4; z++) {
            for (int x = chunkX << 4; x < (chunkX + 1) << 4; x++) {
                FloatingIslandSample sample = samples.sample(x, z);
                if (sample != null) {
                    columns.add(new Column(x, z, sample));
                }
            }
        }
        return columns;
    }

    /** In the order of the columns: which of two overlapping objects stays depends on who places first. */
    private static List<Area> areas(IslandList list, List<Column> columns) {
        List<Area> areas = new ArrayList<>();
        for (Column column : columns) {
            IrisFloatingChildBiomes entry = list.owner(column.sample());
            if (entry == null) {
                continue;
            }
            Area area = areas.stream().filter(known -> known.entry() == entry).findFirst().orElse(null);
            if (area == null) {
                area = new Area(entry, new ArrayList<>());
                areas.add(area);
            }
            area.columns().add(column);
        }
        return areas;
    }

    /** The columns with the island on all four sides, or all of them on an island too narrow for that. */
    private static List<Column> inside(Area area, FloatingIslandSampleResolver samples, IslandObjectPlacer.AnchorFace face) {
        IrisFloatingChildBiomes entry = area.entry();
        List<Column> inside = area.columns().stream().filter(column ->
                IslandObjectPlacer.matchesAnchor(samples.sample(column.x() + 1, column.z()), entry, face)
                        && IslandObjectPlacer.matchesAnchor(samples.sample(column.x() - 1, column.z()), entry, face)
                        && IslandObjectPlacer.matchesAnchor(samples.sample(column.x(), column.z() + 1), entry, face)
                        && IslandObjectPlacer.matchesAnchor(samples.sample(column.x(), column.z() - 1), entry, face)).toList();
        return inside.isEmpty() ? area.columns() : inside;
    }

    /** Draws an object and finds a column of the island for it, empty when the island is too small or too steep there. */
    private Optional<Spot> find(IslandList list, IrisFloatingChildBiomes entry, IrisObjectPlacement placement, ObjectSeparation.Roll roll, List<Column> pool,
                                FloatingIslandSampleResolver samples) {
        ObjectSeparation.Candidate candidate = roll.next();
        RNG rng = candidate.rng();
        List<Column> choice = roll.isFixed() ? pool.stream().filter(column -> column.x() == candidate.x() && column.z() == candidate.z()).toList() : pool;
        if (choice.isEmpty()) {
            return Optional.empty();
        }
        IrisObject drawn = placement.getObject(this::getData, rng);
        IrisObject scaled = drawn == null ? null : placement.scaleObject(rng, drawn, getDimension());
        IrisObject object = scaled != null && entry.hasObjectShrink() ? entry.getShrinkScale().get(rng, scaled) : scaled;
        if (object == null) {
            return Optional.empty();
        }
        return switch (list) {
            case FLOATING -> {
                Column column = choice.get(rng.i(choice.size()));
                IrisObjectPlacement adrift = placement.toPlacement(object.getLoadKey());
                adrift.setMode(ObjectPlaceMode.FLOATING);
                yield Optional.of(new Spot(list, entry, object, placement, adrift, column.x(), -1, column.z(), -1, rng));
            }
            case TOP -> standing(entry, object, placement, choice, samples, rng);
            case BOTTOM -> hanging(entry, object, placement, choice, samples, rng);
        };
    }

    private static Optional<Spot> standing(IrisFloatingChildBiomes entry, IrisObject object, IrisObjectPlacement placement, List<Column> columns,
                                           FloatingIslandSampleResolver samples, RNG rng) {
        FloatingObjectFootprint footprint = FloatingObjectFootprint.compute(object);
        Column column = columns.get(rng.i(columns.size()));
        int top = column.sample().topY();
        if (!isFootprintFlat(footprint, column.x(), column.z(), top, samples, entry, FOOTPRINT_TOLERANCE)) {
            return Optional.empty();
        }
        return Optional.of(new Spot(IslandList.TOP, entry, object, placement, onIsland(placement, object, ROTATION_NONE),
                column.x() - footprint.getFootKx(), top + 1 - footprint.getFootKy(), column.z() - footprint.getFootKz(), top, rng));
    }

    private static Optional<Spot> hanging(IrisFloatingChildBiomes entry, IrisObject object, IrisObjectPlacement placement, List<Column> columns,
                                          FloatingIslandSampleResolver samples, RNG rng) {
        FloatingObjectFootprint footprint = FloatingObjectFootprint.compute(object);
        IrisObjectRotation rotation = IrisObjectRotation.xFlip180WithY(rng.i(4) * 90);
        for (int attempt = 0; attempt < INVERTED_PICK_ATTEMPTS; attempt++) {
            Column column = columns.get(rng.i(columns.size()));
            int bottom = column.sample().bottomY();
            if (bottom >= 0 && isFootprintFlatBottom(footprint, rotation, column.x(), column.z(), bottom, samples, entry, FOOTPRINT_TOLERANCE)) {
                return Optional.of(new Spot(IslandList.BOTTOM, entry, object, placement, onIsland(placement, object, rotation),
                        invertedBaseX(column.x(), 0, footprint, rotation), invertedBaseY(bottom, footprint, rotation), invertedBaseZ(column.z(), 0, footprint, rotation), bottom, rng));
            }
        }
        return Optional.empty();
    }

    private static IrisObjectPlacement onIsland(IrisObjectPlacement placement, IrisObject object, IrisObjectRotation rotation) {
        IrisObjectPlacement config = placement.toPlacement(object.getLoadKey());
        config.setMode(translateStiltModeForFloating(config.getMode()));
        config.setTranslate(new IrisObjectTranslate());
        config.setRotation(rotation);
        config.setForcePlace(true);
        config.setBottom(false);
        return config;
    }

    private void place(ObjectPassPlacer plan, Spot spot, FloatingIslandSampleResolver samples, FloatingIslandTerrain terrain) {
        if (spot.list() == IslandList.FLOATING) {
            placeAdrift(plan, spot);
            return;
        }
        IslandObjectPlacer island = spot.list() == IslandList.TOP
                ? IslandObjectPlacer.top(plan, samples, terrain, spot.entry(), spot.anchorY())
                : IslandObjectPlacer.bottom(plan, samples, terrain, spot.entry(), spot.anchorY());
        placeOnIsland(spot.object(), spot.x(), spot.y(), spot.z(), island, spot.config(), spot.placement().waterRule(), plan, spot.rng(), getData());
    }

    private void placeAdrift(ObjectPassPlacer plan, Spot spot) {
        IrisObject object = spot.object();
        int id = spot.rng().i(0, Integer.MAX_VALUE);
        FloatingObjectPlacementTransaction transaction = new FloatingObjectPlacementTransaction(plan, plan, spot.placement().waterRule());
        try (GenerationMeter.Section ignored = GenerationMeter.part(GenerationMeter.Stage.FLOATING_OBJECTS, object.getLoadKey())) {
            int resultY = object.place(spot.x(), spot.z(), transaction, spot.config(), spot.rng(), markerWriter(transaction, object, id), null, getData());
            if (resultY < 0) {
                transaction.discard();
            } else {
                transaction.commit();
            }
        } catch (UncheckedIOException failure) {
            transaction.discard();
            throw failure;
        } catch (Throwable e) {
            transaction.discard();
            GenerationFailures.skipPlacement(e, "floating object", object.getLoadKey(), spot.x(), -1, spot.z(), "floating");
        }
    }

    private static BiConsumer<BlockPosition, NativeBlockState> markerWriter(FloatingObjectPlacementTransaction transaction, IrisObject object, int id) {
        String marker = placementMarker(object, id);
        return (position, state) -> {
            if (marker != null && shouldWritePlacementMarker(transaction, state, position.getX(), position.getY(), position.getZ())) {
                transaction.setData(position.getX(), position.getY(), position.getZ(), marker);
            }
        };
    }

    /** The columns of a chunk whose list one entry has. */
    private record Area(IrisFloatingChildBiomes entry, List<Column> columns) {
    }

    private record Column(int x, int z, FloatingIslandSample sample) {
    }

    /**
     * An object with the place an island has for it.
     *
     * @param placement what the pack says
     * @param config    the same, made for this place
     * @param y         -1 where the object finds its own height
     * @param anchorY   the block of the island it stands on or hangs from
     */
    private record Spot(IslandList list, IrisFloatingChildBiomes entry, IrisObject object, IrisObjectPlacement placement, IrisObjectPlacement config,
                        int x, int y, int z, int anchorY, RNG rng) {
    }

    /** @return the placed height, or -1 when the object was rejected or failed */
    static int placeOnIsland(IrisObject obj, int wx, int yv, int wz, IslandObjectPlacer islandPlacer,
                             IrisObjectPlacement config, ObjectWaterRule waterRule,
                             ObjectPassPlacer plan, RNG rng, IrisData data) {
        FloatingObjectPlacementTransaction transaction = new FloatingObjectPlacementTransaction(
                islandPlacer, plan, waterRule);
        BiConsumer<BlockPosition, NativeBlockState> listener = markerWriter(transaction, obj, rng.i(0, Integer.MAX_VALUE));

        try (GenerationMeter.Section ignored = GenerationMeter.part(GenerationMeter.Stage.FLOATING_OBJECTS, obj.getLoadKey())) {
            int resultY = islandPlacer.face() == IslandObjectPlacer.AnchorFace.BOTTOM
                    ? obj.placeOverhead(wx, yv, wz, transaction, config, rng, listener, data)
                    : obj.place(wx, yv, wz, transaction, config, rng, listener, null, data);
            if (resultY < 0) {
                transaction.discard();
            } else {
                transaction.commit();
            }
            return resultY;
        } catch (UncheckedIOException failure) {
            transaction.discard();
            throw failure;
        } catch (Throwable e) {
            transaction.discard();
            GenerationFailures.skipPlacement(e, "floating object", obj.getLoadKey(), wx, yv, wz, "floating");
            return -1;
        }
    }

    static boolean isFootprintFlatBottom(FloatingObjectFootprint fp, IrisObjectRotation rotation,
                                         int pickedX, int pickedZ, int pickBottomY,
                                         IslandObjectPlacer.SampleProvider samples,
                                         IrisFloatingChildBiomes entry, int tolerance) {
        IrisBlockVector anchor = invertedFootprintAnchor(fp, rotation);
        long[] cells = fp.footprintXZ();
        if (cells.length == 0) {
            return false;
        }
        for (int i = 0, n = cells.length; i < n; i++) {
            long encoded = cells[i];
            int kx = (int) (encoded >> 32);
            int kz = (int) (encoded & 0xFFFFFFFFL);
            IrisBlockVector cell = rotation.rotate(new IrisBlockVector(kx, 0, kz), 0, 0, 0);
            int columnX = pickedX + cell.getBlockX() - anchor.getBlockX();
            int columnZ = pickedZ + cell.getBlockZ() - anchor.getBlockZ();
            FloatingIslandSample sample = samples.sample(columnX, columnZ);
            if (!IslandObjectPlacer.matchesAnchor(sample, entry, IslandObjectPlacer.AnchorFace.BOTTOM)) {
                return false;
            }
            int bottomY = sample.bottomY();
            if (bottomY < 0 || Math.abs(bottomY - pickBottomY) > tolerance) {
                return false;
            }
        }
        return true;
    }

    static int invertedBaseX(int minX, int pickedXf, FloatingObjectFootprint fp) {
        return invertedBaseX(minX, pickedXf, fp, IrisObjectRotation.xFlip180());
    }

    static int invertedBaseY(int pickBottomY, FloatingObjectFootprint fp) {
        return invertedBaseY(pickBottomY, fp, IrisObjectRotation.xFlip180());
    }

    static int invertedBaseZ(int minZ, int pickedZf, FloatingObjectFootprint fp) {
        return invertedBaseZ(minZ, pickedZf, fp, IrisObjectRotation.xFlip180());
    }

    static int invertedBaseX(int minX, int pickedXf, FloatingObjectFootprint fp, IrisObjectRotation rotation) {
        return minX + pickedXf - invertedFootprintAnchor(fp, rotation).getBlockX();
    }

    static int invertedBaseY(int pickBottomY, FloatingObjectFootprint fp, IrisObjectRotation rotation) {
        return pickBottomY - 1 - invertedSolidAnchor(fp, rotation).getBlockY();
    }

    static int invertedBaseZ(int minZ, int pickedZf, FloatingObjectFootprint fp, IrisObjectRotation rotation) {
        return minZ + pickedZf - invertedFootprintAnchor(fp, rotation).getBlockZ();
    }

    private static IrisBlockVector invertedFootprintAnchor(FloatingObjectFootprint fp, IrisObjectRotation rotation) {
        return rotation.rotate(new IrisBlockVector(fp.getFootKx(), 0, fp.getFootKz()), 0, 0, 0);
    }

    private static IrisBlockVector invertedSolidAnchor(FloatingObjectFootprint fp, IrisObjectRotation rotation) {
        return rotation.rotate(new IrisBlockVector(fp.getFootKx(), fp.getFootKy(), fp.getFootKz()), 0, 0, 0);
    }

    private static boolean shouldWritePlacementMarker(IObjectPlacer placer, NativeBlockState state, int x, int y, int z) {
        if (state == null) {
            return false;
        }
        NativeBlockState existingState = placer.get(x, y, z);
        boolean wouldReplace = B.isSolid(existingState) && B.isVineBlock(state);
        String material = IrisProceduralBlocks.materialKey(state);
        boolean placesBlock = !material.equals("minecraft:air") && !material.equals("minecraft:cave_air") && !wouldReplace;
        return state.isCustom() || placesBlock;
    }

    static boolean isFootprintFlat(FloatingObjectFootprint fp, int pickedX, int pickedZ, int pickTopY,
                                   IslandObjectPlacer.SampleProvider samples,
                                   IrisFloatingChildBiomes entry, int tolerance) {
        int footKx = fp.getFootKx();
        int footKz = fp.getFootKz();
        long[] cells = fp.footprintXZ();
        if (cells.length == 0) {
            return false;
        }
        for (int i = 0, n = cells.length; i < n; i++) {
            long encoded = cells[i];
            int kx = (int) (encoded >> 32);
            int kz = (int) (encoded & 0xFFFFFFFFL);
            int columnX = pickedX + (kx - footKx);
            int columnZ = pickedZ + (kz - footKz);
            FloatingIslandSample sample = samples.sample(columnX, columnZ);
            if (!IslandObjectPlacer.matchesAnchor(sample, entry, IslandObjectPlacer.AnchorFace.TOP)
                    || Math.abs(sample.topY() - pickTopY) > tolerance) {
                return false;
            }
        }
        return true;
    }

    private static String placementMarker(IrisObject object, int id) {
        if (object == null) {
            return null;
        }
        String key = object.getLoadKey();
        if (key == null || key.isEmpty() || key.equals("null")) {
            return null;
        }
        return key + "@" + id;
    }

    private static ObjectPlaceMode translateStiltModeForFloating(ObjectPlaceMode m) {
        return switch (m) {
            case STILT -> ObjectPlaceMode.MAX_HEIGHT;
            case FAST_STILT -> ObjectPlaceMode.FAST_MAX_HEIGHT;
            case MIN_STILT -> ObjectPlaceMode.MIN_HEIGHT;
            case FAST_MIN_STILT -> ObjectPlaceMode.FAST_MIN_HEIGHT;
            case CENTER_STILT -> ObjectPlaceMode.CENTER_HEIGHT;
            case ERODE_STILT -> ObjectPlaceMode.MAX_HEIGHT;
            case STRUCTURE_PIECE -> ObjectPlaceMode.CENTER_HEIGHT;
            default -> m;
        };
    }

    @Override
    protected int computeRadius() {
        int maxObjectExtent = 0;
        collisionRules = false;
        Map<IslandList, List<IrisObjectPlacement>> spaced = new EnumMap<>(IslandList.class);
        IrisData data = getData();
        FarthestReach farthest = new FarthestReach(data);
        try {
            for (IrisBiome biome : getDimension().getReachableBiomes(this::getData)) {
                KList<IrisFloatingChildBiomes> entries = biome.getFloatingChildBiomes();
                if (entries == null || entries.isEmpty()) {
                    continue;
                }
                for (IrisFloatingChildBiomes entry : entries) {
                    PlacementScan scan = new PlacementScan(farthest, entry.hasObjectShrink() ? entry.getShrinkScale().getMaxScale() : 1D);
                    maxObjectExtent = Math.max(maxObjectExtent, scan.radius(entry.getFloatingObjects(), false));
                    maxObjectExtent = Math.max(maxObjectExtent, scan.radius(entry.getExtraObjects(), true));
                    maxObjectExtent = Math.max(maxObjectExtent, scan.radius(entry.getTopObjectOverrides(), true));
                    maxObjectExtent = Math.max(maxObjectExtent, scan.radius(entry.getBottomObjectOverrides(), true));
                    try {
                        IrisBiome target = entry.getRealBiome(biome, data);
                        if (target != null) {
                            maxObjectExtent = Math.max(maxObjectExtent, scan.radius(entry.resolveTopObjects(target), true));
                            maxObjectExtent = Math.max(maxObjectExtent, scan.radius(entry.resolveBottomObjects(target), true));
                            addSeparated(spaced, entry, target);
                        } else {
                            maxObjectExtent = Math.max(maxObjectExtent, MINIMUM_PLACEMENT_RADIUS);
                        }
                    } catch (Throwable e) {
                        GenerationFailures.rethrowEngineFailure(e);
                        IrisLogging.reportError(e);
                        maxObjectExtent = Math.max(maxObjectExtent, MINIMUM_PLACEMENT_RADIUS);
                    }
                }
            }
        } catch (Throwable e) {
            GenerationFailures.rethrowEngineFailure(e);
            IrisLogging.reportError(e);
            maxObjectExtent = Math.max(maxObjectExtent, MINIMUM_PLACEMENT_RADIUS);
        }
        separated = spaced;
        return farthest.find(getEngineMantle().getEngine(), new PlacementReach(maxObjectExtent, 0)).horizontal();
    }

    private void addSeparated(Map<IslandList, List<IrisObjectPlacement>> spaced, IrisFloatingChildBiomes entry, IrisBiome target) {
        for (IslandList list : IslandList.values()) {
            List<IrisObjectPlacement> known = spaced.computeIfAbsent(list, key -> new ArrayList<>());
            for (IrisObjectPlacement placement : list.placements(entry, target)) {
                if (placement != null && placement.isSeparated() && !placement.isCompatExcluded(getData())
                        && known.stream().noneMatch(other -> other == placement)) {
                    known.add(placement);
                }
            }
        }
    }

    private final class PlacementScan {
        private final FarthestReach farthest;
        private final double shrink;

        private PlacementScan(FarthestReach farthest, double shrink) {
            this.farthest = farthest;
            this.shrink = shrink;
        }

        /** Counts the objects of the placements and returns the least radius they need whatever their size. */
        private int radius(KList<IrisObjectPlacement> placements, boolean anchored) {
            if (placements == null) {
                return MINIMUM_PLACEMENT_RADIUS;
            }
            if (placements.isEmpty()) {
                return 0;
            }
            for (IrisObjectPlacement placement : placements) {
                if (placement == null || placement.getPlace() == null) {
                    continue;
                }
                if (!anchored && MantleObjectComponent.hasCollisionRules(placement)) {
                    collisionRules = true;
                }
                PlacementReach.Profile profile = PlacementReach.profile(placement);
                double scale = placement.getMaximumScale(getDimension());
                farthest.add(placement, extent -> {
                    PlacementReach.Extent scaled = extent.scaled(scale).scaled(shrink);
                    return anchored ? profile.anchored(scaled) : profile.of(scaled);
                });
            }
            return MINIMUM_PLACEMENT_RADIUS;
        }
    }
}
