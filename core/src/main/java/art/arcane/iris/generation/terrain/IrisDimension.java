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

package art.arcane.iris.generation.terrain;

import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.cave.CaveHost;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.world.entity.IrisSpawnGroup;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeCustom;
import art.arcane.iris.generation.biome.IrisCustomBiomeAliasResolver;
import art.arcane.iris.generation.biome.IrisFloatingChildBiomes;
import art.arcane.iris.generation.biome.IrisSurfaceLayerFallback;
import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.generation.decoration.IrisDecorationPart;
import art.arcane.iris.generation.decoration.IrisDepositGenerator;
import art.arcane.iris.generation.decoration.IrisDepositVariant;
import art.arcane.iris.generation.decoration.IrisOreGenerator;
import art.arcane.iris.generation.decoration.IrisOreBands;
import art.arcane.iris.generation.decoration.tree.IrisTreeSettings;
import art.arcane.iris.generation.subterrain.IrisSubterrainFeature;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyPolicy;
import art.arcane.iris.generation.image.IrisImageMap;
import art.arcane.iris.generation.image.IrisImageMapApplication;
import art.arcane.iris.generation.image.IrisImageMapBinding;
import art.arcane.iris.generation.image.IrisLandmark;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.IrisShapedGeneratorStyle;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.generation.terrain.transform.IrisTerrainTransform;
import art.arcane.iris.pack.validation.CompatPools;
import art.arcane.iris.pack.value.IrisRange;
import art.arcane.iris.pack.value.Weighted;
import art.arcane.iris.pack.value.WeightedReference;
import art.arcane.iris.structure.nativegen.IrisImportedFeatureControl;
import art.arcane.iris.structure.nativegen.IrisImportedStructureControl;
import art.arcane.iris.structure.object.IrisObjectScale;
import art.arcane.iris.structure.object.IrisStaticObject;
import art.arcane.iris.structure.object.IrisStaticObjectLayer;
import art.arcane.iris.structure.placement.IrisStructurePlacement;
import art.arcane.iris.studio.StudioMode;
import art.arcane.iris.world.IrisEnvironment;
import art.arcane.iris.world.IrisWorldBoundary;
import art.arcane.iris.world.entity.IrisSpawner;
import art.arcane.iris.world.loot.IrisBlockDrops;
import art.arcane.iris.world.loot.IrisLootReference;

import art.arcane.iris.pack.datapack.IrisDatapackCompiler.DimensionHeight;
import art.arcane.iris.pack.validation.CompatFinding;
import art.arcane.iris.pack.validation.CompatStatus;
import art.arcane.iris.pack.validation.ContentGate;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.PlatformGenerationRegistry;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.iris.pack.datapack.IDataFixer;
import art.arcane.iris.pack.datapack.IDataFixer.Dimension;
import art.arcane.volmlib.util.cache.AtomicCache;
import art.arcane.iris.world.history.GenerationRegistryContractFactory;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.iris.pack.schema.annotation.FreeText;
import art.arcane.iris.pack.schema.annotation.MapKeys;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.IntegerOptions;
import art.arcane.iris.pack.schema.annotation.RegistryKey;
import art.arcane.iris.pack.schema.annotation.RegistryListResource;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.schema.annotation.StringOptions;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.collection.KSet;
import art.arcane.iris.generation.block.DataProvider;
import art.arcane.volmlib.util.io.IO;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;
import art.arcane.volmlib.util.mantle.flag.MantleFlag;
import art.arcane.volmlib.util.mantle.flag.ReservedFlag;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import lombok.Data;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.Accessors;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

@Accessors(chain = true)
@NoArgsConstructor
@Description("Represents a dimension")
@Data
@EqualsAndHashCode(callSuper = false, doNotUseGetters = true)
@ToString(doNotUseGetters = true)
public class IrisDimension extends IrisRegistrant implements CaveHost {
    private static final Pattern RESOURCE_KEY_PATTERN = Pattern.compile("[a-z0-9_.-]+:[a-z0-9/._-]+");

    private final transient AtomicCache<IrisStaticObjectLayer> staticObjectLayer = new AtomicCache<>();
    private final transient AtomicCache<Double> sinr = new AtomicCache<>();
    private final transient AtomicCache<Double> cosr = new AtomicCache<>();
    private final transient AtomicCache<Double> rad = new AtomicCache<>();
    private final transient AtomicCache<Boolean> undergroundSpawnTables = new AtomicCache<>();
    private final transient AtomicCache<Boolean> wallDecorators = new AtomicCache<>();
    private final transient AtomicCache<Set<String>> structureBiomeKeys = new AtomicCache<>();
    private final transient AtomicCache<Map<String, IrisDimensionCarvingEntry>> carvingEntryIndex = new AtomicCache<>();
    private final transient AtomicCache<KList<IrisOreGenerator>> surfaceOreCache = new AtomicCache<>();
    private final transient AtomicCache<KList<IrisOreGenerator>> undergroundOreCache = new AtomicCache<>();
    private final transient AtomicCache<IrisOreBands> surfaceOreBandsCache = new AtomicCache<>();
    private final transient AtomicCache<IrisOreBands> undergroundOreBandsCache = new AtomicCache<>();
    @MinNumber(2)
    @Required
    @FreeText
    @Description("The human readable name of this dimension")
    private String name = "A Dimension";
    @MinNumber(IrisDimensionType.MIN_LOGICAL_HEIGHT)
    @MaxNumber(IrisDimensionType.MAX_HEIGHT)
    @Description("Maximum height at which players can be teleported to through gameplay.")
    private int logicalHeight = 256;
    @Description("If set to true, Iris will remove chunks to allow visualizing cross sections of chunks easily")
    private boolean debugChunkCrossSections = false;
    @Description("Vertically split up the biome palettes with barrier blocks in between to visualize them. The gap size comes from explodeBiomePaletteSize.")
    private boolean explodeBiomePalettes = false;
    @Description("Studio Mode for testing different parts of the world")
    private StudioMode studioMode = StudioMode.NORMAL;
    @MinNumber(1)
    @MaxNumber(16)
    @Description("Customize the palette height explosion")
    private int explodeBiomePaletteSize = 3;
    @MinNumber(2)
    @MaxNumber(16)
    @Description("Every X/Z % debugCrossSectionsMod == 0 cuts the chunk")
    private int debugCrossSectionsMod = 3;
    @Description("Tree growth override settings")
    private IrisTreeSettings treeSettings = new IrisTreeSettings();
    @Description("Spawn Entities in this dimension over time. Iris will continually replenish these mobs just like vanilla does.")
    @ArrayType(min = 1, type = String.class)
    @RegistryListResource(IrisSpawner.class)
    private KList<String> entitySpawners = new KList<>();
    @Description("Reference loot tables in this area")
    private IrisLootReference loot = new IrisLootReference();
    @MinNumber(0)
    @Description("The version of this dimension. Changing this will stop users from accidentally upgrading (and breaking their worlds).")
    private int version = 1;
    @MapKeys(MapKeys.Kind.BLOCK)
    @RegistryKey("block")
    @Description("When a block key does not exist on the running Minecraft version, generate this block state instead. Keys are base block keys such as minecraft:sulfur; values are full block states. Applies to every palette, decorator, deposit, replace rule and object in this pack. Content that uses a missing block with no fallback here (and no per-entry backup) is excluded from generation on that version and listed at startup.")
    private KMap<String, String> blockFallbacks = new KMap<>();
    @Description("When true, the pack refuses to load if this Minecraft version lacks content it uses and no fallback covers it, instead of generating without that content. Declared fallbacks (blockFallbacks, block backup) still apply.")
    private boolean requireAllContent = false;
    @ArrayType(min = 1, type = IrisBlockDrops.class)
    @Description("Define custom block drops for this dimension")
    private KList<IrisBlockDrops> blockDrops = new KList<>();
    @Description("Should bedrock be generated or not.")
    private boolean bedrock = true;
    @MinNumber(0)
    @MaxNumber(1)
    @Description("The land chance. Up to 1.0 for total land or 0.0 for total sea")
    private double landChance = 0.625;
    @Description("The placement style of regions")
    private IrisGeneratorStyle regionStyle = NoiseStyle.CELLULAR_IRIS.style();
    @Description("The placement style of land/sea")
    private IrisGeneratorStyle continentalStyle = NoiseStyle.CELLULAR_IRIS.style();
    @Description("The noise style used to select land biomes within a region")
    private IrisGeneratorStyle landBiomeStyle = NoiseStyle.CELLULAR_IRIS.style();
    @Description("The noise style used to select shore biomes within a region")
    private IrisGeneratorStyle shoreBiomeStyle = NoiseStyle.CELLULAR_IRIS.style();
    @Description("The noise style used to select sea biomes within a region")
    private IrisGeneratorStyle seaBiomeStyle = NoiseStyle.CELLULAR_IRIS.style();
    @Description("The noise style used to select cave biomes within a region")
    private IrisGeneratorStyle caveBiomeStyle = NoiseStyle.CELLULAR_IRIS.style();
    @Description("Instead of filling objects with air, fills them with cobweb so you can see them")
    private boolean debugSmartBore = false;
    @Description("Generate decorations or not")
    private boolean decorate = true;
    @Description("When true, every ore block the generator would place (terrain ores, deposits, ores inside objects) is replaced with its base material such as stone, deepslate or netherrack, so drop-control plugins like HiddenOre can manage ore rewards themselves")
    private boolean hideOresForHiddenOre = false;
    @Description("Use post processing or not")
    private boolean postProcessing = true;
    @Description("Add slabs in post processing")
    private boolean postProcessingSlabs = true;
    @Description("Add painted walls in post processing")
    private boolean postProcessingWalls = true;
    @Description("Enable or disable all carving for this dimension")
    private boolean carvingEnabled = true;
    @ArrayType(type = IrisDimensionCarvingEntry.class, min = 1)
    @Description("Dimension-level cave biome carving overrides with absolute world Y ranges")
    private KList<IrisDimensionCarvingEntry> carving = new KList<>();

