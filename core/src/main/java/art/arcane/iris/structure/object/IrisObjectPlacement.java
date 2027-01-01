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

package art.arcane.iris.structure.object;

import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.generation.procedural.ProceduralObjectCatalog;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.cave.CarvingMode;
import art.arcane.iris.generation.cave.IrisCaveAnchorMode;
import art.arcane.iris.generation.decoration.IrisHeadroom;
import art.arcane.iris.generation.decoration.IrisStiltSettings;
import art.arcane.iris.generation.decoration.IrisVacuumSettings;
import art.arcane.iris.generation.decoration.tree.IrisTree;
import art.arcane.iris.generation.decoration.tree.IrisTreeSize;
import art.arcane.iris.generation.mantle.CaveRoom;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.IrisNoiseGenerator;
import art.arcane.iris.generation.noise.IrisStyledRange;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisSlopeClip;
import art.arcane.iris.world.loot.IrisLootTable;
import art.arcane.iris.world.loot.IrisVanillaLootTable;

import art.arcane.iris.platform.bukkit.BukkitBlockResolution;

import art.arcane.iris.pack.validation.CompatAction;
import art.arcane.iris.pack.validation.CompatFinding;
import art.arcane.iris.pack.validation.CompatRegistry;
import art.arcane.iris.pack.validation.CompatStatus;
import art.arcane.iris.pack.validation.ContentGate;
import art.arcane.iris.pack.validation.PackCompatReport;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.volmlib.util.cache.AtomicCache;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.structure.placement.LootResolver;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.RegistryListBlockFilter;
import art.arcane.iris.pack.schema.annotation.RegistryListResource;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.iris.generation.block.DataProvider;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.Accessors;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.TreeType;
import org.bukkit.block.data.BlockData;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;
import java.util.function.Function;

@Snippet("object-placer")
@EqualsAndHashCode()
@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
@Description("Represents an iris object placer. It places objects.")
@Data
public class IrisObjectPlacement {
    public static final int MIN_SEPARATION = 0;
    public static final int MAX_SEPARATION = 128;

