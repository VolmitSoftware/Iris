package art.arcane.iris.pack.datapack.export.compile.structure;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.pack.datapack.export.StructureTemplateEncoder;
import art.arcane.iris.pack.datapack.export.TemplateCell;
import art.arcane.iris.pack.datapack.export.TileEntityNbt;
import art.arcane.iris.pack.datapack.export.VanillaBlockState;
import art.arcane.iris.pack.datapack.export.VanillaResourceIdentifier;
import art.arcane.iris.pack.datapack.export.compile.PackCompileContext;
import art.arcane.iris.pack.datapack.export.compile.object.FixtureCompiler;
import art.arcane.iris.pack.datapack.export.compile.object.LootCompiler;
import art.arcane.iris.pack.datapack.export.compile.object.WideObjectStructures;
import art.arcane.iris.pack.datapack.export.ir.BinaryResource;
import art.arcane.iris.pack.datapack.export.ir.ExportDiagnostic;
import art.arcane.iris.pack.datapack.export.ir.ExportLimit;
import art.arcane.iris.pack.datapack.export.ir.JsonResource;
import art.arcane.iris.structure.layout.DungeonWay;
import art.arcane.iris.structure.layout.FlatLayoutTerrain;
import art.arcane.iris.structure.layout.IrisAssemblyLayout;
import art.arcane.iris.structure.layout.IrisDungeonLayout;
import art.arcane.iris.structure.layout.LayoutPlacer;
import art.arcane.iris.structure.layout.LayoutSite;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.ObjectFixture;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.nbt.tag.CompoundTag;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Exports structures with a layout, which Minecraft cannot plan: a few sites are built beforehand and saved whole, and
 * every start picks one of them.
 */
final class LayoutStructures {
    private static final String FOLDER = "layout/";
    private static final String ANCHOR = "layout/anchor";
    private static final int SITES = 5;
    private static final int ATTEMPTS = 3 * SITES;
    /** Minecraft builds a structure no further than eight chunks from where it starts, somewhere in that chunk. */
    private static final int RADIUS = 7 * 16;
    private static final int MAX_REACH = 8 * 16 - 1;
    /** Levelled land takes up twelve blocks of the distance a structure may have. */
    private static final int MAX_LEVELLED_DISTANCE = WideObjectStructures.MAX_DISTANCE - 12;
    /** The start height counts from the block above the one a site starts from. */
    private static final int GROUND_LEVEL_DELTA = 1;
    /** Ground high over the start of a site that has no way up to it. */
    private static final FlatLayoutTerrain BURIED = new FlatLayoutTerrain(FlatLayoutTerrain.SAMPLE.y() + 1000,
            FlatLayoutTerrain.SAMPLE.minY(), FlatLayoutTerrain.SAMPLE.maxY());
    private static final Comparator<IrisBlockVector> POSITION_ORDER = Comparator
            .comparingInt(IrisBlockVector::getBlockY)
            .thenComparingInt(IrisBlockVector::getBlockX)
            .thenComparingInt(IrisBlockVector::getBlockZ);

    private final PackCompileContext context;
    private final LootCompiler loot;
    private final FixtureCompiler fixtures;
    private final StructureTemplateEncoder encoder = new StructureTemplateEncoder();
    private final Map<Key, Optional<Baked>> baked = new HashMap<>();

    LayoutStructures(PackCompileContext context) {
        this.context = context;
        loot = new LootCompiler(context.namespace(), context.data());
        fixtures = new FixtureCompiler(context.data(), loot);
    }

    /**
     * @param lowest  the lowest height an underground site may have its floor at; unused on the surface
     * @param highest the highest
     * @param onFloor whether a surface site stands on the ground under water
     * @return the structure's definition; empty when it cannot be exported, which is reported
     */
    Optional<JsonObject> structure(IrisStructure structure, boolean underground, int lowest, int highest, boolean onFloor, String biomes) {
        Optional<Baked> sites = baked.computeIfAbsent(new Key(structure.getLoadKey(), underground), ignored -> baked(structure, underground));
        if (sites.isEmpty()) {
            return Optional.empty();
        }
        Baked layout = sites.get();
        String anchor = context.namespace() + ":" + ANCHOR;
        if (!underground) {
            return Optional.of(WideObjectStructures.jigsaw(new WideObjectStructures.SinglePiece(biomes, layout.pool(),
                    Math.clamp(layout.reach(), 1, MAX_LEVELLED_DISTANCE), WideObjectStructures.absolute(0),
                    Optional.of(onFloor ? "OCEAN_FLOOR_WG" : "WORLD_SURFACE_WG"), Optional.of(anchor), "surface_structures", "beard_thin")));
        }
        int bottom = Math.max(lowest, context.dimensionDef().minY() + layout.below());
        int top = Math.min(highest, context.dimensionDef().minY() + context.dimensionDef().height() - 1 - layout.above());
        if (bottom > top) {
            report(structure, "Its sites are " + (layout.below() + layout.above() + 1) + " blocks high and do not fit between "
                    + lowest + " and " + highest + ", so it is not exported");
            return Optional.empty();
        }
        return Optional.of(WideObjectStructures.jigsaw(new WideObjectStructures.SinglePiece(biomes, layout.pool(),
                Math.clamp(layout.reach(), 1, WideObjectStructures.MAX_DISTANCE),
                WideObjectStructures.uniformHeight(bottom + GROUND_LEVEL_DELTA, top + GROUND_LEVEL_DELTA),
                Optional.empty(), Optional.of(anchor), "underground_structures", "none")));
    }