    @MinNumber(0)
    @MaxNumber(128)
    @Description("Maximum variation in blocks at the top of the highest carving band. Seeded noise rolls the ceiling and blends patches of adjoining biomes. Zero keeps absolute bounds.")
    private int carvingCeilingVariation = 0;

    @Description("Blend adjoining cave profiles in dimension bands and use seeded 3D noise to vary walls where cave designs meet.")
    private boolean varyCaveWalls = false;

    @ArrayType(type = IrisSubterrainFeature.class, min = 1)
    @Description("Deterministic bounded underground features with owned geometry, biome, fluids and room formations.")
    private KList<IrisSubterrainFeature> subterrainFeatures = new KList<>();
    @ArrayType(type = String.class, min = 1)
    @RegistryListResource(IrisCave.class)
    @Description("Keys under caves/. Select at most one noise profile and any number of tunnel or cavern designs.")
    private KList<String> caves = new KList<>();

    @Description("ADD inherits named shapes. REPLACE starts a fresh list. DISABLE suppresses inherited shapes here. Noise profiles use their original precedence.")
    private CaveHost.Mode caveMode = CaveHost.Mode.ADD;

    @EqualsAndHashCode.Exclude
    private transient CaveHost.Bindings caveBindings = CaveHost.Bindings.EMPTY;

    @Override
    public void bindCaves(ResourceLoader<IrisCave> loader) {
        caveBindings = CaveHost.Bindings.resolve(caves, loader);
    }

    public IrisCaveProfile getCaveProfile() {
        return caveBindings.noise() == null ? caveProfile : caveBindings.noise();
    }

