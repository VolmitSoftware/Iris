package art.arcane.iris.command;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.command.specialhandlers.CaveHandler;
import art.arcane.iris.command.specialhandlers.CaveTypeHandler;
import art.arcane.iris.command.specialhandlers.ReachableBiomeHandler;
import art.arcane.volmlib.util.director.annotations.Director;
import art.arcane.volmlib.util.director.annotations.Param;
import org.junit.Test;

import java.lang.reflect.Method;

import static org.junit.Assert.*;

public class CommandFindBiomeContractTest {
    @Test
    public void biomeLookupUsesReachableBiomeHandler() throws Exception {
        Method method = CommandFind.class.getMethod("biome", IrisBiome.class, boolean.class);
        Param parameter = method.getParameters()[0].getAnnotation(Param.class);

        assertEquals(ReachableBiomeHandler.class, parameter.customHandler());
    }

    @Test
    public void caveIsTheVisibleEntryAndLegacySignaturesStayCallable() throws Exception {
        var command = CommandFind.class;
        var cave = command.getMethod("cave", String.class, boolean.class, String.class, int.class);
        assertFalse(cave.getAnnotation(Director.class).hidden());
        var params = cave.getParameters();
        assertEquals(CaveHandler.class, params[0].getAnnotation(Param.class).customHandler());
        assertEquals("true", params[1].getAnnotation(Param.class).defaultValue());
        assertEquals(CaveTypeHandler.class, params[2].getAnnotation(Param.class).customHandler());
        assertEquals("auto", params[2].getAnnotation(Param.class).defaultValue());
        assertEquals("32768", params[3].getAnnotation(Param.class).defaultValue());
        assertTrue(command.getMethod("caveBiome", IrisBiome.class, boolean.class).getAnnotation(Director.class).hidden());
        assertTrue(command.getMethod("subterrain", String.class, int.class, boolean.class).getAnnotation(Director.class).hidden());
        assertTrue(command.getMethod("undergroundBiome", IrisBiome.class, int.class, boolean.class).getAnnotation(Director.class).hidden());
    }
}
