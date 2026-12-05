package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.structure.object.IObjectPlacer;

/** A placer that writes into one engine's mantle and can hand that engine to generation-side checks. */
public interface EnginePlacer extends IObjectPlacer {
    @Override
    Engine getEngine();
}