    @Description("Inline noise profile. Leave disabled when using a named noise profile.")
    private IrisCaveProfile caveProfile = new IrisCaveProfile();
    @Description("Water that follows how rain drains across the terrain: rivers and streams that step through every elevation, and ponds and lakes at any height.")
    private IrisHydrology hydrology = null;
    @Description("Water settings for this dimension: rainfall, pond density, where streams and ponds may form, and the fluid that fills them. Regions and biomes inherit every value they leave unset.")
    private IrisHydrologyPolicy hydrologyPolicy = null;
    @Description("Optional external terrain transformation with an exact provider version and pack-owned settings.")
    private IrisTerrainTransform terrainTransform;
    @Description("Refuse to place surface objects and trees over carved surface openings.")
    private boolean requireObjectSurfaceSupport = true;
    @MinNumber(0)
    @MaxNumber(16)
    @Description("Minimum surface-support buffer, in blocks, applied to every surface object placement in this dimension. A placement may ask for more but never less.")
    private int objectSurfaceSupportBuffer = 2;
    @MinNumber(IrisObjectScale.MINIMUM_FACTOR)
    @MaxNumber(IrisObjectScale.MAXIMUM_FACTOR)
    @Description("Default size factor for objects in this dimension. 0.5 halves their size and 2 doubles it. Any explicit object or placement scale, including 1, overrides this factor. Jigsaw structures are excluded.")
    private double allObjectScaleFactor = 1D;
    @Description("The world environment")
    private IrisEnvironment environment = IrisEnvironment.NORMAL;
    @Required
    @ArrayType(min = 1, type = IrisRegionEntry.class)
    @Description("Define all of the regions to include in this dimension, each as a region name or an object with a region and a weight. Dimensions -> Regions -> Biomes -> Objects etc")
    private KList<IrisRegionEntry> regions = new KList<>();
    @Required
    @MinNumber(0)
    @MaxNumber(1024)
    @Description("The fluid (sea level) height for this dimension, in world Y. Water fills every sea column up to this height, so 63 puts the water surface at world Y 63.")
    private int fluidHeight = 63;
    @Description("Define the min and max Y bounds of this dimension. Please keep in mind that Iris internally generates from 0 to (max - min). \n\nFor example at -64 to 320, Iris is internally generating to 0 to 384, then on outputting chunks, it shifts it down by the min height (64 blocks). The default is -64 to 320. \n\nfluidHeight stays in world Y: the engine converts it internally by subtracting the min height, so a fluid height of 63 shows up in the world at Y 63.")
    private IrisRange dimensionHeight = new IrisRange(-64, 320);
    @Description("Define options for this dimension")
    private IrisDimensionTypeOptions dimensionOptions = new IrisDimensionTypeOptions();
    @RegistryKey(value = "dimension_type", shortNames = false)
    @Description("Borrow an existing registered dimension type, such as minecraft:the_end or a mod's aether:the_aether, instead of generating one from dimensionOptions. Sky, fog, lighting, and client effects then come from that type, and dimensionOptions and fullbright are ignored. dimensionHeight.min must equal the type's min_y and dimensionHeight.max must not exceed its top; a mismatch is refused when the world loads. Leave empty to generate a dimension type. Modded servers only.")
    private String borrowedDimensionType = "";
    @Description("Configure and enforce the native Minecraft world border. When omitted, Iris leaves the native border unchanged.")
    private IrisWorldBoundary worldBoundary = null;
    @ArrayType(type = IrisImageMapBinding.class)
    @Description("Bind reusable image-map resources to typed world-generation inputs")
    private KList<IrisImageMapBinding> imageMaps = new KList<>();
    @ArrayType(type = IrisLandmark.class)
    @Description("Seeded image-map templates and their attached objects for the host dimension")
    private KList<IrisLandmark> landmarks = new KList<>();
    @ArrayType(type = IrisStaticObject.class)
    @Description("Static objects placed at absolute world coordinates in newly generated chunks. Each entry transforms its own copy; later entries win where objects overlap. Reloading does not rewrite existing chunks or repair player edits.")
    private KList<IrisStaticObject> staticObjects = new KList<>();
    @Description("When true, sets the dimension's ambient light to maximum, making all blocks fully lit regardless of light level.")
    private boolean fullbright = false;
    @RegistryListResource(IrisDimension.class)
    @Description("When set, generates the referenced dimension's terrain upside-down at the world ceiling, creating a nether-like canopy. Use the dimension's load key (e.g., 'overworld'). Set to 'none' to disable.")
    private String upperDimension = "none";
    @MinNumber(0)
    @MaxNumber(256)
    @Description("Minimum air gap in blocks between the lower terrain surface and the upper terrain surface.")
    private int upperDimensionGap = 32;
    @Description("When true, cave carving cuts through the upper dimension terrain. When false, cave carving leaves the upper terrain unchanged, including its biome terrain3D openings.")
    private boolean upperDimensionCarving = false;
    @Description("When true, objects from the mantle (structures, trees, etc.) can be placed in the upper dimension terrain zone. When false, the upper terrain is protected from object placement.")
    private boolean upperDimensionObjects = false;
    @Description("When true, upper-dimension objects force-place regardless of placement restrictions (slope, underwater, clamp, collisions, carving). Normal dimension objects always place first; upper objects place second and may clip or occlude lower-dimension placements when this is enabled.")
    private boolean upperObjectsForcePlace = false;
    @Description("Stack dimension terrain upright in declared top-to-bottom order. The final dimension key must reference this dimension.")
    private IrisDimensionStack dimensionStack = null;
    @RegistryListResource(IrisBiome.class)
    @Description("Keep this either undefined or empty. Setting any biome name into this will force iris to only generate the specified biome. Great for testing.")
    private String focus = "";
    @RegistryListResource(IrisRegion.class)
    @Description("Keep this either undefined or empty. Setting any region name into this will force iris to only generate the specified region. Great for testing.")
    private String focusRegion = "";
    @MinNumber(0.0001)
    @MaxNumber(512)
    @Description("Zoom in or out the biome size. Higher = bigger biomes")
    private double biomeZoom = 1D;
    @MinNumber(1)
    @MaxNumber(8)
    @IntegerOptions({1, 2, 4, 8})
    @Description("Procedural terrain height sampling interval in blocks: 1, 2, 4, or 8. 1 retains full detail. Larger intervals interpolate between shared samples, reducing generation work and smoothing small height features. Image maps retain their configured sampling. Set before creating a world.")
    private int terrainSamplingStep = 1;
    @MinNumber(4)
    @MaxNumber(32)
    @IntegerOptions({4, 8, 16, 32})
    @Description("Biome height-bound sampling interval in blocks: 4, 8, 16, or 32. 4 retains the original biome blending. Larger intervals interpolate the configured generator bounds between shared anchors, smoothing small biome-height features. Generator interpolation styles and radii remain active at the anchors. Set before creating a world.")
    private int biomeBoundsSamplingStep = 4;
    @MinNumber(1)
    @MaxNumber(8)
    @IntegerOptions({1, 2, 4, 8})
    @Description("Vertical cave density sampling interval in blocks: 1, 2, 4, or 8. Larger intervals interpolate density while retaining cave module bounds, surface protection, and fluid rules. Changes cave geometry. Set before creating a world.")
    private int caveDensitySamplingStep = 1;
    @MinNumber(0)
    @MaxNumber(360)
    @Description("You can rotate the input coordinates by an angle. This can make terrain appear more natural (less sharp corners and lines). This literally rotates the entire dimension by an angle. Hint: Try 12 degrees or something not on a 90 or 45 degree angle.")
    private double dimensionAngleDeg = 0;
    @Required
    @Description("Define the mode of this dimension (required!)")
    private IrisDimensionMode mode = new IrisDimensionMode();
    @MinNumber(0)
    @MaxNumber(8192)
    @Description("Coordinate fracturing applies noise to the input coordinates. This creates the 'iris swirls' and wavy features. The distance pushes these waves further into places they shouldnt be. This is a block value multiplier.")
    private double coordFractureDistance = 20;
    @MinNumber(0.0001)
    @MaxNumber(512)
    @Description("Coordinate fracturing zoom. Higher = less frequent warping, Lower = more frequent and rapid warping / swirls.")
    private double coordFractureZoom = 8;
    @MinNumber(0.0001)
    @MaxNumber(512)
    @Description("This zooms in the land space")
    private double landZoom = 1;
    @MinNumber(0.0001)
    @MaxNumber(512)
    @Description("This zooms oceanic biomes")
    private double seaZoom = 1;
    @MinNumber(0.0001)
    @MaxNumber(512)
    @Description("Zoom in continents")
    private double continentZoom = 1;
    @MinNumber(0.0001)
    @MaxNumber(512)
    @Description("Change the size of regions")
    private double regionZoom = 1;
    @Description("Disable this to stop placing objects, entities, features & updates")
    private boolean useMantle = true;
    @Description("Prevent Leaf decay as if placed in creative mode")
    private boolean preventLeafDecay = false;
    @ArrayType(min = 1, type = IrisDepositGenerator.class)
    @Description("Define global deposit generators")
    private KList<IrisDepositGenerator> deposits = new KList<>();
    @ArrayType(min = 1, type = IrisDepositVariant.class)
    @Description("Dimension-wide deposit ore remap rules. Each entry declares a vertical band and a source->replacement block id map. Applied after biome and region rules; first matching dimension rule wins.")
    private KList<IrisDepositVariant> depositVariants = new KList<>();
    @ArrayType(min = 1, type = IrisShapedGeneratorStyle.class)
    @Description("Overlay additional noise on top of the interoplated terrain.")
    private KList<IrisShapedGeneratorStyle> overlayNoise = new KList<>();
    @Description("The palette of blocks for 'stone'")
    private IrisMaterialPalette rockPalette = new IrisMaterialPalette().qclear().qadd("stone");
    @Description("What a column surfaces with when every biome layer is rejected. Biomes may override this.")
    private IrisSurfaceLayerFallback surfaceLayerFallback = IrisSurfaceLayerFallback.ROCK;
    @Description("The dimension fluid block palette used for ocean columns and cave aquifers.")
    private IrisMaterialPalette fluidPalette = new IrisMaterialPalette().qclear().qadd("water");
    @Description("Collection of ores to be generated")
    @ArrayType(type = IrisOreGenerator.class, min = 1)
    private KList<IrisOreGenerator> ores = new KList<>();
    @Description("Dimension-wide Iris structure placements, independent of biome/region placements")
    @ArrayType(type = IrisStructurePlacement.class, min = 1)
    private KList<IrisStructurePlacement> structures = new KList<>();
    @Description("Controls native vanilla, mod, and ingested datapack structure generation for this dimension. Every registered structure is enabled by default; 'disabled' is the sole generation deny list and autocompletes live structure keys.")
    private IrisImportedStructureControl importedStructures = new IrisImportedStructureControl();
    @Description("Controls native vanilla, mod, and ingested datapack PLACED FEATURE generation (ores, trees, plants, springs, geodes) for this dimension. Disabled by default: leaving this out generates exactly the terrain Iris always has. Set 'enabled' true to run the vanilla decoration feature pass over Iris terrain. Carvers are never imported.")
    private IrisImportedFeatureControl importedFeatures = new IrisImportedFeatureControl();
    @ArrayType(type = String.class, min = 1)
    @FreeText
    @Description("External HTTP(S) or file URL datapack sources owned by this dimension. Bukkit registers their resources server-wide, but Iris excludes their structure sets and definitions from generation and locate state in vanilla worlds and Iris dimensions that do not declare the same source. Local ZIPs under Iris/datapacks/imports are discovered automatically and enabled for every Iris dimension. Editable auto-import is limited to resources supplied by configured or discovered sources. Any registered datapack structure can be placed directly through nativeStructures without conversion. Replacing native generation requires a dimension-level structure placement with nativeSuppression set to REPLACE_SOURCE; provenance alone never disables native structures.")
    private KList<String> datapackImports = new KList<>();
    @MinNumber(0)
    @MaxNumber(318)
    @Description("The subterranean fluid (cave lava) layer height, in engine-local Y where 0 is the bottom of the dimension, not world Y. With the default -64..320 height, 8 means world Y -56.")
    private int caveLavaHeight = 8;
    @ArrayType(type = String.class)
    @StringOptions({"CARVED", "FLOATING_OBJECT", "JIGSAW", "LOOSE_ROCK", "OBJECT", "RIVER_HYDROLOGY"})
    @Description("Collection of disabled components")
    private KList<MantleFlag> disabledComponents = new KList<>();

