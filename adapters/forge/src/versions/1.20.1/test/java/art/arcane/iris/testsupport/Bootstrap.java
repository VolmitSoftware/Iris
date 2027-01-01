package art.arcane.iris.testsupport;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.network.NetworkEvent;

public final class Bootstrap {
    private Bootstrap() {}

    public static void bootStrap() {
        // Plain JUnit runs without the Forge transformer that adds no-argument event constructors.
        new NetworkEvent(() -> null).getListenerList();
        new NetworkEvent.GatherLoginPayloadsEvent(java.util.List.of(), false).getListenerList();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    public static LootTable lootTable(Gson gson, JsonObject json) {
        return ForgeHooks.loadLootTable(gson, new ResourceLocation("iris", "homes/kitchen"), json, true);
    }
}