    private static final String LOOT_TABLE_KEY_KIND = "missing-loot-table";
    @RegistryListResource(IrisObject.class)
    @Required
    @ArrayType(min = 1, type = String.class)
    @Description("List of objects to place")
    private KList<String> place = new KList<>();
    @Description("Rotate this objects placement. A procedural object with stairs, slabs, buds, vines or other blocks that have a shape or a side only turns by quarters: its angle around y goes to the nearest multiple of 90, and an x or z axis that allows any other angle is ignored.")
    private IrisObjectRotation rotation = new IrisObjectRotation();
    @Description("Whether the object may be flipped left to right before it is rotated.")
    private ObjectMirror mirror = ObjectMirror.NONE;
    @Description("Limit the max height or min height of placement.")
    private IrisObjectLimit clamp = new IrisObjectLimit();
    @MinNumber(0)
    @MaxNumber(1)
    @Description("The maximum layer level of a snow filter overtop of this placement. Set to 0 to disable. Max of 1.")
    private double snow = 0;
    @Description("Whether or not this object can be targeted by a dolphin.")
    private boolean isDolphinTarget = false;
    @Description("The slope at which this object can be placed. Range from 0 to 10 by default. Calculated from a 3-block radius from the center of the object placement.")
    private IrisSlopeClip slopeCondition = new IrisSlopeClip();
    @Description("Set to true to add the rotation of the direction of the slope of the terrain (wherever the slope is going down) to the y-axis rotation of the object." +
            "Rounded to 90 degrees. Adds the *min* rotation of the y axis as well (to still allow you to rotate objects nicely). Discards *max* and *interval* on *yaxis*")
    private boolean rotateTowardsSlope = false;
    @MinNumber(0)
    @MaxNumber(1)
    @Description("The chance for this to place in a chunk. If you need multiple per chunk, set this to 1 and use density.")
    private double chance = 1;
    @Description("If set, chance is multiplied by this noise (0 to 1) at the chunk, so objects gather in some areas and thin out in others.")
    private IrisGeneratorStyle chanceStyle = null;
    @MinNumber(MIN_SEPARATION)
    @MaxNumber(MAX_SEPARATION)
    @Description("Minimum distance in blocks between the origins of placements with the same ordered place list, counted apart on the surface and in caves. The larger distance wins across borders. Positive values replace density and densityStyle with one candidate per chunk. Zero disables spacing.")
    private int separation = 0;
    @MinNumber(1)
    @Description("If the chance check passes, place this many in a single chunk. Ignored when separation is set.")
    private int density = 1;
    @Description("If the chance check passes, and you specify this, it picks a number in the range based on noise, and 'density' is ignored.")
    private IrisStyledRange densityStyle = null;
    @Description("When stilting is enabled, this object will define various properties related to it.")
    private IrisStiltSettings stiltSettings;
    @Description("When a VACUUM place mode is used, this defines the deformation radius and falloff.")
    private IrisVacuumSettings vacuumSettings;
    @MaxNumber(64)
    @MinNumber(0)
    @Description("When bore is enabled, expand max-y of the cuboid it removes")
    private int boreExtendMaxY = 0;
    @ArrayType(min = 1, type = IrisObjectMarker.class)
    @Description("Add markers to blocks in this object")
    private KList<IrisObjectMarker> markers = new KList<>();
    @MaxNumber(64)
    @MinNumber(-1)
    @Description("When bore is enabled, lower min-y of the cuboid it removes")
    private int boreExtendMinY = 0;
    @Description("If set to true, objects will place on the terrain height, ignoring the water surface. Parts that would reach out of the water, lie buried in a slope or hang over an edge are left out, and nothing is placed where that would be most of the object. Turn on forcePlace for what stands out of the water on purpose.")
    private boolean underwater = false;
    @Description("If set to true, objects will place in carvings (such as underground) or under an overhang.")
    private CarvingMode carvingSupport = CarvingMode.SURFACE_ONLY;
    @MinNumber(0)
    @MaxNumber(16)
    @Description("Extra buffer, in blocks, around this object's base footprint that must also be solid, un-carved ground. 0 checks only the footprint itself.")
    private int surfaceSupportBuffer = 2;
    @MinNumber(1)
    @MaxNumber(16)
    @Description("Minimum thickness, in blocks, of un-carved ground required under every column of this object's base footprint.")
    private int surfaceSupportDepth = 2;
    @Description("Set to false to let this placement sit over carved surface openings such as cave entrances.")
    private boolean requireSurfaceSupport = true;
    @ArrayType(min = 0, type = String.class)
    @RegistryListBlockFilter
    @Description("Ground whitelist: the object only places when the block it rests on, under its origin, is listed here. onwater objects rest on the fluid surface, so the fluid block is checked; underwater objects rest on the floor below the fluid. Entries are block IDs, block states such as minecraft:farmland[moisture=7], or block tags such as #minecraft:dirt. Empty allows any block. Applies to surface, cave and ceiling placements, with or without forcePlace; FLOATING and fromBottom placements have no ground and ignore it.")
    private KList<String> groundWhitelist = new KList<>();
    @ArrayType(min = 0, type = String.class)
    @RegistryListBlockFilter
    @Description("Ground blacklist: the object never places when the block it rests on, under its origin, is listed here. Checks the same block as groundWhitelist, takes the same entries and wins when a block is on both lists.")
    private KList<String> groundBlacklist = new KList<>();
    @Description("Check groundWhitelist and groundBlacklist under every column the object covers, canopy included, instead of only under its origin. With a warp, every column the warp can move a block onto is checked as well.")
    private boolean groundFilterFootprint = false;
    @Description("When carving placement is enabled, select which carved-space anchor this placement targets.")
    private IrisCaveAnchorMode caveAnchorMode = IrisCaveAnchorMode.PROFILE_DEFAULT;
    @Description("When carving placement is enabled, how high the cave must be at the anchor for this object to go there. Surface placements ignore it.")
    private IrisHeadroom headroom = new IrisHeadroom();
    @Description("If this is defined, this object wont place on the terrain heightmap, but instead on this virtual heightmap")
    private IrisNoiseGenerator heightmap;
    @Description("If set to true, Iris will try to fill the insides of 'rooms' and 'pockets' where air should fit based off of raytrace checks. This prevents a village house placing in an area where a tree already exists, and instead replaces the parts of the tree where the interior of the structure is. \n\nThis operation does not affect warmed-up generation speed however it does slow down loading objects.")
    private boolean smartBore = false;
    @Description("If set to true, what the object empties in water fills with that water instead of air, as it does with underwater. Blocks that can hold water always hold the water they stand in.")
    private boolean waterloggable = false;
    @Description("If set to true, objects will place on the fluid height level Such as boats.")
    private boolean onwater = false;
    @Description("If set to true, this object will only place parts of itself where blocks already exist. Warning: Melding is very performance intensive!")
    private boolean meld = false;
    @Description("If set to true, this object will get placed from the bottom of the world up")
    private boolean fromBottom;
    @Description("If set to true, this object will place from the ground up instead of height checks when not y locked to the surface. This is not compatable with X and Z axis rotations (it may look off)")
    private boolean bottom = false;
    @Description("If set to true, air will be placed before the schematic places.")
    private boolean bore = false;
    @Description("Use a generator to warp the field of coordinates. Using simplex for example would make a square placement warp like a flag")
    private IrisGeneratorStyle warp = new IrisGeneratorStyle(NoiseStyle.FLAT);
    @Description("The placement mode")
    private ObjectPlaceMode mode = ObjectPlaceMode.CENTER_HEIGHT;
    @ArrayType(min = 1, type = IrisObjectReplace.class)
    @Description("Find and replace blocks")
    private KList<IrisObjectReplace> edit = new KList<>();
    @Description("Translate this object's placement")
    private IrisObjectTranslate translate = new IrisObjectTranslate();
    @Description("Explicit object scale. When omitted, the dimension's allObjectScaleFactor applies. Any authored scale, including size 1, overrides that factor.")
    private IrisObjectScale scale;
    @ArrayType(min = 1, type = IrisObjectLoot.class)
    @Description("The loot tables to apply to these objects")
    private KList<IrisObjectLoot> loot = new KList<>();
    @ArrayType(min = 1, type = IrisObjectVanillaLoot.class)
    @Description("The vanilla loot tables to apply to these objects")
    private KList<IrisObjectVanillaLoot> vanillaLoot = new KList<>();
    @Description("Whether the given loot tables override any and all other loot tables available in the dimension, region or biome.")
    private boolean overrideGlobalLoot = false;
    @Description("This object / these objects override the following trees when they grow...")
    @ArrayType(min = 1, type = IrisTree.class)
    private KList<IrisTree> trees = new KList<>();
    @RegistryListResource(IrisObject.class)
    @ArrayType(type = String.class)
    @Description("List of objects to this object is allowed to collied with")
    private KList<String> allowedCollisions = new KList<>();
    @RegistryListResource(IrisObject.class)
    @ArrayType(type = String.class)
    @Description("List of objects to this object is forbidden to collied with")
    private KList<String> forbiddenCollisions = new KList<>();
    @Description("Ignore any placement restrictions for this object")
    private boolean forcePlace = false;
    /** Whether the land stays where the object is empty and not cleared. Set for the pieces of structures that leave their land as it is. */
    private transient boolean keepingLand = false;
    private transient AtomicCache<TableCache> cache = new AtomicCache<>();
    private transient AtomicCache<CompatStatus> compatCache = new AtomicCache<>();
    private transient volatile ObjectGroundFilter groundFilterCache;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private transient volatile KList<String> compatPlaceCache;