    public int getMaxHeight() {
        return (int) getDimensionHeight().getMax();
    }

    public int getMinHeight() {
        return (int) getDimensionHeight().getMin();
    }

    public IrisStaticObjectLayer getStaticObjectLayer(IrisData data) {
        return staticObjectLayer.aquire(() -> IrisStaticObjectLayer.compile(this, data));
    }

    public double getAllObjectScaleFactor() {
        return IrisObjectScale.requireValidFactor(allObjectScaleFactor, "allObjectScaleFactor");
    }

    public IrisDimension setAllObjectScaleFactor(double factor) {
        allObjectScaleFactor = IrisObjectScale.requireValidFactor(factor, "allObjectScaleFactor");
        staticObjectLayer.reset();
        return this;
    }

    /**
     * Runs the version-content gate over every static object so the pack report lists the entries this server cannot
     * place. The static layer makes the same decision when it compiles; validation calls this on its detached loader
     * so the boot listing is complete without compiling a layer.
     */
    public void evaluateStaticObjectsCompat(IrisData data) {
        if (staticObjects == null) {
            return;
        }

        for (int index = 0; index < staticObjects.size(); index++) {
            IrisStaticObject entry = staticObjects.get(index);

            if (entry != null) {
                entry.evaluateCompat(data, getLoadKey(), index);
            }
        }
    }

    public IrisDimension setStaticObjects(KList<IrisStaticObject> staticObjects) {
        this.staticObjects = staticObjects;
        staticObjectLayer.reset();
        return this;
    }

    public Map<String, IrisDimensionCarvingEntry> getCarvingEntryIndex() {
        return carvingEntryIndex.aquire(() -> {
            Map<String, IrisDimensionCarvingEntry> index = new HashMap<>();
            KList<IrisDimensionCarvingEntry> entries = getCarving();
            if (entries == null || entries.isEmpty()) {
                return index;
            }

            for (IrisDimensionCarvingEntry entry : entries) {
                if (entry == null) {
                    continue;
                }

                String entryId = entry.getId();
                if (entryId == null || entryId.isBlank()) {
                    continue;
                }

                index.put(entryId.trim(), entry);
            }

            return index;
        });
    }

    public void setCarving(KList<IrisDimensionCarvingEntry> carving) {
        this.carving = carving == null ? new KList<>() : carving;
        carvingEntryIndex.reset();
    }

    public NativeBlockState generateOres(int x, int y, int z, RNG rng, PackRuntime runtime, boolean surface) {
        KList<IrisOreGenerator> localOres = surface ? getSurfaceOres() : getUndergroundOres();
        return generateOres(localOres, x, y, z, rng, runtime);
    }

    public NativeBlockState generateSurfaceOres(int x, int y, int z, RNG rng, PackRuntime runtime) {
        return generateOres(getSurfaceOres(), x, y, z, rng, runtime);
    }

    public NativeBlockState generateUndergroundOres(int x, int y, int z, RNG rng, PackRuntime runtime) {
        return generateOres(getUndergroundOres(), x, y, z, rng, runtime);
    }

    public boolean hasSurfaceOres() {
        return !getSurfaceOres().isEmpty();
    }

    public boolean hasUndergroundOres() {
        return !getUndergroundOres().isEmpty();
    }

    private NativeBlockState generateOres(KList<IrisOreGenerator> localOres, int x, int y, int z, RNG rng, PackRuntime runtime) {
        if (localOres.isEmpty()) {
            return null;
        }

        int oreCount = localOres.size();
        for (int oreIndex = 0; oreIndex < oreCount; oreIndex++) {
            IrisOreGenerator oreGenerator = localOres.get(oreIndex);
            NativeBlockState ore = oreGenerator.generate(x, y, z, rng, runtime);
            if (ore != null) {
                return ore;
            }
        }
        return null;
    }

    public void setOres(KList<IrisOreGenerator> ores) {
        this.ores = ores == null ? new KList<>() : ores;
        surfaceOreCache.reset();
        undergroundOreCache.reset();
        surfaceOreBandsCache.reset();
        undergroundOreBandsCache.reset();
    }

    public IrisOreBands getSurfaceOreBands() {
        return surfaceOreBandsCache.aquire(() -> IrisOreBands.of(getSurfaceOres()));
    }

    public IrisOreBands getUndergroundOreBands() {
        return undergroundOreBandsCache.aquire(() -> IrisOreBands.of(getUndergroundOres()));
    }

    private KList<IrisOreGenerator> getSurfaceOres() {
        return getOres(true);
    }

    private KList<IrisOreGenerator> getUndergroundOres() {
        return getOres(false);
    }

    private KList<IrisOreGenerator> getOres(boolean surface) {
        AtomicCache<KList<IrisOreGenerator>> oreCache = surface ? surfaceOreCache : undergroundOreCache;
        return oreCache.aquire(() -> {
            KList<IrisOreGenerator> filtered = new KList<>();
            KList<IrisOreGenerator> localOres = ores;
            int oreCount = localOres.size();
            for (int oreIndex = 0; oreIndex < oreCount; oreIndex++) {
                IrisOreGenerator oreGenerator = localOres.get(oreIndex);
                if (oreGenerator.isGenerateSurface() == surface) {
                    filtered.add(oreGenerator);
                }
            }

            return filtered;
        });
    }

    public int getBiomeBoundsSamplingStep() {
        if (biomeBoundsSamplingStep != 4 && biomeBoundsSamplingStep != 8
                && biomeBoundsSamplingStep != 16 && biomeBoundsSamplingStep != 32) {
            throw new IllegalArgumentException("Biome bounds sampling step must be 4, 8, 16, or 32");
        }
        return biomeBoundsSamplingStep;
    }

    public int getFluidHeight() {
        return fluidHeight - (int) dimensionHeight.getMin();
    }

    public double getDimensionAngle() {
        return rad.aquire(() -> Math.toRadians(dimensionAngleDeg));
    }

    public boolean hasFocusRegion() {
        return !focusRegion.equals("");
    }

    public String getFocusRegion() {
        return focusRegion;
    }

    /** The region of a focus biome: of several that qualify the one listed first. */
    public IrisRegion resolveFocusRegion(IrisBiome biome, DataProvider provider) {
        String biomeKey = Objects.requireNonNull(biome, "focus biome").getLoadKey();
        KList<IrisRegion> available = getAllRegions(provider);
        KList<String> listed = getRegionKeys();
        available.sort(Comparator.comparingInt(region -> {
            int position = listed.indexOf(region.getLoadKey());
            return position < 0 ? listed.size() : position;
        }));
        IrisRegion found = FocusRegions.find(this, biomeKey, available, ShoreBiomeLineages.biomes(provider));
        if (found != null) {
            return found;
        }
        IrisData data = provider.getData();
        IrisRegion region = FocusRegions.around(this, biomeKey);
        region.setLoader(data);
        region.setLoadFile(new File(data.getDataFolder(), data.getRegionLoader().getFolderName() + "/" + region.getLoadKey() + ".json"));
        return region;
    }

    public double sinRotate() {
        return sinr.aquire(() -> Math.sin(getDimensionAngle()));
    }

    public double cosRotate() {
        return cosr.aquire(() -> Math.cos(getDimensionAngle()));
    }

