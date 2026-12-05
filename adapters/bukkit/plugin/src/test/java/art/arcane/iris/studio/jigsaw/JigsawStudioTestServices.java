package art.arcane.iris.studio.jigsaw;

import art.arcane.iris.world.task.LiveScheduler;
import art.arcane.iris.world.task.RegionScheduler;

import static org.mockito.Mockito.mock;

/** Builds Jigsaw Studio services for core tests, which run without the Bukkit plugin's chest menus. */
public final class JigsawStudioTestServices {
    private JigsawStudioTestServices() {
    }

    public static JigsawStudioService withoutMenus() {
        return withoutMenus(LiveScheduler.get());
    }

    public static JigsawStudioService withoutMenus(RegionScheduler scheduler) {
        return new JigsawStudioService((plugin, actions, menuScheduler) -> mock(JigsawStudioService.Menus.class),
                scheduler);
    }
}
