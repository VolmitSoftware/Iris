package art.arcane.iris.structure.nativegen;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.world.WorldInitEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.junit.Test;

import java.lang.reflect.Method;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

public class WorldStructureSVCTest {
    @Test
    public void preparationRunsAfterIrisGeneratorInjectionAndBeforeSpawnChunks() throws NoSuchMethodException {
        Method handler = WorldStructureSVC.class.getMethod("onWorldInit", WorldInitEvent.class);
        EventHandler annotation = handler.getAnnotation(EventHandler.class);

        assertNotNull(annotation);
        assertEquals(EventPriority.HIGHEST, annotation.priority());
    }

    @Test
    public void unloadAbandonsRetainedStudioStateBeforeEngineTeardown() throws NoSuchMethodException {
        Method handler = WorldStructureSVC.class.getMethod("onWorldUnload", WorldUnloadEvent.class);
        EventHandler annotation = handler.getAnnotation(EventHandler.class);

        assertNotNull(annotation);
        assertEquals(EventPriority.LOWEST, annotation.priority());
    }
}
