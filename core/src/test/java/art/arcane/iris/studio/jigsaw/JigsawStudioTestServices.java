package art.arcane.iris.studio.jigsaw;

import static org.mockito.Mockito.mock;

/** Builds Jigsaw Studio services for core tests, which run without the Bukkit plugin's chest menus. */
public final class JigsawStudioTestServices {
    private JigsawStudioTestServices() {
    }

    public static JigsawStudioService withoutMenus() {
        return new JigsawStudioService((plugin, actions) -> mock(JigsawStudioService.Menus.class));
    }
}