    /**
     * Version-content gate verdict for this placement on the running server. The placement's own generated blocks
     * (every option of the {@code edit[].replace} palettes and of the stilts) exclude the whole placement when one of the game is unavailable, and
     * leave their palette when one of a mod is; each object in {@code place} is then dropped when its .iob palette carries
     * a key that neither resolves nor is rewritten by a matching {@code edit} rule with chance 1. Match sides ({@code edit[].find}, {@code markers[].mark})
     * never count. Cached per placement.
     */
    public CompatStatus evaluateCompat(IrisData data) {
        return compatCache.aquire(() -> computeCompat(data));
    }

    /** True when nothing in this placement can generate on the running server. */
    public boolean isCompatExcluded(IrisData data) {
        return evaluateCompat(data).excluded();
    }

    /** A placement whose containers are filled from {@code table} alone. */
    public static IrisObjectPlacement filledFrom(String table) {
        IrisObjectPlacement placement = new IrisObjectPlacement();
        placement.setOverrideGlobalLoot(true);
        if (ObjectFixture.isGameTable(table)) {
            IrisObjectVanillaLoot loot = new IrisObjectVanillaLoot();
            loot.setName(table);
            placement.getVanillaLoot().add(loot);
        } else {
            placement.getLoot().add(new IrisObjectLoot().setName(table));
        }
        return placement;
    }