    public KList<IrisRegion> getAllRegions(DataProvider g) {
        KMap<String, IrisRegion> regions = new KMap<>();

        if (g == null) {
            return regions.v();
        }
        IrisData data = g.getData();
        if (data == null || data.getRegionLoader() == null) {
            return regions.v();
        }

        KList<String> regionKeys = getRegionKeys();
        for (int index = 0; index < regionKeys.size(); index++) {
            String key = regionKeys.get(index);
            IrisRegion region = data.getRegionLoader().load(key);
            if (region == null) {
                continue;
            }
            if (region.isCompatExcluded()) {
                CompatPools.drop(data, region, "dimension", getLoadKey(),
                        "regions[" + index + "] " + key, null);
                continue;
            }
            regions.put(key, region);
        }
        for (IrisImageMapBinding binding : allImageMapBindings()) {
            if (binding == null || binding.getApplication() != IrisImageMapApplication.REGION) {
                continue;
            }
            IrisImageMap map = data.getImageMapLoader().load(binding.getMap());
            if (map == null || map.getColors() == null) {
                continue;
            }
            for (String target : imageMapTargets(map)) {
                String key = localImageMapTarget(target);
                IrisRegion region = data.getRegionLoader().load(key);
                if (region != null && !region.isCompatExcluded()) {
                    regions.put(key, region);
                }
            }
        }
        if (hasFocusRegion()) {
            IrisRegion focus = data.getRegionLoader().load(getFocusRegion());
            if (focus != null && !focus.isCompatExcluded()) {
                regions.put(getFocusRegion(), focus);
            }
        }
        return regions.v();
    }

    public KList<IrisRegion> getAllAnyRegions() {
        KList<IrisRegion> r = new KList<>();

        for (String i : getRegionKeys()) {
            r.add(IrisData.loadAnyRegion(i, getLoader()));
        }

        return r;
    }

    public KList<IrisBiome> getAllBiomes(DataProvider g) {
        if (g == null) {
            return new KList<>();
        }
        IrisData data = g.getData();
        if (data == null || data.getBiomeLoader() == null) {
            return new KList<>();
        }
        return data.getBiomeLoader().loadAll(data.getBiomeLoader().getPossibleKeys());
    }

    public KList<IrisBiome> getReachableBiomes(DataProvider g) {
        KMap<String, IrisBiome> biomes = new KMap<>();
        if (g == null) {
            return biomes.v();
        }

        IrisData data = g.getData();
        if (data == null || data.getRegionLoader() == null || data.getBiomeLoader() == null) {
            return biomes.v();
        }

        Deque<String> pending = new ArrayDeque<>();
        addReachableBiomeKey(pending, getFocus());
        addReachableBiomeKeys(pending, getCaveBindings().biomes());
        KList<IrisRegion> regions = getAllRegions(g);
        for (IrisRegion region : regions) {
            if (region == null) {
                continue;
            }
            addReachableBiomeKeys(pending, region.getNaturalBiomeIds());
            addReachableBiomeKeys(pending, region.getCaveBindings().biomes());
        }
        addReachableBiomeKeys(pending, ShoreBiomeLineages.placed(this, regions, g));
        addReachableBiomeKeys(pending, getImageMapBiomeKeys(g));
        if (getHydrology() != null) {
            addReachableBiomeKeys(pending, getHydrology().waterCaveBiomes());
        }

        KList<IrisDimensionCarvingEntry> carvingEntries = getCarving();
        if (carvingEntries != null) {
            for (IrisDimensionCarvingEntry entry : carvingEntries) {
                if (entry != null && entry.isEnabled()) {
                    addReachableBiomeKey(pending, entry.getBiome());
                }
            }
        }

        if (getSubterrainFeatures() != null) {
            for (IrisSubterrainFeature feature : getSubterrainFeatures()) {
                if (feature != null && feature.isEnabled()) {
                    addReachableBiomeKey(pending, feature.getBiome());
                    addReachableBiomeKey(pending, feature.getChildBiome());
                }
            }
        }

        Set<String> visited = new HashSet<>();
        Map<String, IrisDimensionCarvingEntry> carvingEntryIndex = getCarvingEntryIndex();
        while (!pending.isEmpty()) {
            String biomeKey = pending.removeFirst();
            if (!visited.add(biomeKey)) {
                continue;
            }

            IrisBiome biome = data.getBiomeLoader().load(biomeKey);
            if (biome == null) {
                continue;
            }
            if (biome.isCompatExcluded()) {
                continue;
            }

            String loadKey = biome.getLoadKey();
            if (loadKey == null || loadKey.isBlank() || biomes.containsKey(loadKey)) {
                continue;
            }

            visited.add(loadKey);
            biomes.put(loadKey, biome);
            addReachableBiomeKeys(pending, biome.getChildKeys());
            addReachableBiomeKey(pending, biome.getCarvingBiome());
            addReachableBiomeKeys(pending, biome.getCaveBindings().biomes());

            KList<IrisFloatingChildBiomes> floatingChildren = biome.getFloatingChildBiomes();
            if (floatingChildren == null) {
                continue;
            }
            for (IrisFloatingChildBiomes floatingChild : floatingChildren) {
                if (floatingChild != null) {
                    addReachableBiomeKey(pending, floatingChild.getBiome());
                    String carvingReference = floatingChild.getCarving();
                    IrisDimensionCarvingEntry carvingEntry = carvingEntryIndex.get(carvingReference);
                    addReachableBiomeKey(pending,
                            carvingEntry == null ? carvingReference : carvingEntry.getBiome());
                }
            }
        }

        return biomes.v();
    }

    public KList<IrisBiome> getReachableCaveBiomes(DataProvider g) {
        IrisData data = g == null ? null : g.getData();
        if (data == null || data.getBiomeLoader() == null) {
            return new KList<>();
        }
        Map<String, IrisBiome> biomes = new LinkedHashMap<>();
        for (IrisRegion region : getAllRegions(g)) {
            for (IrisBiome biome : region.getRealCaveBiomes(g)) {
                biomes.putIfAbsent(biome.getLoadKey(), biome);
            }
        }
        KList<IrisDimensionCarvingEntry> carvingEntries = getCarving();
        if (carvingEntries != null) {
            for (IrisDimensionCarvingEntry entry : carvingEntries) {
                IrisBiome biome = entry == null || !entry.isEnabled() ? null : entry.getRealBiome(data);
                if (biome != null) {
                    biomes.putIfAbsent(biome.getLoadKey(), biome);
                }
            }
        }
        if (getHydrology() != null) {
            for (String key : getHydrology().waterCaveBiomes()) {
                IrisBiome biome = data.getBiomeLoader().load(key);
                if (biome != null) {
                    biomes.putIfAbsent(biome.getLoadKey(), biome);
                }
            }
        }
        return new KList<>(biomes.values());
    }

    public KList<IrisImageMapBinding> allImageMapBindings() {
        if (landmarks.isEmpty()) {
            return imageMaps;
        }
        KList<IrisImageMapBinding> all = new KList<>(imageMaps);
        for (IrisLandmark group : landmarks) {
            for (IrisLandmark.Variant variant : group.getVariants()) {
                all.addAll(variant.getImageMaps());
            }
        }
        return all;
    }

    public KList<IrisStaticObject> allStaticObjectReferences() {
        KList<IrisStaticObject> all = new KList<>(staticObjects);
        for (IrisLandmark group : landmarks) {
            for (IrisLandmark.Variant variant : group.getVariants()) {
                all.addAll(variant.getObjects());
            }
        }
        return all;
    }

    public Set<String> getImageMapBiomeKeys(DataProvider g) {
        Set<String> keys = new LinkedHashSet<>();
        IrisData data = g == null ? null : g.getData();
        if (data == null) {
            return keys;
        }
        for (IrisImageMapBinding binding : allImageMapBindings()) {
            if (binding == null || binding.getApplication() != IrisImageMapApplication.BIOME) {
                continue;
            }
            IrisImageMap map = data.getImageMapLoader().load(binding.getMap());
            if (map == null) {
                continue;
            }
            for (String target : imageMapTargets(map)) {
                keys.add(localImageMapTarget(target));
            }
        }
        return keys;
    }

