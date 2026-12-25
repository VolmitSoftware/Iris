package art.arcane.iris.studio.editor;

import art.arcane.iris.pack.datapack.ServerConfigurator;
import art.arcane.iris.platform.bukkit.nms.INMS;

import java.util.List;

/** A plugin server has datapacks and no mods. Their files are all that Studio needs. */
public final class BukkitServerContent implements ServerContent {
    @Override
    public List<Source> sources() {
        return ServerContent.datapacks(ServerConfigurator.getDatapacksFolder().getFirst().toPath(), INMS.get().getEnabledDatapacks());
    }
}