    /** The {@code place} pool with objects that cannot generate on the running server removed. */
    public KList<String> compatPlace(IrisData data) {
        evaluateCompat(data);
        KList<String> survivors = compatPlaceCache;
        return survivors == null ? place : survivors;
    }

    private CompatStatus computeCompat(IrisData data) {
        if (data == null) {
            compatPlaceCache = place;
            return CompatStatus.OK;
        }

        ContentGate gate = data.getContentGate();
        PackCompatReport report = data.getCompatReport();

        if (gate == null || !gate.ready()) {
            // Registry not bound or not ready: UNKNOWN is never MISSING, so nothing is gated.
            report.markIncomplete("registry not ready while evaluating object placements");
            compatPlaceCache = place;
            return CompatStatus.OK;
        }

        String subject = compatSubject();
        KList<CompatFinding> reasons = new KList<>();
        CompatFinding blockedEdit = IrisObjectCompat.evaluateEditPalettes(edit, data, gate, "placement", subject, "", reasons);
        CompatFinding blockedStilts = evaluateStilts(data, gate, subject, reasons);
        IrisObjectCompat.record(report, reasons);

        if (blockedEdit != null || blockedStilts != null) {
            compatPlaceCache = new KList<>();
            return CompatStatus.excludedBy(reasons);
        }

        KList<CompatFinding> objectReasons = new KList<>();
        KList<String> survivors = IrisObjectCompat.survivors(place, edit, data, subject, objectReasons);
        reasons.addAll(objectReasons);

        if (survivors.isEmpty() && !place.isEmpty()) {
            CompatFinding firstDrop = objectReasons.stream().filter(finding -> finding.action() == CompatAction.DROPPED)
                    .findFirst().orElseThrow();
            CompatFinding excluded = new CompatFinding(firstDrop.registry(), firstDrop.key(), CompatAction.EXCLUDED,
                    "placement", subject, "no objects remain");
            report.record(excluded);
            reasons.add(excluded);
            compatPlaceCache = new KList<>();
            return CompatStatus.excludedBy(reasons);
        }

        compatPlaceCache = survivors.size() == place.size() ? place : survivors;
        return new CompatStatus(false, reasons);
    }

    /** Stilts that lost every block of theirs take the last layer of the object. */
    private CompatFinding evaluateStilts(IrisData data, ContentGate gate, String subject, KList<CompatFinding> reasons) {
        IrisMaterialPalette stilts = stiltSettings == null ? null : stiltSettings.getPalette();
        if (stilts == null || stilts.getPalette() == null || stilts.getPalette().isEmpty()) {
            return null;
        }
        CompatFinding blocked = IrisObjectCompat.evaluatePalette(stilts.getPalette(), data, gate, "placement", subject,
                "stiltSettings.palette", reasons);
        if (stilts.getPalette().isEmpty()) {
            stiltSettings.setPalette(null);
        }
        return blocked;
    }

    /** The subject a finding names: the single object, or the whole place list when there is more than one. */
    private String compatSubject() {
        if (place.isEmpty()) {
            return "";
        }
        return place.size() == 1 ? place.getFirst() : place.toString(", ");
    }

    public ObjectWaterRule waterRule() {
        if (forcePlace) {
            return ObjectWaterRule.FORCED;
        }
        return underwater || onwater ? ObjectWaterRule.ENTERS_WATER : ObjectWaterRule.KEEP_OUT;
    }

    public ObjectGroundFilter groundFilter() {
        ObjectGroundFilter filter = groundFilterCache;
        if (filter == null) {
            filter = ObjectGroundFilter.of(groundWhitelist, groundBlacklist);
            groundFilterCache = filter;
            if (!filter.isEmpty() && (fromBottom || mode == ObjectPlaceMode.FLOATING)) {
                String message = "Ground filter ignored: " + groundFilterSubject() + " mode="
                        + (fromBottom ? "fromBottom" : mode.name());
                IrisLogging.warnOnce("ground-filter.ignored:" + message, () -> message);
            }
        }
        return filter;
    }

