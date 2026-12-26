package art.arcane.iris.generation.datapack.upgrade;

/**
 * How noise settings before 26.3 use a density function. Its file does not say which size the cells of
 * {@code interpolated} have, so upgraded files carry it behind the ids that they name, such as {@code minecraft:y#4x8}.
 *
 * @param cellWidth    0 where the function is asked at single points, which the older game never interpolated
 * @param legacyNether whether temperature and vegetation are the noises of the Nether, as before 26.1
 */
record Usage(int cellWidth, int cellHeight, boolean legacyNether) {
    private static final String POINTS = "points";
    private static final String NETHER = "-nether";
    // A file of a newer format asks, and names no cells. Few functions need them.
    private static final Usage UNKNOWN = new Usage(-1, -1, false);

    static Usage of(String id) {
        int start = id.indexOf('#');
        if (start < 0) {
            return UNKNOWN;
        }
        String text = id.substring(start + 1);
        boolean nether = text.endsWith(NETHER);
        String cells = nether ? text.substring(0, text.length() - NETHER.length()) : text;
        if (cells.equals(POINTS)) {
            return new Usage(0, 0, nether);
        }
        int middle = cells.indexOf('x');
        return new Usage(Integer.parseInt(cells.substring(0, middle)), Integer.parseInt(cells.substring(middle + 1)), nether);
    }

    Usage points() {
        return new Usage(0, 0, legacyNether);
    }

    boolean isPoints() {
        return cellWidth == 0;
    }

    boolean isUnknown() {
        return cellWidth < 0;
    }

    /** What stands behind an id. */
    @Override
    public String toString() {
        return isUnknown() ? "" : '#' + (isPoints() ? POINTS : cellWidth + "x" + cellHeight) + (legacyNether ? NETHER : "");
    }
}