    void emitLoot() {
        context.jsonResources().addAll(loot.resources());
    }

    /** A structure that cannot be built costs the export that structure and nothing else. */
    private Optional<Baked> baked(IrisStructure structure, boolean underground) {
        try {
            return bake(structure, underground);
        } catch (RuntimeException failure) {
            report(structure, "It is not exported, because its layout could not be built: "
                    + (failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage()));
            return Optional.empty();
        }
    }

    private Optional<Baked> bake(IrisStructure structure, boolean underground) {
        String path = FOLDER + VanillaResourceIdentifier.sanitizePath(structure.getLoadKey()) + (underground ? "_underground" : "");
        Set<ExportDiagnostic> lost = new LinkedHashSet<>();
        Set<String> foreign = new TreeSet<>();
        IrisDungeonLayout dungeon = structure.getLayout().getDungeon();
        IrisAssemblyLayout assembly = structure.getLayout().getAssembly();
        boolean sealed = dungeon != null && dungeon.getEntrance().getWay() == DungeonWay.NONE || assembly != null && assembly.liesBuried();
        FlatLayoutTerrain terrain = underground && sealed ? BURIED : FlatLayoutTerrain.SAMPLE;
        List<byte[]> templates = new ArrayList<>(SITES);
        int reach = 0;
        int below = 0;
        int above = 0;
        for (long seed = 1; seed <= ATTEMPTS && templates.size() < SITES; seed++) {
            LayoutSite planned = LayoutPlacer.sample(context.data(), structure, terrain, RADIUS, seed).site();
            LayoutCanvas.Site site = planned == null ? null : build(structure, planned, terrain, underground, seed, lost, foreign);
            if (site == null || site.reach() > MAX_REACH) {
                continue;
            }
            byte[] template = encode(structure, site);
            if (templates.stream().anyMatch(known -> Arrays.equals(known, template))) {
                continue;
            }
            templates.add(template);
            reach = Math.max(reach, site.reach());
            below = Math.max(below, site.below());
            above = Math.max(above, site.above());
        }
        if (templates.isEmpty()) {
            report(structure, "No site of its layout fits within " + Math.min(RADIUS, structure.getMaxSizeChunks() * 16)
                    + " blocks of its center, so it is not exported");
            return Optional.empty();
        }
        JsonArray elements = new JsonArray(templates.size());
        for (int index = 0; index < templates.size(); index++) {
            String name = path + "/" + index;
            context.binaryResources().add(new BinaryResource("data/" + context.namespace() + "/structure/" + name + ".nbt", templates.get(index)));
            elements.add(WideObjectStructures.weighted(WideObjectStructures.element(context.namespace() + ":" + name,
                    WideObjectStructures.processors(new JsonArray())), 1));
        }
        context.jsonResources().add(new JsonResource("data/" + context.namespace() + "/worldgen/template_pool/" + path + ".json",
                WideObjectStructures.pool(elements)));
        context.diagnostics().addAll(lost);
        if (!foreign.isEmpty()) {
            context.diagnostics().add(new ExportDiagnostic(ExportDiagnostic.Severity.WARNING, ExportLimit.CUSTOM_BLOCK, resource(structure),
                    "Blocks outside Minecraft are left out of the template: " + String.join(", ", foreign)));
        }
        report(structure, "Its layout exports as " + templates.size() + " fixed sites that repeat across the world"
                + (underground ? "" : ". They are built for level ground, so Minecraft levels the land under them instead of fitting them to it,"
                + " and ground they raise or lower is grass, dirt and stone in every biome. Trees can grow into them, and rivers can run through them"));
        if (dungeon != null || assembly != null && assembly.isBuried()) {
            report(structure, "Caves that cut into it stay open, because its walls are only closed against them while Iris generates"
                    + (dungeon != null && sealed && dungeon.getEntrance().getCaveReach() > 0
                    ? ". The way from its first room into a nearby cave is dug then too, so in the export nothing leads into it" : ""));
        }
        return Optional.of(new Baked(context.namespace() + ":" + path, reach, below, above));
    }

