package art.arcane.iris.studio.editor;

import art.arcane.iris.BuildConstants;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.PlatformRegistries;
import art.arcane.iris.spi.PlatformScheduler;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** A server whose registries can only be read inside a server thread task. */
final class CatalogPlatform {
    final IrisPlatform platform = mock(IrisPlatform.class);
    final AtomicInteger reads = new AtomicInteger();
    volatile List<String> items = List.of("minecraft:stick", "craft:ruby");
    volatile List<String> mobs = List.of("mobs:queen", "mobs:king");
    volatile List<String> incompleteBlocks = List.of();
    volatile RuntimeException failure;
    volatile Runnable held;
    volatile boolean hold;
    private volatile boolean serverThread;

    CatalogPlatform() {
        PlatformRegistries registries = mock(PlatformRegistries.class);
        PlatformScheduler scheduler = mock(PlatformScheduler.class);
        when(platform.irisVersion()).thenReturn(BuildConstants.VERSION);
        when(platform.minecraftVersion()).thenReturn("26.4.1");
        when(platform.registries()).thenReturn(registries);
        when(platform.scheduler()).thenReturn(scheduler);
        when(registries.itemKeys()).thenAnswer(call -> {
            assertTrue("read outside the server thread", serverThread);
            if (failure != null) {
                throw failure;
            }
            reads.incrementAndGet();
            return items;
        });
        when(registries.specialEntityKeys()).thenAnswer(call -> {
            assertTrue("read outside the server thread", serverThread);
            return mobs;
        });
        when(registries.incompleteBlockProviders()).thenAnswer(call -> {
            assertTrue("read outside the server thread", serverThread);
            return incompleteBlocks;
        });
        doAnswer(call -> {
            Runnable task = call.getArgument(0);
            if (hold) {
                held = task;
            } else {
                run(task);
            }
            return null;
        }).when(scheduler).global(any());
    }

    void run(Runnable task) {
        serverThread = true;
        try {
            task.run();
        } finally {
            serverThread = false;
        }
    }
}
