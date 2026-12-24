package art.arcane.iris.pack.datapack.export;

import art.arcane.volmlib.util.nbt.tag.CompoundTag;

import java.util.Objects;

/** An entity saved with a template, standing in the middle of a cell. */
public record TemplateEntity(int x, int y, int z, CompoundTag nbt) {
    public TemplateEntity {
        Objects.requireNonNull(nbt, "Template entity data");
    }
}
