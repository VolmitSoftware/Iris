package art.arcane.iris.pack;

import art.arcane.iris.generation.image.CompiledIrisImageMap;
import art.arcane.iris.generation.image.IrisImageMap;

/** A pack image-map resource as validated: its definition when it parsed, and its compiled form when it compiled. */
record ImageMapResource(IrisImageMap definition, CompiledIrisImageMap compiled) {
}
