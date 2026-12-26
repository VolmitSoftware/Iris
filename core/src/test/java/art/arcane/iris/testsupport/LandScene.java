package art.arcane.iris.testsupport;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.datapack.material.BlockStates;
import art.arcane.iris.generation.datapack.terrain.LandBend;
import art.arcane.iris.generation.datapack.terrain.LandBlocks;
import art.arcane.iris.generation.datapack.terrain.LandMover;
import art.arcane.iris.generation.image.IrisImageMapRuntime;
import art.arcane.iris.generation.land.LandColumns;
import art.arcane.iris.generation.land.LandPainter;
import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.generation.land.LandRuntime;
import art.arcane.iris.generation.land.SampleLand;
import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.validation.PackCompatReport;
import art.arcane.iris.pack.value.IrisRange;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.PlatformRegistries;
import art.arcane.volmlib.nativelib.terrain.NativeBiome;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/** Flat ground of Iris with a {@link SampleLand} in it, as the parts of generation see it that come after the terrain. */
public final class LandScene {
    public static final int MIN_HEIGHT = -256;
    public static final int HEIGHT = 768;
    /** The world Y of Iris' highest solid block. */
    public static final int IRIS_GROUND = 60;

    private static final int ROOF = 88;
    private static final Set<String> OPEN = Set.of("minecraft:air", "minecraft:water");
    private static final Map<String, NativeBlockState> STATES = new ConcurrentHashMap<>();

    public final SampleLand land;
    public final IrisDimension dimension = new IrisDimension().setFluidHeight(SampleLand.FLUID_HEIGHT)
            .setDimensionHeight(new IrisRange(MIN_HEIGHT, MIN_HEIGHT + HEIGHT));
    public final IrisRegion irisRegion = new IrisRegion();
    public final IrisRegion landRegion = new IrisRegion();
    public final IrisBiome irisBiome = new IrisBiome();
    public final IrisComplex complex = mock(IrisComplex.class, withSettings().stubOnly());
    public final Engine engine = mock(Engine.class, withSettings().stubOnly());
    public final EngineMantle engineMantle = mock(EngineMantle.class, withSettings().stubOnly());
    public final IrisData data = MockPackData.stubOnly();

    public LandScene(LandBend bend) {
        land = new SampleLand(bend);
        irisRegion.setLoadKey("iris");
        landRegion.setLoadKey("land");
        irisBiome.setLoadKey("field");
        ProceduralStream<IrisRegion> regions = stream((x, z) -> isLand(x, z) ? landRegion : irisRegion);
        ProceduralStream<IrisBiome> biomes = stream((x, z) -> isLand(x, z) ? biome(x, z) : irisBiome);
        ProceduralStream<Integer> heights = stream(this::ground);
        ProceduralStream<NativeBlockState> rock = stream((x, z) -> state("minecraft:andesite"));
        when(complex.getLand()).thenReturn(land);
        when(complex.allowsNewGenerationChunk(anyInt(), anyInt())).thenReturn(true);
        when(complex.allowsNewGenerationFootprint(anyInt(), anyInt(), anyInt(), anyInt())).thenReturn(true);
        when(complex.getRegionStream()).thenReturn(regions);
        when(complex.getTrueBiomeStream()).thenReturn(biomes);
        when(complex.getRoundedHeighteightStream()).thenReturn(heights);
        when(complex.getRockStream()).thenReturn(rock);
        when(complex.getWaterHeadStream()).thenReturn(ProceduralStream.ofDouble((x, z) -> waterHead((int) x, (int) z)));
        when(complex.naturalTrueHeight(anyInt(), anyInt())).thenAnswer(call -> ground(call.getArgument(0), call.getArgument(1)));
        IrisImageMapRuntime images = mock(IrisImageMapRuntime.class, withSettings().stubOnly());
        when(complex.getImageMapRuntime()).thenReturn(images);
        SeedManager seeds = new SeedManager(77L);
        when(complex.getData()).thenReturn(data);
        when(data.getCompatReport()).thenReturn(new PackCompatReport());
        when(engine.getComplex()).thenReturn(complex);
        when(engine.getDimension()).thenReturn(dimension);
        when(engine.getData()).thenReturn(data);
        when(engine.getMantle()).thenReturn(engineMantle);
        when(engine.getMinHeight()).thenReturn(MIN_HEIGHT);
        when(engine.getHeight()).thenReturn(HEIGHT);
        when(engine.getSeedManager()).thenReturn(seeds);
        PackRuntime runtime = PackRuntime.forEngine(engine, data);
        when(engine.getPackRuntime()).thenReturn(runtime);
        when(engineMantle.getEngine()).thenReturn(engine);
        when(engineMantle.getComplex()).thenReturn(complex);
        when(engineMantle.getData()).thenReturn(data);
        when(engineMantle.trueHeight(anyInt(), anyInt())).thenAnswer(call -> ground(call.getArgument(0), call.getArgument(1)));
    }

