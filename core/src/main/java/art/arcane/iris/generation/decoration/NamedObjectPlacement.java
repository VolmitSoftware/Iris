package art.arcane.iris.generation.decoration;

import art.arcane.iris.generation.subterrain.SubterrainRoom;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;

/** Adapts a named shape to the original procedural scatter pass, preserving its independent random stream. */
public record NamedObjectPlacement(IrisObjectPlacement placement) implements IrisProceduralPlacement {
    @Override public String getName() { return placement.getPlace().toString(", "); }
    @Override public double getChance() { return placement.getChance(); }
    @Override public int getDensity() { return placement.getDensity(); }
    @Override public boolean isPlausible() { return true; }

    @Override
    public IrisObjectPlacement asPlacement() {
        return placement;
    }

    @Override
    public IrisObject getVariantObject(IrisData data, RNG rng, SubterrainRoom room) {
        var keys = placement.compatPlace(data);
        if (keys.isEmpty()) return null;
        String key = keys.size() == 1 ? keys.getFirst() : keys.get(rng.nextInt(keys.size()));
        return data.loadObject(key, rng);
    }

    @Override
    public KList<IrisObject> getVariantObjects(IrisData data) {
        KList<IrisObject> variants = new KList<>();
        for (String key : placement.getPlace()) variants.addAll(data.objectVariants(key));
        return variants;
    }
}
