package art.arcane.iris.localization;

public final class ProgressBar {
    private ProgressBar() {}

    public static double clamp(double fraction) {
        return Double.isNaN(fraction) ? 0D : Math.clamp(fraction, 0D, 1D);
    }

    public static String player(double fraction) {
        int filled = (int) Math.round(clamp(fraction) * 44);
        return C.DARK_GRAY + "[" + (C.GREEN + "|").repeat(filled)
                + (C.DARK_GRAY + "|").repeat(44 - filled) + C.DARK_GRAY + "]";
    }

    public static String console(double fraction) {
        int filled = (int) Math.round(clamp(fraction) * 20);
        return "[" + "#".repeat(filled) + "-".repeat(20 - filled) + "]";
    }
}