    public boolean isLand(int x, int z) {
        return land.owner(x, z) != LandPlan.IRIS;
    }

    /** Changes the blocks of the land. Its heights stay. */
    public LandScene with(BlockChange change) {
        LandRuntime changed = mock(LandRuntime.class, withSettings().stubOnly().defaultAnswer(delegatesTo(land)));
        doAnswer(call -> {
            LandBlocks blocks = land.chunk(call.getArgument(0), call.getArgument(1), call.getArgument(2));
            LandBlocks others = mock(LandBlocks.class, withSettings().stubOnly().defaultAnswer(delegatesTo(blocks)));
            doAnswer(at -> change.block(at.getArgument(1), blocks.block(at.getArgument(0), at.getArgument(1), at.getArgument(2))))
                    .when(others).block(anyInt(), anyInt(), anyInt());
            return others;
        }).when(changed).chunk(any(), anyInt(), anyInt());
        when(complex.getLand()).thenReturn(changed);
        return this;
    }

    /** Bedrock as the nether has it: a roof on the plateau of {@link SampleLand#STEP_X} and an uneven floor. */
    public LandScene withBedrock() {
        int bedrock = land.land().source().states().id("minecraft:bedrock");
        return with((landY, block) -> block != BlockStates.AIR && (landY >= ROOF || landY == SampleLand.MIN_Y + 2) ? bedrock : block);
    }

    /** The blocks that the world gets from the land in a chunk, null for air. */
    @SuppressWarnings("unchecked")
    public Hunk<NativeBlockState> painted(int chunkX, int chunkZ) {
        Hunk<NativeBlockState> blocks = Hunk.newArrayHunk(16, HEIGHT, 16);
        Hunk<NativeBiome> biomes = mock(Hunk.class, withSettings().stubOnly());
        LandPainter.paint(engine, chunkX, chunkZ, blocks, biomes);
        return blocks;
    }

    /** The highest solid block, counted from the bottom of the world. */
    public int ground(int x, int z) {
        return isLand(x, z) ? columns(x, z).ground(x & 15, z & 15) - MIN_HEIGHT : IRIS_GROUND - MIN_HEIGHT;
    }

    /** The top of the water over the ground, or the ground where that is higher or dry. */
    public int waterHead(int x, int z) {
        int sea = SampleLand.FLUID_HEIGHT - MIN_HEIGHT;
        if (!isLand(x, z)) {
            return sea;
        }
        int water = columns(x, z).fluid(x & 15, z & 15) - MIN_HEIGHT;
        int ground = ground(x, z);
        return water > ground ? water : Math.min(ground, sea);
    }

    private LandColumns columns(int x, int z) {
        return land.columns(x >> 4, z >> 4);
    }

    private IrisBiome biome(int x, int z) {
        return land.biomes().of(land.land(), columns(x, z).biome(x & 15, z & 15));
    }