    /**
     * Warns once when the filter can never match the block this placement rests on. Telling fluids from other
     * blocks needs the platform registries, so this runs when the filter is used rather than when it is built.
     * Warnings are keyed on their message because procedural placements rebuild the filter per chunk.
     */
    void auditGroundFilter(ObjectGroundFilter filter) {
        // forcePlace skips the onwater check, so a forced onwater object can rest on dry ground.
        int resting = underwater ? ObjectGroundFilter.RESTS_ON_FLOOR
                : onwater && !forcePlace ? ObjectGroundFilter.RESTS_ON_FLUID : 0;
        if (resting == 0 || !filter.claimAudit(resting)) {
            return;
        }
        String subject = groundFilterSubject();
        String message = null;
        if (resting == ObjectGroundFilter.RESTS_ON_FLOOR && filter.whitelistOnlyFluids()) {
            message = "Ground filter never matches: " + subject + " underwater objects rest on the floor, whitelist="
                    + filter.whitelist();
        } else if (resting == ObjectGroundFilter.RESTS_ON_FLUID && filter.whitelistWithoutFluids()) {
            message = "Ground filter never matches: " + subject + " onwater objects rest on the fluid surface, whitelist="
                    + filter.whitelist();
        } else if (resting == ObjectGroundFilter.RESTS_ON_FLUID && !filter.blacklistedFluids().isEmpty()) {
            message = "Ground filter rejects the fluid: " + subject + " onwater objects rest on the fluid surface, blacklist="
                    + filter.blacklistedFluids();
        }
        if (message != null) {
            String warning = message;
            IrisLogging.warnOnce("ground-filter.unmatchable:" + warning, () -> warning);
        }
    }

    /** Names this placement in ground filter warnings. */
    String groundFilterSubject() {
        return "place=" + place.toString(",");
    }

    public IrisObjectPlacement setGroundWhitelist(KList<String> groundWhitelist) {
        this.groundWhitelist = groundWhitelist;
        groundFilterCache = null;
        return this;
    }

    public IrisObjectPlacement setGroundBlacklist(KList<String> groundBlacklist) {
        this.groundBlacklist = groundBlacklist;
        groundFilterCache = null;
        return this;
    }

    public boolean hasGroundFilter() {
        return !groundFilter().isEmpty();
    }

    /** FLOATING, STRUCTURE_PIECE and fromBottom placements never rest on terrain. */
    public boolean groundFilterApplies() {
        return hasGroundFilter() && !fromBottom && mode != ObjectPlaceMode.FLOATING
                && mode != ObjectPlaceMode.STRUCTURE_PIECE;
    }

    public IrisObjectPlacement toPlacement(String... place) {
        IrisObjectPlacement p = new IrisObjectPlacement();
        p.setPlace(new KList<>(place));
        p.setMode(mode);
        p.setEdit(edit);
        p.setTranslate(translate);
        p.setScale(scale);
        p.setWarp(warp);
        p.setBore(bore);
        p.setMeld(meld);
        p.setWaterloggable(waterloggable);
        p.setOnwater(onwater);
        p.setFromBottom(fromBottom);
        p.setBottom(bottom);
        p.setSmartBore(smartBore);
        p.setCarvingSupport(carvingSupport);
        p.setSurfaceSupportBuffer(surfaceSupportBuffer);
        p.setSurfaceSupportDepth(surfaceSupportDepth);
        p.setRequireSurfaceSupport(requireSurfaceSupport);
        p.setGroundWhitelist(groundWhitelist);
        p.setGroundBlacklist(groundBlacklist);
        p.setGroundFilterFootprint(groundFilterFootprint);
        p.setCaveAnchorMode(caveAnchorMode);
        p.setHeadroom(headroom);
        p.setUnderwater(underwater);
        p.setHeightmap(heightmap);
        p.setBoreExtendMaxY(boreExtendMaxY);
        p.setBoreExtendMinY(boreExtendMinY);
        p.setStiltSettings(stiltSettings);
        p.setVacuumSettings(vacuumSettings);
        p.setDensity(density);
        p.setDensityStyle(densityStyle);
        p.setChance(chance);
        p.setChanceStyle(chanceStyle);
        p.setSeparation(separation);
        p.setSnow(snow);
        p.setClamp(clamp);
        p.setRotation(rotation);
        p.setMirror(mirror);
        p.setSlopeCondition(slopeCondition);
        p.setRotateTowardsSlope(rotateTowardsSlope);
        p.setDolphinTarget(isDolphinTarget);
        p.setMarkers(markers);
        p.setLoot(loot);
        p.setVanillaLoot(vanillaLoot);
        p.setOverrideGlobalLoot(overrideGlobalLoot);
        p.setTrees(trees);
        p.setAllowedCollisions(allowedCollisions);
        p.setForbiddenCollisions(forbiddenCollisions);
        p.setForcePlace(forcePlace);
        p.groundFilterCache = groundFilter();
        return p;
    }

