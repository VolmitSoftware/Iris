package art.arcane.iris.pack.datapack.export;

import art.arcane.volmlib.util.nbt.tag.CompoundTag;

import java.util.Objects;

/** An entity saved with a template, in the middle of a cell and at any height in it. */
public record TemplateEntity(int x, double y, int z, CompoundTag nbt) {
    public TemplateEntity {
        Objects.requireNonNull(nbt, "Template entity data");
    }
}