    /** The blocks of a chunk after its terrain: stone in Iris' columns, the finished land in the others. */
    public Hunk<NativeBlockState> terrain(int chunkX, int chunkZ) {
        Hunk<NativeBlockState> blocks = Hunk.newArrayHunk(16, HEIGHT, 16);
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int blockX = (chunkX << 4) + x;
                int blockZ = (chunkZ << 4) + z;
                int stone = isLand(blockX, blockZ) ? land.land().offset() + SampleLand.MIN_Y - MIN_HEIGHT : IRIS_GROUND - MIN_HEIGHT;
                for (int y = 0; y <= stone; y++) {
                    blocks.set(x, y, z, state("minecraft:stone"));
                }
            }
        }
        LandMover.write(land.chunk(land.land(), chunkX, chunkZ), land.land().source().states(), land::shift, land.land().offset(),
                new LandMover.Target() {
                    @Override
                    public void block(int x, int worldY, int z, int block) {
                        String key = land.land().source().states().name(block);
                        if (isLand((chunkX << 4) + x, (chunkZ << 4) + z) && !key.equals("minecraft:bedrock")) {
                            blocks.set(x, worldY - MIN_HEIGHT, z, state(key));
                        }
                    }

                    @Override
                    public void update(int x, int worldY, int z) {
                    }
                });
        return blocks;
    }

    public ChunkContext context(int chunkX, int chunkZ) {
        return new ChunkContext(chunkX << 4, chunkZ << 4, complex, false) {
            @Override
            public int getRoundedHeight(int x, int z) {
                return ground((chunkX << 4) + x, (chunkZ << 4) + z);
            }
        };
    }

    public static PlatformBinding platform() {
        return PlatformBinding.of(() -> {
            PlatformRegistries registries = mock(PlatformRegistries.class, withSettings().stubOnly());
            when(registries.block(anyString())).thenAnswer(call -> state(call.getArgument(0)));
            when(registries.blockOrNull(anyString())).thenAnswer(call -> state(call.getArgument(0)));
            when(registries.blockOrNull(anyString(), anyBoolean())).thenAnswer(call -> state(call.getArgument(0)));
            when(registries.deepSlateOre(any(), any())).thenAnswer(call -> call.getArgument(1));
            NativeBlockState air = state("minecraft:air");
            when(registries.air()).thenReturn(air);
            IrisPlatform platform = mock(IrisPlatform.class, withSettings().stubOnly());
            when(platform.registries()).thenReturn(registries);
            // A placement that fails is only a warning, so a test has to show it.
            doAnswer(call -> {
                System.err.println((String) call.getArgument(1));
                return null;
            }).when(platform).log(any(), any());
            return platform;
        });
    }

    /** The one state of a block, so states can be compared by identity. */
    public static NativeBlockState state(String name) {
        String key = name.contains(":") ? name : "minecraft:" + name;
        return STATES.computeIfAbsent(key, id -> {
            NativeBlockState state = mock(NativeBlockState.class, withSettings().stubOnly().name(id));
            when(state.key()).thenReturn(id);
            when(state.materialKey()).thenReturn(id);
            when(state.isSolid()).thenReturn(!OPEN.contains(id));
            when(state.isOccluding()).thenReturn(!OPEN.contains(id));
            when(state.isAir()).thenReturn(id.equals("minecraft:air"));
            when(state.isWater()).thenReturn(id.equals("minecraft:water"));
            when(state.isFluid()).thenReturn(id.equals("minecraft:water"));
            when(state.isOre()).thenReturn(id.endsWith("_ore"));
            return state;
        });
    }

    private static <T> ProceduralStream<T> stream(ColumnValue<T> value) {
        return ProceduralStream.of((x, z) -> value.at((int) Math.floor(x), (int) Math.floor(z)),
                Interpolated.of(ignored -> 0D, ignored -> null));
    }

    @FunctionalInterface
    public interface BlockChange {
        int block(int landY, int block);
    }

    @FunctionalInterface
    private interface ColumnValue<T> {
        T at(int x, int z);
    }
}
