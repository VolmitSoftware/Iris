package art.arcane.iris.diagnostics;

import org.junit.Test;

import java.time.Duration;

import static org.junit.Assert.assertEquals;

public class FactFormatTest {
    @Test
    public void ageUsesTheLargestWholeUnit() {
        assertEquals("0s", FactFormat.age(Duration.ofSeconds(-5)));
        assertEquals("59s", FactFormat.age(Duration.ofSeconds(59)));
        assertEquals("1m", FactFormat.age(Duration.ofSeconds(60)));
        assertEquals("59m", FactFormat.age(Duration.ofMinutes(59).plusSeconds(59)));
        assertEquals("1h", FactFormat.age(Duration.ofHours(1)));
        assertEquals("1d", FactFormat.age(Duration.ofDays(1)));
        assertEquals("2h", FactFormat.age(Duration.ofHours(2).plusMinutes(30)));
        assertEquals("3d", FactFormat.age(Duration.ofDays(3).plusHours(23)));
    }

    @Test
    public void sizeRoundsToWholeGibibytesAndFallsBackToMebibytes() {
        assertEquals("1G", FactFormat.size(1L << 30));
        assertEquals("6G", FactFormat.size(6L << 30));
        assertEquals("124G", FactFormat.size((124L << 30) - (100L << 20)));
        assertEquals("512M", FactFormat.size(512L << 20));
    }
}
