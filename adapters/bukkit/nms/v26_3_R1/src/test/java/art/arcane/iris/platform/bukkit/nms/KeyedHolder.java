package art.arcane.iris.platform.bukkit.nms;

import net.minecraft.core.Holder;
import net.minecraft.core.HolderOwner;
import net.minecraft.resources.ResourceKey;

final class KeyedHolder<T> extends Holder.Reference<T> {
    KeyedHolder(ResourceKey<T> key, T value) {
        super(Type.STAND_ALONE, new HolderOwner<>() {}, key, null);
        bindValue(value);
    }
}