    private Set<String> imageMapTargets(IrisImageMap map) {
        Set<String> targets = new LinkedHashSet<>();
        if (map.getColors() != null) {
            for (String target : map.getColors().values()) {
                if (target != null && !target.isBlank()) {
                    targets.add(target);
                }
            }
        }
        if (map.getFallbackTarget() != null && !map.getFallbackTarget().isBlank()) {
            targets.add(map.getFallbackTarget());
        }
        return targets;
    }

    private String localImageMapTarget(String target) {
        return target.startsWith("iris:") ? target.substring("iris:".length()) : target;
    }

    private void addReachableBiomeKeys(Deque<String> pending, Iterable<String> biomeKeys) {
        if (biomeKeys == null) {
            return;
        }
        for (String biomeKey : biomeKeys) {
            addReachableBiomeKey(pending, biomeKey);
        }
    }

    private void addReachableBiomeKey(Deque<String> pending, String biomeKey) {
        if (biomeKey != null && !biomeKey.isBlank()) {
            pending.addLast(biomeKey);
        }
    }

    public KList<IrisBiome> getAllAnyBiomes() {
        KList<IrisBiome> r = new KList<>();

        for (IrisRegion i : getAllAnyRegions()) {
            if (i == null) {
                continue;
            }

            r.addAll(i.getAllAnyBiomes());
        }

        return r;
    }

    public IrisGeneratorStyle getBiomeStyle(InferredType type) {
        switch (type) {
            case CAVE:
                return caveBiomeStyle;
            case LAND:
                return landBiomeStyle;
            case SEA:
                return seaBiomeStyle;
            case SHORE:
                return shoreBiomeStyle;
            default:
                break;
        }

        return landBiomeStyle;
    }

    public void installBiomes(IDataFixer fixer, DataProvider data, KList<File> datapackRoots, KSet<String> biomes) throws IOException {
        installBiomes(fixer, data, datapackRoots, biomes, IrisCustomBiomeAliasResolver.none());
    }

    public void installBiomes(
            IDataFixer fixer,
            DataProvider data,
            KList<File> datapackRoots,
            KSet<String> biomes,
            IrisCustomBiomeAliasResolver aliasResolver
    ) throws IOException {
        // Tag membership is accumulated in memory and flushed once per tag at the end of the walk. Writing a
        // tag file per (biome, tag) pair made staging quadratic: every write re-read, re-parsed and re-emitted
        // a file that grows with every biome added to that tag.
        KMap<String, KSet<String>> tagMembership = new KMap<>();
        IrisData packData = Objects.requireNonNull(data.getData(), "Iris biome datapack data");

        for (IrisBiome irisBiome : getAllBiomes(data)) {
            if (!irisBiome.isCustom()) {
                continue;
            }

            // Tag membership is inherited from the biome's vanilla derivative so that #minecraft:is_overworld
            // style selectors (vanilla's own, and every mod that writes them) hit Iris custom biomes. The
            // features and carvers arrays in the emitted biome JSON stay empty: native feature passthrough
            // comes from the chunk generator's generation-settings getter, not from the datapack.
            String derivativeKey = irisBiome.getVanillaDerivativeKey();

            ContentGate contentGate = packData.getContentGate();

            for (IrisBiomeCustom customBiome : irisBiome.getCustomDerivitives()) {
                String json = customBiome.generateJson(fixer, contentGate);
                String currentPhysicalKey = GenerationRegistryContractFactory.customBiomeResourceKey(
                        getLoadKey(),
                        customBiome,
                        contentGate
                );
                String physicalKey = aliasResolver.physicalResourceKey(
                        this,
                        irisBiome,
                        customBiome,
                        currentPhysicalKey
                );
                String logicalKey = getLoadKey().toLowerCase(Locale.ROOT)
                        + ":" + customBiome.getId().toLowerCase(Locale.ROOT);

                synchronized (biomes) {
                    biomes.add(physicalKey);
                }

                LinkedHashSet<String> resourceKeys = new LinkedHashSet<>();
                resourceKeys.add(physicalKey);
                Collection<String> aliases = aliasResolver.aliases(this, irisBiome, customBiome, physicalKey);
                if (aliases == null) {
                    throw new IOException("Custom biome alias resolver returned null for '" + logicalKey + "'.");
                }
                if (!aliases.isEmpty()
                        && physicalKey.equals(packData.customBiomeResourceKey(this, customBiome.getId()))) {
                    resourceKeys.addAll(aliases);
                }
                for (String resourceKey : resourceKeys) {
                    String normalizedKey = normalizeResourceKey(resourceKey);
                    if (normalizedKey == null) {
                        throw new IOException("Invalid custom biome resource key '" + resourceKey + "'.");
                    }
                    String emittedJson = aliasResolver.generatedBiomeSource(
                            this, customBiome, currentPhysicalKey,
                            normalizedKey,
                            json,
                            fixer
                    );
                    for (File datapackRoot : datapackRoots) {
                        writeCustomBiomeDefinition(datapackRoot.toPath(), normalizedKey, emittedJson);
                    }
                    collectBiomeTags(
                            tagMembership,
                            normalizedKey,
                            customBiome.getEffectiveTags(derivativeKey)
                    );
                }
            }
        }

        for (File datapackRoot : datapackRoots) {
            installBiomeTags(datapackRoot, tagMembership);
        }
    }

    private static void writeCustomBiomeDefinition(
            Path datapackRoot,
            String resourceKey,
            String json
    ) throws IOException {
        int separator = resourceKey.indexOf(':');
        String namespace = resourceKey.substring(0, separator);
        String path = resourceKey.substring(separator + 1);
        Path biomeRoot = datapackRoot.resolve("data")
                .resolve(namespace)
                .resolve("worldgen")
                .resolve("biome")
                .toAbsolutePath()
                .normalize();
        Path output = biomeRoot.resolve(path + ".json").normalize();
        if (!output.startsWith(biomeRoot)) {
            throw new IOException("Unsafe custom biome resource key '" + resourceKey + "'.");
        }
        if (Files.isRegularFile(output)) {
            String existing = Files.readString(output, StandardCharsets.UTF_8);
            String existingFingerprint = GenerationRegistryContractFactory
                    .fingerprintCustomBiomeDefinition(existing);
            String candidateFingerprint = GenerationRegistryContractFactory
                    .fingerprintCustomBiomeDefinition(json);
            if (!existingFingerprint.equals(candidateFingerprint)) {
                throw new IOException("Conflicting custom biome output for '" + resourceKey + "'.");
            }
            return;
        }
        IrisLogging.debug("    Installing Data Pack Biome: " + output);
        writeAtomic(output, json);
    }

    public static void clearGeneratedBiomeTags(KList<File> datapackRoots) {
        for (File datapackRoot : datapackRoots) {
            File dataFolder = new File(datapackRoot, "data");
            File[] namespaces = dataFolder.listFiles(File::isDirectory);
            if (namespaces == null) {
                continue;
            }
            for (File namespace : namespaces) {
                IO.delete(new File(namespace, "tags/worldgen/biome"));
            }
        }
    }

