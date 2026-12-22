package art.arcane.iris.generation.subterrain;

import art.arcane.volmlib.util.documentation.Description;

@Description("Interior of a GALLERY. The length axis follows the passage, radius sets its half-width.")
public enum IrisGalleryLayout {
    @Description("A vaulted passage with the pillars and formations set on the feature.")
    OPEN,
    @Description("A low flooded chamber with a dry bank and one small island.")
    STILLWATER,
    @Description("Flared trunks around a clearing. In the child biome the trunks break in the middle.")
    ICE_FOREST,
    @Description("Folded passages stacked above one another and linked by slanting cuts.")
    SPLIT_BEDS,
    @Description("Ribbons that hang from the ceiling, denser and lower in the child biome.")
    HANGING_GARDEN,
    @Description("Ledges that project from alternating walls above a deep floor, with gaps along the wall.")
    BROKEN_STAIR,
    @Description("A broken column that bridges two raised banks.")
    FALLEN_COLUMN,
    @Description("A low channel that opens into a round domed basin.")
    OASIS,
    @Description("Flared stems under broad caps, with curved ribs between them in the child biome.")
    GILLS,
    @Description("A spherical shell with a narrow entrance and a smaller shell at its side.")
    GEODE,
    @Description("Sealed bowls in steps beside a dry bank. terraceCount sets how many.")
    RIMSTONE,
    @Description("A curved slab that rises from the floor and curls back overhead.")
    WAVE,
    @Description("Opposing teeth in a low passage that opens into a high chamber.")
    JAWS,
    @Description("Slanted ridges that point at a knot in the middle of the room.")
    COMPASS,
    @Description("A wall with high openings between a dry walk and the rest of the room.")
    WINDOWS,
    @Description("Spires that rise from the floor. The child biome adds teeth from the ceiling.")
    SPIRES,
    @Description("Folded beds stacked above one another. The child biome adds narrow ribs.")
    SEDIMENT,
    @Description("Vertical tubes with ring openings at regular heights.")
    FLUTES,
    @Description("Stepped slabs on both sides of a diagonal cut.")
    SLABS,
    @Description("A row of arches along the floor. With fluid, spans cross a winding channel.")
    ARCHES,
    @Description("Thin bridges that cross the room at staggered heights.")
    CROSSINGS,
    @Description("Wavy walls, with small rounded pockets in the child biome.")
    FOLDS,
    @Description("Channels that slope into a central bowl with thin fins.")
    CHUTES,
    @Description("Tall rounded vaults with raised side pockets.")
    VAULTS,
    @Description("Narrow branching fissures with vents above the forks.")
    VEINS,
    @Description("Overlapping domes joined at low waists, with side alcoves in the child biome.")
    PETALS,
    @Description("Pipes that rise on one side and pendants that hang on the other.")
    ORGAN,
    @Description("A steep winding gorge with small bays. With fluid, a dry bank follows the channel.")
    GORGE,
    @Description("Shafts that rise above a chain of low connected rooms.")
    WELLS,
    @Description("Domed courts beside a wall of small chambers.")
    HONEYCOMB
}
