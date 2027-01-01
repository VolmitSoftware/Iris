package art.arcane.iris.testsupport;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.minecraft.world.level.storage.loot.LootTable;

public final class Bootstrap {
    private Bootstrap() {}

    public static void bootStrap() {
        net.minecraft.server.Bootstrap.bootStrap();
    }

    public static LootTable lootTable(Gson gson, JsonObject json) {
        return gson.fromJson(json, LootTable.class);
    }
}