    /** Engines seed the surface warp from their component seed; engine-less tools use the caller's seed. */
    public CNG getSurfaceWarp(RNG rng, PackRuntime runtime) {
        Engine engine = runtime.engine();
        long seed = engine == null ? rng.getSeed() : engine.getSeedManager().getComponent() + 1024L;
        return runtime.surfaceWarp(this, seed);
    }

    public CNG createSurfaceWarp(long seed, PackRuntime runtime) {
        return getWarp().create(new RNG(seed), runtime);
    }

    public IrisObject getObject(DataProvider g, RNG random) {
        return getObject(g, random, null);
    }

    /** @param room the cave the object stands in, which a recipe with a room param is grown for; null elsewhere */
    public IrisObject getObject(DataProvider g, RNG random, @Nullable CaveRoom room) {
        IrisData data = g.getData();
        String key = drawnPlace(data, random);
        if (key == null) {
            return null;
        }
        IrisObject object;
        if (!ProceduralObjectCatalog.isProceduralKey(key)) {
            object = data.getObjectLoader().load(key);
        } else {
            object = room == null ? data.loadObject(key, random) : data.loadObject(key, room.height(), random);
        }
        return mirror == null ? object : mirror.drawn(object, random);
    }

    /** The key of the object {@link #getObject(DataProvider, RNG)} gives for the same random, found without baking a recipe. */
    public String drawnKey(DataProvider g, RNG random) {
        IrisData data = g.getData();
        String key = drawnPlace(data, random);
        return ProceduralObjectCatalog.isProceduralKey(key) ? data.drawnKey(key, random) : key;
    }

    private String drawnPlace(IrisData data, RNG random) {
        KList<String> pool = compatPlace(data);
        return pool.isEmpty() ? null : pool.get(random.nextInt(pool.size()));
    }

    public IrisObject scaleObject(RNG random, IrisObject object, IrisDimension dimension) {
        return scale == null
                ? IrisObjectScale.getFixed(object, dimension == null ? 1D : dimension.getAllObjectScaleFactor())
                : scale.get(random, object);
    }

    public double getMaximumScale(IrisDimension dimension) {
        return scale == null
                ? dimension == null ? 1D : dimension.getAllObjectScaleFactor()
                : scale.getMaxScale();
    }

    public boolean matches(IrisTreeSize size, TreeType type) {
        for (IrisTree i : getTrees()) {
            if (i.matches(size, type)) {
                return true;
            }
        }

        return false;
    }

    public boolean isSeparated() {
        return separation > 0;
    }

    public int getDensity() {
        if (densityStyle == null) {
            return density;
        }
        return densityStyle.getMid();
    }

    public int getDensity(RNG rng, double x, double z, PackRuntime runtime) {
        if (densityStyle == null) {
            return density;
        }

        return (int) Math.round(densityStyle.get(rng, x, z, runtime));
    }

    TableCache getCache(IrisData manager) {
        return cache.aquire(() -> {
            TableCache cache = new TableCache();

            cache.merge(getCache(manager, getVanillaLoot(), IrisObjectPlacement::getVanillaTable));
            cache.merge(getCache(manager, getLoot(), manager.getLootLoader()::load));

            return cache;
        });
    }