    private LayoutCanvas.Site build(IrisStructure structure, LayoutSite site, FlatLayoutTerrain terrain, boolean underground, long seed,
                                    Set<ExportDiagnostic> lost, Set<String> foreign) {
        LayoutCanvas canvas = new LayoutCanvas(FlatLayoutTerrain.SAMPLE.y(), underground);
        LayoutPlacer.write(context.data(), structure, site, terrain, canvas, seed);
        List<ExportDiagnostic> found = new ArrayList<>();
        for (PlacedStructurePiece piece : site.pieces()) {
            contents(piece, canvas, found);
        }
        IrisObjectPlacement placement = structure.createLootPlacement(structure.getLoadKey());
        LootCompiler.LootScope scope = new LootCompiler.LootScope(context.dimension(), null, null);
        Map<String, Optional<String>> tables = new TreeMap<>();
        canvas.fill(state -> LootCompiler.container(state)
                ? tables.computeIfAbsent(state.name(), block -> loot.binding(placement, block, scope, found)).flatMap(table -> filled(state, table))
                : Optional.empty());
        if (tables.values().stream().anyMatch(Optional::isPresent)) {
            found.add(new ExportDiagnostic(ExportDiagnostic.Severity.INFO, ExportLimit.LAYOUT_STRUCTURE, resource(structure),
                    "Containers without loot of their own use the tables of the structure and the dimension, not those of the region or biome"));
        }
        lost.addAll(found);
        return canvas.site(context.namespace() + ":" + ANCHOR, foreign);
    }

    private static Optional<CompoundTag> filled(VanillaBlockState state, String table) {
        return TileEntityNbt.toNbt(state.name(), Map.of("LootTable", table));
    }

    /** What the blocks of a piece hold, unless a later piece took their place. */
    private void contents(PlacedStructurePiece piece, LayoutCanvas canvas, List<ExportDiagnostic> found) {
        IrisObject object = piece.getObject();
        if (object.getDetails() == null) {
            return;
        }
        String resource = resource(object);
        Map<IrisBlockVector, ObjectFixture> ordered = new TreeMap<>(POSITION_ORDER);
        ordered.putAll(object.getDetails().fixtures());
        ordered.forEach((position, fixture) -> {
            IrisBlockVector turned = piece.getRotation().rotate(position.clone());
            TemplateCell cell = new TemplateCell(piece.getX() + turned.getBlockX(), piece.getY() + turned.getBlockY(), piece.getZ() + turned.getBlockZ());
            NativeBlockState block = object.getBlocks().get(position);
            NativeBlockState written = canvas.written(cell);
            if (block == null || written == null || B.isAir(written) || !name(block).equals(name(written))) {
                return;
            }
            if (fixture.single()) {
                fixtures.tile(VanillaBlockState.parse(written.key()), fixture, resource, found).ifPresent(tile -> canvas.hold(cell, tile));
            }
            if (fixture.marker() != null) {
                canvas.settle(cell, fixtures.inhabitants(fixture.marker(), cell, resource, found));
            }
        });
    }

    private static String name(NativeBlockState state) {
        String key = state.key();
        int properties = key.indexOf('[');
        return properties < 0 ? key : key.substring(0, properties);
    }

    private byte[] encode(IrisStructure structure, LayoutCanvas.Site site) {
        try {
            return encoder.encode(site.volume(), site.buried(), context.capabilities().target());
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not encode a site of structure " + structure.getLoadKey(), exception);
        }
    }

    private void report(IrisStructure structure, String message) {
        context.diagnostics().add(new ExportDiagnostic(ExportDiagnostic.Severity.WARNING, ExportLimit.LAYOUT_STRUCTURE, resource(structure), message));
    }

    private static String resource(IrisStructure structure) {
        return "structures/" + structure.getLoadKey();
    }

    private static String resource(IrisObject object) {
        String key = object.getLoadKey();
        return key == null || key.indexOf('#') < 0 ? key : key.substring(0, key.indexOf('#'));
    }

    private record Key(String structure, boolean underground) {
    }

    /** The sites of a layout, and the most any of them reaches from the floor it starts on. */
    private record Baked(String pool, int reach, int below, int above) {
    }
}
