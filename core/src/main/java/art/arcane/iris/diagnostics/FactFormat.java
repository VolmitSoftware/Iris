package art.arcane.iris.diagnostics;

import java.time.Duration;

/** The compact units diagnostics print: ages like "36s" or "3d", sizes like "6G" or "512M". */
final class FactFormat {
    private static final long SECONDS_PER_MINUTE = 60;
    private static final long SECONDS_PER_HOUR = 60 * SECONDS_PER_MINUTE;
    private static final long SECONDS_PER_DAY = 24 * SECONDS_PER_HOUR;
    private static final double BYTES_PER_GIB = 1L << 30;
    private static final double BYTES_PER_MIB = 1L << 20;

    private FactFormat() {
    }

    static String age(Duration age) {
        long seconds = Math.max(0, age.toSeconds());
        if (seconds < SECONDS_PER_MINUTE) {
            return seconds + "s";
        }
        if (seconds < SECONDS_PER_HOUR) {
            return seconds / SECONDS_PER_MINUTE + "m";
        }
        if (seconds < SECONDS_PER_DAY) {
            return seconds / SECONDS_PER_HOUR + "h";
        }
        return seconds / SECONDS_PER_DAY + "d";
    }

    static String size(long bytes) {
        if (bytes >= BYTES_PER_GIB) {
            return Math.round(bytes / BYTES_PER_GIB) + "G";
        }
        return Math.round(Math.max(0, bytes) / BYTES_PER_MIB) + "M";
    }
}
