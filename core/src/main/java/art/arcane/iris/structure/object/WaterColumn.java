package art.arcane.iris.structure.object;

/** What a column's generated water means for an object resting in it. */
public enum WaterColumn {
    DRY,
    LEVEL,
    /** Dams, cascades and waterfalls: water that steps, so nothing flat can sit across it. */
    UNEVEN
}
