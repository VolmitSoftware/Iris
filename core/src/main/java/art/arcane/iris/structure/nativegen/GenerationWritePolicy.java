package art.arcane.iris.structure.nativegen;

import art.arcane.iris.generation.hydrology.underground.WaterCaveRasterizer;
import art.arcane.iris.generation.mantle.MantleHydrologyComponent;
import art.arcane.iris.generation.runtime.DimensionStackContext;
import art.arcane.iris.generation.runtime.DimensionStackLayout;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter;
import art.arcane.iris.structure.object.IrisStaticObjectLayer;
import art.arcane.iris.structure.placement.IrisStructureLocator;
import art.arcane.volmlib.nativelib.terrain.NativeBlockPositionPredicate;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.nativelib.terrain.structure.NativeStructureVolume;
import art.arcane.volmlib.nativelib.terrain.structure.StructureSeaSurface;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class GenerationWritePolicy {
    private GenerationWritePolicy() {
    }

    public static boolean isHistoricalStructure(Engine engine, long activation) {
        if (activation <= 0 || !(engine instanceof IrisEngine irisEngine)) {
            return false;
        }
        GenerationHistoryRuntimeRouter router = irisEngine.getGenerationHistoryRuntimeRouter().orElse(null);
        return router != null && activation < router.history().activeActivation().activationId();
    }

    public static StructureSeaSurface seaSurface(Engine engine) {
        IrisDimension dimension = engine.getDimension();
        int fluidHeight = dimension.getFluidHeight();
        if (fluidHeight <= 0) {
            return StructureSeaSurface.NONE;
        }
        for (NativeBlockState fluid : dimension.getFluidPalette().getBlockData(engine.getData())) {
            if (fluid.isFluid()) {
                return new StructureSeaSurface(engine.getMinHeight() + fluidHeight, fluid);
            }
        }
        return StructureSeaSurface.NONE;
    }

    /** What Minecraft's structures leave alone, their pieces as well as the ground they fill in around themselves. */
    public static NativeBlockPositionPredicate structurePositions(Engine engine) {
        NativeBlockPositionPredicate fixed = protectedPositions(engine,
                engine.getDimension().getStaticObjectLayer(engine.getData()).forTransition(engine));
        Map<Long, NativeBlockPositionPredicate> sites = new ConcurrentHashMap<>();
        NativeBlockPositionPredicate built = (x, y, z) -> fixed.test(x, y, z)
                || sites.computeIfAbsent(chunkKey(x, z), ignored -> siteBlocks(engine, x >> 4, z >> 4)).test(x, y, z);
        if (!MantleHydrologyComponent.isEnabledFor(engine.getDimension())) {
            return built;
        }
        IrisComplex complex = engine.getComplex();
        int minY = engine.getMinHeight();
        Map<Long, WaterCaveRasterizer.Blocked> caves = new ConcurrentHashMap<>();
        return (x, y, z) -> built.test(x, y, z) || caves.computeIfAbsent(chunkKey(x, z),
                ignored -> MantleHydrologyComponent.waterCaveBlocks(complex, x >> 4, z >> 4, minY)).at(x, y - minY, z);
    }

    private static long chunkKey(int x, int z) {
        return ((long) (x >> 4) << 32) | (z >> 4) & 0xFFFFFFFFL;
    }

    /** The blocks and the air of the generated sites in the chunk, without the structures that lie deep under them. */
    private static NativeBlockPositionPredicate siteBlocks(Engine engine, int chunkX, int chunkZ) {
        NativeBlockPositionPredicate sites = IrisStructureLocator.siteBlocksNear(engine, chunkX, chunkZ);
        if (sites == null) {
            return (x, y, z) -> false;
        }
        int minX = chunkX << 4;
        int minZ = chunkZ << 4;
        List<NativeStructureVolume> structures = engine.getNativeStructureVolumes(minX, minZ, minX + 15, minZ + 15);
        return (x, y, z) -> sites.test(x, y, z) && structures.stream().noneMatch(structure -> structure.contains(x, y, z));
    }

    public static NativeBlockPositionPredicate protectedPositions(Engine engine, IrisStaticObjectLayer objects) {
        int minY = engine.getMinHeight();
        var fixed = protectedPositions(objects, engine.getDimensionStackContext(), minY);
        if (engine.getDimension().getLandmarks().isEmpty()) {
            return fixed;
        }
        var maps = engine.getComplex().getImageMapRuntime();
        return (x, y, z) -> {
            if (fixed.test(x, y, z)) {
                return true;
            }
            var site = maps.landmarkAt(x, z);
            return site != null && site.objects().contains(x, y - minY, z);
        };
    }

    public static NativeBlockPositionPredicate protectedPositions(
            IrisStaticObjectLayer staticObjects,
            DimensionStackContext stackContext,
            int minimumY
    ) {
        Map<Long, DimensionStackLayout> layouts = new ConcurrentHashMap<>();
        return (x, y, z) -> {
            if (!staticObjects.isEmpty() && staticObjects.contains(
                    x, y - minimumY, z)) {
                return true;
            }
            if (stackContext == null) {
                return false;
            }
            long columnKey = ((long) x << 32)
                    ^ (z & 0xFFFFFFFFL);
            DimensionStackLayout layout = layouts.computeIfAbsent(
                    columnKey,
                    ignored -> stackContext.sample(x, z)
            );
            return layout.isHostFeatureProtectedY(y - minimumY);
        };
    }
}
