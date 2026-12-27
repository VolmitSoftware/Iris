package art.arcane.volmlib.nativelib.minecraft26_2.modded.mixin;

import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeEndWorlds;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedChunkGenerator;
import art.arcane.volmlib.nativelib.terrain.NativeDragonCrystal;
import art.arcane.volmlib.nativelib.terrain.NativeDragonGateway;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EndPortalBlock;
import net.minecraft.world.level.block.entity.TheEndGatewayBlockEntity;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.end.DragonRespawnStage;
import net.minecraft.world.level.dimension.end.EnderDragonFight;
import net.minecraft.world.level.levelgen.feature.EndSpikeFeature;
import org.junit.BeforeClass;
import org.junit.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class EndWorldMixinTest {
    private static final ResourceKey<Level> OWN = ResourceKey.create(Registries.DIMENSION, Identifier.parse("iris:gate"));
    private static final List<NativeDragonCrystal> CRYSTALS = List.of(new NativeDragonCrystal(1, 90, 2, true));
    private static final List<NativeDragonGateway> GATEWAYS = List.of(new NativeDragonGateway(200, 90, 2, 204, 89, 2));

    @BeforeClass
    public static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    public void gatewayAsksOnceForItsDimension() throws IOException {
        assertOneCall(EndGatewayMixin.class, TheEndGatewayBlockEntity.class);
    }

    @Test
    public void exitPortalAsksOnceForItsDimension() throws IOException {
        assertOneCall(EndPortalExitMixin.class, EndPortalBlock.class);
    }

    @Test
    public void aGeneratedEndAnswersAsTheEnd() {
        assertSame(Level.END, NativeEndWorlds.dimension(level(mock(NativeModdedChunkGenerator.class), true)));
    }

    @Test
    public void otherWorldsKeepTheirDimension() {
        assertSame(OWN, NativeEndWorlds.dimension(level(mock(NativeModdedChunkGenerator.class), false)));
        assertSame(OWN, NativeEndWorlds.dimension(level(mock(ChunkGenerator.class), true)));
    }

    @Test
    public void crystalsAndGatewaysExistOnlyInAGeneratedEnd() {
        NativeModdedChunkGenerator<?, ?, ?> generator = generator();

        assertSame(CRYSTALS, NativeEndWorlds.dragonCrystals(level(generator, true)));
        assertEquals(List.of(), NativeEndWorlds.dragonCrystals(level(generator, false)));
        assertEquals(List.of(), NativeEndWorlds.dragonCrystals(level(mock(ChunkGenerator.class), true)));
        assertSame(GATEWAYS, NativeEndWorlds.dragonGateways(level(generator, true)));
        assertEquals(List.of(), NativeEndWorlds.dragonGateways(level(generator, false)));
        assertEquals(List.of(), NativeEndWorlds.dragonGateways(level(mock(ChunkGenerator.class), true)));
    }

    @Test
    public void onlyACrystalInItsPlaceBelongsToTheGenerator() {
        assertTrue(NativeEndWorlds.isOwnCrystal(crystal(level(generator(), true), 1)));
        assertFalse(NativeEndWorlds.isOwnCrystal(crystal(level(generator(), true), 2)));
        assertFalse(NativeEndWorlds.isOwnCrystal(crystal(level(mock(ChunkGenerator.class), true), 1)));
    }

    @Test
    public void theDragonRemovesABlockInOnePlace() throws IOException {
        assertOneCall(DragonWallsMixin.class, EnderDragon.class);
    }

    @Test
    public void aCrystalExplodesInOnePlace() throws IOException {
        for (Method handler : DragonCrystalMixin.class.getDeclaredMethods()) {
            ModifyArg change = handler.getAnnotation(ModifyArg.class);
            if (change != null) {
                assertCalledOnce(EndCrystal.class, change.method()[0], change.at());
                return;
            }
        }
        throw new AssertionError("nothing changes the explosion");
    }

    @Test
    public void theFightOpensItsGatewaysWhereTheMixinExpectsIt() throws NoSuchMethodException, NoSuchFieldException {
        assertSame(ServerLevel.class, EnderDragonFight.class.getDeclaredField("level").getType());
        assertSame(void.class, EnderDragonFight.class.getDeclaredMethod("spawnNewGateway").getReturnType());
        assertSame(void.class, EnderDragonFight.class.getDeclaredMethod("spawnNewGateway", BlockPos.class).getReturnType());
        assertSame(void.class, EnderDragonFight.class.getDeclaredMethod("tick").getReturnType());
        assertSame(boolean.class, EnderDragonFight.class.getDeclaredMethod("hasPreviouslyKilledDragon").getReturnType());
        assertSameParameters(EndGatewayMixin.class, TheEndGatewayBlockEntity.class);
    }

    @Test
    public void theFightsPlacesAndTheStageThatBuildsThemAreWhereTheMixinsExpectThem() {
        assertSameParameters(EndSpikesMixin.class, EndSpikeFeature.class);
        assertEquals("DragonRespawnStage$3", DragonRespawnStage.SUMMONING_PILLARS.getClass().getName().replaceFirst(".*[.]", ""));
        assertSameParameters(DragonSummonMixin.class, DragonRespawnStage.SUMMONING_PILLARS.getClass());
    }

    private static void assertSameParameters(Class<?> mixin, Class<?> game) {
        for (Method handler : mixin.getDeclaredMethods()) {
            Inject inject = handler.getAnnotation(Inject.class);
            if (inject != null) {
                List<Class<?>> parameters = List.of(handler.getParameterTypes());
                assertEquals(1, Arrays.stream(game.getDeclaredMethods()).filter(method -> method.getName().equals(inject.method()[0])
                        && List.of(method.getParameterTypes()).equals(parameters.subList(0, parameters.size() - 1))).count());
                return;
            }
        }
        throw new AssertionError(mixin.getSimpleName() + " injects nothing");
    }

    private static NativeModdedChunkGenerator<?, ?, ?> generator() {
        return mock(NativeModdedChunkGenerator.class, call -> switch (call.getMethod().getName()) {
            case "dragonCrystals" -> CRYSTALS;
            case "dragonGateways" -> GATEWAYS;
            default -> null;
        });
    }

    private static EndCrystal crystal(ServerLevel level, int x) {
        EndCrystal crystal = mock(EndCrystal.class);
        when(crystal.level()).thenReturn(level);
        when(crystal.blockPosition()).thenReturn(new BlockPos(x, 90, 2));
        return crystal;
    }

    private static ServerLevel level(ChunkGenerator generator, boolean end) {
        DimensionType type = mock(DimensionType.class);
        when(type.hasEnderDragonFight()).thenReturn(end);
        ServerChunkCache chunks = mock(ServerChunkCache.class);
        when(chunks.getGenerator()).thenReturn(generator);
        ServerLevel level = mock(ServerLevel.class);
        when(level.getChunkSource()).thenReturn(chunks);
        when(level.dimensionType()).thenReturn(type);
        when(level.dimension()).thenReturn(OWN);
        return level;
    }

    private static void assertOneCall(Class<?> mixin, Class<?> game) throws IOException {
        for (Method handler : mixin.getDeclaredMethods()) {
            Redirect redirect = handler.getAnnotation(Redirect.class);
            if (redirect != null) {
                assertCalledOnce(game, redirect.method()[0], redirect.at());
                return;
            }
        }
        throw new AssertionError(mixin.getSimpleName() + " redirects nothing");
    }

    /** @param places one place, or several with the Mixin of Fabric */
    private static void assertCalledOnce(Class<?> game, String method, Object places) throws IOException {
        String call = (places instanceof At[] several ? several[0] : (At) places).target();
        assertEquals(game.getSimpleName() + '.' + method, List.of(call), calls(game, method).stream().filter(call::equals).toList());
    }

    private static List<String> calls(Class<?> game, String method) throws IOException {
        List<String> calls = new ArrayList<>();
        try (InputStream input = game.getClassLoader().getResourceAsStream(Type.getInternalName(game) + ".class")) {
            assertNotNull(game.getName(), input);
            new ClassReader(input).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                    return !name.equals(method) || (access & Opcodes.ACC_SYNTHETIC) != 0 ? null : new MethodVisitor(Opcodes.ASM9) {
                        @Override
                        public void visitMethodInsn(int opcode, String owner, String called, String calledDescriptor, boolean isInterface) {
                            calls.add('L' + owner + ';' + called + calledDescriptor);
                        }
                    };
                }
            }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        return calls;
    }
}