    /**
     * Accumulates one biome's tag membership into the tag-to-biomes map. Normalization and rejection happen
     * here so a malformed author tag is reported once, against the biome that declared it.
     */
    static void collectBiomeTags(KMap<String, KSet<String>> tagMembership, String biomeKey, KList<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return;
        }
        for (String rawTag : tags) {
            String tag = normalizeResourceKey(rawTag);
            if (tag == null) {
                IrisLogging.error("Invalid custom biome tag '" + rawTag + "' for " + biomeKey);
                continue;
            }
            tagMembership.computeIfAbsent(tag, ignored -> new KSet<>()).add(biomeKey);
        }
    }

    /**
     * Writes every accumulated tag exactly once into one datapack root, merging with whatever a previous
     * dimension or pack already wrote to the same file.
     */
    static void installBiomeTags(File datapackRoot, KMap<String, KSet<String>> tagMembership) throws IOException {
        if (tagMembership == null || tagMembership.isEmpty()) {
            return;
        }
        for (Map.Entry<String, KSet<String>> entry : tagMembership.entrySet()) {
            String tag = entry.getKey();
            int separator = tag.indexOf(':');
            String namespace = tag.substring(0, separator);
            String path = tag.substring(separator + 1);
            Path tagRoot = new File(datapackRoot, "data/" + namespace + "/tags/worldgen/biome").toPath()
                    .toAbsolutePath().normalize();
            Path output = tagRoot.resolve(path + ".json").normalize();
            if (!output.startsWith(tagRoot)) {
                IrisLogging.error("Unsafe custom biome tag '" + tag + "' for " + entry.getValue());
                continue;
            }
            writeBiomeTag(output, entry.getValue());
        }
    }

    private static String normalizeResourceKey(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        String normalized = key.trim().toLowerCase(Locale.ROOT);
        if (normalized.indexOf(':') < 0) {
            normalized = "minecraft:" + normalized;
        }
        return RESOURCE_KEY_PATTERN.matcher(normalized).matches() ? normalized : null;
    }

    static void writeBiomeTag(Path output, Set<String> biomeKeys) throws IOException {
        if (biomeKeys == null || biomeKeys.isEmpty()) {
            return;
        }
        synchronized (IrisDimension.class) {
            Set<String> values = new TreeSet<>();
            if (Files.isRegularFile(output)) {
                JSONObject existing = new JSONObject(Files.readString(output, StandardCharsets.UTF_8));
                JSONArray existingValues = existing.optJSONArray("values");
                if (existingValues != null) {
                    for (int index = 0; index < existingValues.length(); index++) {
                        String value = existingValues.optString(index, null);
                        if (value != null && !value.isBlank()) {
                            values.add(value);
                        }
                    }
                }
            }
            values.addAll(biomeKeys);

            JSONArray outputValues = new JSONArray();
            for (String value : values) {
                outputValues.put(value);
            }
            JSONObject tag = new JSONObject();
            tag.put("replace", false);
            tag.put("values", outputValues);
            writeAtomic(output, tag.toString(4));
        }
    }

    private static void writeAtomic(Path output, String content) throws IOException {
        Files.createDirectories(output.getParent());
        Path temporary = Files.createTempFile(output.getParent(), output.getFileName().toString(), ".tmp");
        try {
            Files.writeString(temporary, content, StandardCharsets.UTF_8);
            try {
                Files.move(temporary, output, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, output, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    public Dimension getBaseDimension() {
        return switch (environment) {
            case NETHER -> Dimension.NETHER;
            case THE_END -> Dimension.END;
            default -> Dimension.OVERWORLD;
        };
    }

    public String getDimensionTypeKey() {
        return sanitizeDimensionTypeKeyValue(getLoadKey());
    }

    public boolean hasBorrowedDimensionType() {
        return borrowedDimensionType != null && !borrowedDimensionType.isBlank();
    }

    public boolean borrowsDimensionType(PlatformGenerationRegistry registry) {
        return hasBorrowedDimensionType() && registry.supportsBorrowedDimensionTypes();
    }

    public String dimensionTypeResourceKey(PlatformGenerationRegistry registry, String packName) {
        if (borrowsDimensionType(registry)) {
            return borrowedDimensionType.trim();
        }
        return registry.dimensionTypeResourceKey(packName, getLoadKey(), getDimensionTypeKey());
    }

    public String getCustomBiomeKey(String customBiomeId) {
        return customBiomeKey(getLoadKey(), customBiomeId);
    }

    public String getCustomBiomeKeyPrefix() {
        return customBiomeKeyPrefix(getLoadKey());
    }

    public static String customBiomeKey(String dimensionLoadKey, String customBiomeId) {
        return customBiomeKeyPrefix(dimensionLoadKey) + sanitizeRegistryPath(customBiomeId, "biome");
    }

    private static String customBiomeKeyPrefix(String dimensionLoadKey) {
        String dimensionPath = sanitizeRegistryPath(dimensionLoadKey, "dimension");
        int separator = dimensionPath.indexOf('/');
        if (separator < 0) {
            return sanitizeRegistryNamespace(dimensionPath) + ":";
        }
        String namespace = sanitizeRegistryNamespace(dimensionPath.substring(0, separator));
        return namespace + ":" + dimensionPath.substring(separator + 1) + "/";
    }

    public static String sanitizeDimensionTypeKeyValue(String value) {
        if (value == null || value.isBlank()) {
            return "dimension";
        }

        String sanitized = value.trim().toLowerCase(Locale.ROOT).replace("\\", "/");
        sanitized = sanitized.replaceAll("[^a-z0-9_\\-./]", "_");
        sanitized = sanitized.replaceAll("/+", "/");
        sanitized = sanitized.replaceAll("^/+", "");
        sanitized = sanitized.replaceAll("/+$", "");
        if (sanitized.contains("..")) {
            sanitized = sanitized.replace("..", "_");
        }

        sanitized = sanitized.replace("/", "_");
        return sanitized.isBlank() ? "dimension" : sanitized;
    }

    private static String sanitizeRegistryNamespace(String value) {
        if (isCanonicalRegistryValue(value, false)) {
            return value;
        }
        String sanitized = value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.-]", "_");
        return sanitized.isBlank() ? "dimension" : sanitized;
    }

    private static String sanitizeRegistryPath(String value, String fallback) {
        if (isCanonicalRegistryValue(value, true)) {
            return value;
        }
        if (value == null || value.isBlank()) {
            return fallback;
        }
        String sanitized = value.trim().toLowerCase(Locale.ROOT).replace("\\", "/");
        sanitized = sanitized.replaceAll("[^a-z0-9/._-]", "_");
        sanitized = sanitized.replaceAll("/+", "/");
        sanitized = sanitized.replaceAll("^/+", "");
        sanitized = sanitized.replaceAll("/+$", "");
        while (sanitized.contains("..")) {
            sanitized = sanitized.replace("..", "_");
        }
        return sanitized.isBlank() ? fallback : sanitized;
    }

    private static boolean isCanonicalRegistryValue(String value, boolean path) {
        if (value == null || value.isEmpty()) {
            return false;
        }
        char previous = 0;
        for (int i = 0; i < value.length(); i++) {
            char current = value.charAt(i);
            if (current == '/') {
                if (!path || i == 0 || i == value.length() - 1 || previous == '/') {
                    return false;
                }
            } else if (!((current >= 'a' && current <= 'z') || (current >= '0' && current <= '9')
                    || current == '_' || current == '-' || current == '.')) {
                return false;
            }
            if (path && current == '.' && previous == '.') {
                return false;
            }
            previous = current;
        }
        return true;
    }

    public IrisDimensionType getDimensionType() {
        IrisDimensionTypeOptions options = getDimensionOptions();
        if (fullbright) {
            options = options.copy().ambientLight(1.0f);
        }
        return new IrisDimensionType(getBaseDimension(), options, getLogicalHeight(), getMaxHeight() - getMinHeight(), getMinHeight());
    }

    public boolean hasUndergroundSpawners(DataProvider provider) {
        return undergroundSpawnTables.aquire(() -> {
            IrisData data = provider.getData();
            if (hasCaveSpawners(data, entitySpawners)) {
                return true;
            }
            for (IrisRegion region : getAllRegions(provider)) {
                if (region != null && hasCaveSpawners(data, region.getEntitySpawners())) {
                    return true;
                }
            }
            for (IrisBiome biome : getReachableBiomes(provider)) {
                if (biome != null && hasCaveSpawners(data, biome.getEntitySpawners())) {
                    return true;
                }
            }
            return false;
        });
    }

    /** Every vanilla biome Minecraft can see here when it decides whether a structure may start. */
    public Set<String> getStructureBiomeKeys(DataProvider provider) {
        return structureBiomeKeys.aquire(() -> {
            Set<String> keys = new HashSet<>();
            for (IrisBiome biome : getReachableBiomes(provider)) {
                if (biome != null) {
                    keys.addAll(biome.getStructureDerivativeKeys());
                }
            }
            return Set.copyOf(keys);
        });
    }

    public boolean hasWallDecorators(DataProvider provider) {
        return wallDecorators.aquire(() -> {
            for (IrisBiome biome : getReachableBiomes(provider)) {
                if (biome != null && biome.getDecoratorBucket(IrisDecorationPart.WALL).length > 0) {
                    return true;
                }
            }
            return false;
        });
    }

    private static boolean hasCaveSpawners(IrisData data, KList<String> keys) {
        if (keys == null || keys.isEmpty() || data.getSpawnerLoader() == null) {
            return false;
        }
        KList<IrisSpawner> spawners = data.getSpawnerLoader().loadAll(keys);
        for (IrisSpawner spawner : spawners) {
            if (spawner != null && !spawner.isCompatExcluded() && spawner.getGroup() == IrisSpawnGroup.CAVE) {
                return true;
            }
        }
        return false;
    }

    public boolean allowsSubterrainFeatures() {
        return useMantle && carvingEnabled && mode != null && mode.getType() == IrisDimensionModeType.OVERWORLD
                && !disabledComponents.contains(ReservedFlag.CARVED);
    }

    public boolean hasUpperDimension() {
        return upperDimension != null && !upperDimension.isEmpty() && !upperDimension.equalsIgnoreCase("none");
    }

    public boolean hasDimensionStack() {
        return dimensionStack != null;
    }

    public void installDimensionType(IDataFixer fixer, KList<File> datapackRoots) throws IOException {
        installDimensionType(fixer, datapackRoots, IrisCustomBiomeAliasResolver.none());
    }

    public void installDimensionType(
            IDataFixer fixer,
            KList<File> datapackRoots,
            IrisCustomBiomeAliasResolver sourceResolver
    ) throws IOException {
        IrisDimensionType type = getDimensionType();
        String dimensionTypeKey = getDimensionTypeKey();
        String resourceKey = "iris:" + dimensionTypeKey;
        String json = Objects.requireNonNull(sourceResolver, "sourceResolver").generatedSource(
                GenerationRegistryContractFactory.DIMENSION_TYPE_REGISTRY,
                resourceKey,
                type.toJson(fixer),
                fixer
        );

        IrisLogging.debug("    Installing Data Pack Dimension Type: \"" + resourceKey + '"');
        for (File datapackRoot : datapackRoots) {
            File output = new File(datapackRoot, "data/iris/dimension_type/" + dimensionTypeKey + ".json");
            output.getParentFile().mkdirs();
            IO.writeAll(output, json);
        }
    }

    /** The declared region pool with unloadable and gate-excluded regions removed; drops are reported once. */
    private KList<IrisRegion> resolveRegionPool(IrisData data, List<CompatFinding> sink) {
        return CompatPools.load(data == null ? null : data.getRegionLoader(), getRegionKeys(), data,
                "dimension", getLoadKey(), "regions", sink);
    }

    public KList<String> getRegionKeys() {
        return WeightedReference.keys(regions);
    }

    public boolean hasWeightedRegions() {
        return WeightedReference.anyWrittenAsObject(regions);
    }

    public KList<Weighted<IrisRegion>> getWeightedRegions(IrisData data) {
        return CompatPools.loadWeighted(data.getRegionLoader(), regions, data, "dimension", getLoadKey(), "regions", null);
    }

    /**
     * Cascade: a dimension whose every region was excluded cannot generate anything. Pack validation turns this into a
     * blocking error. Loading regions and biomes here is safe - neither ever loads dimensions.
     */
    @Override
    public CompatStatus evaluateCompat(ContentGate gate) {
        CompatStatus base = super.evaluateCompat(gate);

        if (base.excluded()) {
            return base;
        }

        IrisData data = getLoader();

        if (data == null) {
            return base;
        }

        dropExcludedFeatureBiomes(data);

        if (getRegions().isEmpty()) {
            return base;
        }

        List<CompatFinding> drops = new ArrayList<>();

        if (!resolveRegionPool(data, drops).isEmpty()) {
            return base;
        }

        return CompatPools.cascade(data, base, drops, "dimension", getLoadKey(), "no regions remain");
    }

    /** A feature owns its cells through its biome, so without one it goes; without its child biome it uses its own. */
    private void dropExcludedFeatureBiomes(IrisData data) {
        if (subterrainFeatures == null || subterrainFeatures.isEmpty() || data.getBiomeLoader() == null) {
            return;
        }
        KList<IrisSubterrainFeature> kept = new KList<>();
        for (int index = 0; index < subterrainFeatures.size(); index++) {
            IrisSubterrainFeature feature = subterrainFeatures.get(index);
            if (feature != null) {
                String field = "subterrainFeatures[" + index + "]";
                if (dropExcludedBiome(data, feature.getBiome(), field + ".biome")) {
                    continue;
                }
                if (dropExcludedBiome(data, feature.getChildBiome(), field + ".childBiome")) {
                    feature.setChildBiome("");
                }
            }
            kept.add(feature);
        }
        subterrainFeatures = kept;
    }

    private boolean dropExcludedBiome(IrisData data, String key, String field) {
        IrisBiome biome = key == null || key.isBlank() ? null : data.getBiomeLoader().load(key.trim());
        if (biome == null || !biome.isCompatExcluded()) {
            return false;
        }
        CompatPools.drop(data, biome, "dimension", getLoadKey(), field + " " + key.trim(), null);
        return true;
    }

    @Override
    public String getFolderName() {
        return "dimensions";
    }

    @Override
    public String getTypeName() {
        return "Dimension";
    }

    public static void writeShared(
            KList<File> datapackRoots,
            DimensionHeight height,
            boolean adjustVanillaHeight
    ) throws IOException {
        IrisLogging.debug("    Installing Data Pack Vanilla Dimension Types");
        String[] jsonStrings = height.jsonStrings();
        for (File datapackRoot : datapackRoots) {
            write(datapackRoot, "overworld", jsonStrings[0], adjustVanillaHeight);
            write(datapackRoot, "the_nether", jsonStrings[1], adjustVanillaHeight);
            write(datapackRoot, "the_end", jsonStrings[2], adjustVanillaHeight);
        }

        // Ranged formats spanning every supported runtime (26.1.2 = 101, 26.2 = 107). The bootstrap
        // provisioner stages this datapack before the server (and INMS) exists, so the runtime
        // version cannot be resolved there; a range keeps the emitted bytes identical on both
        // install paths and both Paper versions parse ranged min_format/max_format.
        int minFormat = DataVersion.minSupportedPackFormat();
        int maxFormat = DataVersion.getLatest().getPackFormat();
        String raw = """
                        {
                            "pack": {
                                "description": "Iris Data Pack. This pack contains all installed Iris Packs' resources.",
                                "pack_format": %d,
                                "supported_formats": [%d, %d],
                                "min_format": %d,
                                "max_format": %d
                            }
                        }
                        """.formatted(maxFormat, minFormat, maxFormat, minFormat, maxFormat);

        for (File datapackRoot : datapackRoots) {
            File mcm = new File(datapackRoot, "pack.mcmeta");
            IO.writeAll(mcm, raw);
            IrisLogging.debug("    Installing Data Pack MCMeta: " + mcm.getPath());
        }
    }

    private static void write(File datapackRoot, String type, String json, boolean adjustVanillaHeight) throws IOException {
        if (json == null) {
            return;
        }
        File dimTypeVanilla = new File(datapackRoot, "data/minecraft/dimension_type/" + type + ".json");

        if (adjustVanillaHeight || dimTypeVanilla.exists()) {
            dimTypeVanilla.getParentFile().mkdirs();
            IO.writeAll(dimTypeVanilla, json);
        }
    }
}