    private TableCache getCache(IrisData manager, KList<? extends IObjectLoot> list, Function<String, IrisLootTable> loader) {
        TableCache tc = new TableCache();

        for (IObjectLoot loot : list) {
            if (loot == null || loot.getWeight() <= 0)
                continue;
            IrisLootTable table = loader.apply(loot.getName());
            if (table == null) {
                IrisLogging.warnOnce(IrisData.onceKey(manager, LOOT_TABLE_KEY_KIND, loot.getName()),
                        "Couldn't find loot table " + loot.getName());
                continue;
            }
            if (table.isCompatExcluded()) {
                continue;
            }

            if (loot.getFilter().isEmpty()) //Table applies to all containers
            {
                tc.global.put(table, loot.getWeight());
            } else if (!loot.isExact()) //Table is meant to be by type
            {
                for (NativeBlockState filterState : loot.getFilter(manager)) {
                    BlockData filterData = (BlockData) filterState.nativeHandle();
                    if (!tc.basic.containsKey(filterData.getMaterial())) {
                        tc.basic.put(filterData.getMaterial(), new WeightedTables());
                    }

                    tc.basic.get(filterData.getMaterial()).put(table, loot.getWeight());
                }
            } else //Filter is exact
            {
                for (NativeBlockState filterState : loot.getFilter(manager)) {
                    BlockData filterData = (BlockData) filterState.nativeHandle();
                    if (!tc.exact.containsKey(filterData.getMaterial())) {
                        tc.exact.put(filterData.getMaterial(), new KMap<>());
                    }

                    if (!tc.exact.get(filterData.getMaterial()).containsKey(filterData)) {
                        tc.exact.get(filterData.getMaterial()).put(filterData, new WeightedTables());
                    }

                    tc.exact.get(filterData.getMaterial()).get(filterData).put(table, loot.getWeight());
                }
            }
        }
        return tc;
    }

    @Nullable
    private static IrisVanillaLootTable getVanillaTable(String name) {
        return Optional.ofNullable(NamespacedKey.fromString(name))
                .map(Bukkit::getLootTable)
                // Hand over the key, not the LootTable: IrisVanillaLootTable holds no Bukkit fields.
                .map(table -> new IrisVanillaLootTable(String.valueOf(table.getKey())))
                .orElse(null);
    }

    /**
     * Gets the loot table that should be used for the block
     *
     * @param state       The block state of the block
     * @param dataManager Iris Data Manager
     * @return The loot table it should use.
     */
    public IrisLootTable getTable(NativeBlockState state, IrisData dataManager, RNG rng) {
        TableCache cache = getCache(dataManager);
        BlockData data = (BlockData) state.nativeHandle();
        if (BukkitBlockResolution.isStorageChest(data)) {
            IrisLootTable picked = null;
            if (cache.exact.containsKey(data.getMaterial()) && cache.exact.get(data.getMaterial()).containsKey(data)) {
                picked = cache.exact.get(data.getMaterial()).get(data).pullRandom(rng);
            } else if (cache.basic.containsKey(data.getMaterial())) {
                picked = cache.basic.get(data.getMaterial()).pullRandom(rng);
            } else if (!cache.global.isEmpty()) {
                picked = cache.global.pullRandom(rng);
            }

            return picked;
        }

        return null;
    }

    private static class TableCache {
        final transient WeightedTables global = new WeightedTables();
        final transient KMap<Material, WeightedTables> basic = new KMap<>();
        final transient KMap<Material, KMap<BlockData, WeightedTables>> exact = new KMap<>();

        private void merge(TableCache other) {
            global.merge(other.global);
            basic.merge(other.basic, WeightedTables::merge);
            exact.merge(other.exact, (a, b) -> a.merge(b, WeightedTables::merge));
        }
    }

    private static final class WeightedTables {
        private final KList<WeightedTable> tables = new KList<>();

        private void put(IrisLootTable table, int weight) {
            tables.add(new WeightedTable(table, weight));
        }

        private IrisLootTable pullRandom(RNG rng) {
            WeightedTable picked = LootResolver.pickWeighted(tables, WeightedTable::weight, rng);
            return picked == null ? null : picked.table();
        }

        private boolean isEmpty() {
            return tables.isEmpty();
        }

        private WeightedTables merge(WeightedTables other) {
            tables.addAll(other.tables);
            return this;
        }
    }

    private record WeightedTable(IrisLootTable table, int weight) {
    }
}
