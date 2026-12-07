package art.arcane.iris.integration.data;

import art.arcane.iris.platform.bukkit.BukkitBlockResolution;

import art.arcane.iris.integration.ExternalDataProvider;
import art.arcane.iris.integration.Identifier;
import art.arcane.iris.integration.BlockStateIdentifiers;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.iris.generation.block.IrisCustomData;
import me.kryniowesegryderiusz.kgenerators.Main;
import me.kryniowesegryderiusz.kgenerators.api.KGeneratorsAPI;
import me.kryniowesegryderiusz.kgenerators.api.interfaces.IGeneratorLocation;
import me.kryniowesegryderiusz.kgenerators.generators.generator.objects.Generator;
import me.kryniowesegryderiusz.kgenerators.generators.locations.objects.GeneratorLocation;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.Collection;
import java.util.List;
import java.util.MissingResourceException;

public class KGeneratorsDataProvider extends ExternalDataProvider {
    public KGeneratorsDataProvider() {
        super("KGenerators");
    }

    @Override
    public void init() {

    }

    @Override
    public @NotNull BlockData getBlockData(@NotNull Identifier blockId, @NotNull KMap<String, String> state) throws MissingResourceException {
        if (Main.getGenerators().get(blockId.key()) == null) throw new MissingResourceException("Failed to find BlockData!", blockId.namespace(), blockId.key());
        return IrisCustomData.of(Material.STRUCTURE_VOID.createBlockData(), BlockStateIdentifiers.buildState(blockId, state));
    }

    @Override
    public @NotNull ItemStack getItemStack(@NotNull Identifier itemId, @NotNull KMap<String, Object> customNbt) throws MissingResourceException {
        Generator generator = Main.getGenerators().get(itemId.key());
        if (generator == null) throw new MissingResourceException("Failed to find ItemData!", itemId.namespace(), itemId.key());
        return generator.getGeneratorItem();
    }

    @Override
    public String processUpdate(@NotNull Engine engine, @NotNull Block block, @NotNull Identifier blockId) {
        if (block.getType() != Material.STRUCTURE_VOID) return null;
        IGeneratorLocation existing = KGeneratorsAPI.getLoadedGeneratorLocation(block.getLocation());
        if (existing != null) return null;
        block.setBlockData(BukkitBlockResolution.getAir(), false);
        Generator generator = Main.getGenerators().get(blockId.key());
        if (generator == null) return null;
        GeneratorLocation location = new GeneratorLocation(-1, generator, block.getLocation(), Main.getPlacedGenerators().getChunkInfo(block.getChunk()), null, null);
        Main.getDatabases().getDb().saveGenerator(location);
        Main.getPlacedGenerators().addLoaded(location);
        Main.getSchedules().schedule(location, true);
        return null;
    }

    @Override
    public @NotNull Collection<@NotNull Identifier> getTypes(@NotNull DataType dataType) {
        if (dataType == DataType.ENTITY) return List.of();
        return Main.getGenerators().getAll().stream()
                .map(gen -> new Identifier("kgenerators", gen.getId()))
                .filter(dataType.asPredicate(this))
                .toList();
    }

    @Override
    public boolean isValidProvider(@NotNull Identifier id, DataType dataType) {
        if (dataType == DataType.ENTITY || !"kgenerators".equalsIgnoreCase(id.namespace())) {
            return false;
        }
        return dataType == DataType.ITEM || Main.getGenerators().get(id.key()) != null;
    }
}
