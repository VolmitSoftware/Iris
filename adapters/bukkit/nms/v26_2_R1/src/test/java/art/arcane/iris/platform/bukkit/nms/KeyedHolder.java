package art.arcane.iris.platform.bukkit.nms;

import com.mojang.datafixers.util.Either;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderOwner;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;

import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Stream;

final class KeyedHolder<T> implements Holder<T> {
    private final ResourceKey<T> key;
    private final T value;

    KeyedHolder(ResourceKey<T> key, T value) {
        this.key = key;
        this.value = value;
    }

    @Override
    public T value() {
        return value;
    }

    @Override
    public boolean isBound() {
        return true;
    }

    @Override
    public boolean areComponentsBound() {
        return true;
    }

    @Override
    public boolean is(Identifier identifier) {
        return key.identifier().equals(identifier);
    }

    @Override
    public boolean is(ResourceKey<T> candidate) {
        return key.equals(candidate);
    }

    @Override
    public boolean is(Predicate<ResourceKey<T>> predicate) {
        return predicate.test(key);
    }

    @Override
    public boolean is(TagKey<T> tag) {
        return false;
    }

    @Override
    @Deprecated
    public boolean is(Holder<T> holder) {
        return holder == this;
    }

    @Override
    public Stream<TagKey<T>> tags() {
        return Stream.empty();
    }

    @Override
    public DataComponentMap components() {
        return DataComponentMap.EMPTY;
    }

    @Override
    public Either<ResourceKey<T>, T> unwrap() {
        return Either.left(key);
    }

    @Override
    public Optional<ResourceKey<T>> unwrapKey() {
        return Optional.of(key);
    }

    @Override
    public Kind kind() {
        return Kind.REFERENCE;
    }

    @Override
    public boolean canSerializeIn(HolderOwner<T> owner) {
        return true;
    }
}
