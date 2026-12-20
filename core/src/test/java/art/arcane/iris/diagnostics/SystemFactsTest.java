package art.arcane.iris.diagnostics;

import art.arcane.iris.localization.C;
import art.arcane.iris.localization.ChatReport.ValuePart;
import org.junit.Test;

import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SystemFactsTest {
    private static boolean anyFlagged(DiagnosticFact fact) {
        return fact.value().stream().anyMatch(part -> part.color() == C.GOLD);
    }

    @Test
    public void cpuWithoutLimitReadsAsFine() {
        DiagnosticFact cpu = SystemFacts.cpu(new SystemFacts.Cpu(32, OptionalInt.of(32), Optional.of("Ryzen 9 7950X"))).orElseThrow();

        assertEquals("32 of 32 threads available, Ryzen 9 7950X", cpu.plainValue());
        assertFalse(anyFlagged(cpu));
    }

    @Test
    public void cpuLimitBelowHostThreadsIsFlagged() {
        DiagnosticFact cpu = SystemFacts.cpu(new SystemFacts.Cpu(8, OptionalInt.of(32), Optional.empty())).orElseThrow();

        assertEquals("8 of 32 threads available, limited", cpu.plainValue());
        assertTrue(cpu.value().contains(ValuePart.warning("8 of 32 threads available")));
        assertTrue(cpu.value().contains(ValuePart.warning("limited")));
    }

    @Test
    public void cpuWithUnknownHostCountShowsWhatTheJvmSees() {
        assertEquals("12 threads available", SystemFacts.cpu(new SystemFacts.Cpu(12, OptionalInt.empty(), Optional.empty()))
                .orElseThrow().plainValue());
    }

    @Test
    public void cpuModelLosesVendorTrademarksClockAndCoreCount() {
        assertEquals("Ryzen 9 7950X", SystemFacts.compactCpuModel(" AMD Ryzen 9 7950X 16-Core Processor"));
        assertEquals("Xeon E5-2680 v4", SystemFacts.compactCpuModel("Intel(R) Xeon(R) CPU E5-2680 v4 @ 2.40GHz"));
        assertEquals("Core i7-8700K", SystemFacts.compactCpuModel("Intel(R) Core(TM) i7-8700K CPU @ 3.70GHz"));
    }

    @Test
    public void poolsLeaveOutPoolsWithoutWorkers() {
        assertEquals("generation 16, io 8, planned pregen 32", SystemFacts.pools(new SystemFacts.Pools(16, 8, 32)).orElseThrow().plainValue());
        assertEquals("generation 16, planned pregen 32", SystemFacts.pools(new SystemFacts.Pools(16, -1, 32)).orElseThrow().plainValue());
    }

    @Test
    public void memoryShowsHeapAgainstHostAndHeadroomAsAnAside() {
        DiagnosticFact memory = SystemFacts.memory(new SystemFacts.Memory(6L << 30, OptionalLong.of(124L << 30), OptionalLong.of(52L << 30))).orElseThrow();

        assertEquals("heap 6G of 124G host, 52G available", memory.plainValue());
        assertTrue(memory.value().contains(ValuePart.muted("52G available")));
    }

    @Test
    public void jvmNamesCollectorPreTouchAndAgent() {
        assertEquals("Java 25, G1, pretouch, agent attached", SystemFacts.jvm(new SystemFacts.Jvm(25, Optional.of("G1"), true, true))
                .orElseThrow().plainValue());
        assertEquals("Java 25, no agent", SystemFacts.jvm(new SystemFacts.Jvm(25, Optional.empty(), false, false))
                .orElseThrow().plainValue());
        assertEquals("G1", SystemFacts.collectorName("G1 Young Generation"));
        assertEquals("Parallel", SystemFacts.collectorName("PS Scavenge"));
        assertEquals("ZGC", SystemFacts.collectorName("ZGC Cycles"));
    }

    @Test
    public void osShowsMajorMinorKernelAndContainer() {
        assertEquals("Linux 6.18, amd64, container", SystemFacts.os(new SystemFacts.Os("Linux", "6.18.56", "amd64", true))
                .orElseThrow().plainValue());
        assertEquals("Windows 11 10.0, amd64", SystemFacts.os(new SystemFacts.Os("Windows 11", "10.0", "amd64", false))
                .orElseThrow().plainValue());
    }

    @Test
    public void diskShowsFreeSpaceAtTheWorldFolder() {
        assertEquals("world folder 212G free", SystemFacts.disk(212L << 30).orElseThrow().plainValue());
    }
    @org.junit.Rule
    public final org.junit.rules.TemporaryFolder folder = new org.junit.rules.TemporaryFolder();

    @Test
    public void cgroupLimitsHandleFractionsAndUnlimitedSentinels() throws Exception {
        var root = folder.newFolder().toPath();
        java.nio.file.Files.writeString(root.resolve("cpu.max"), "150000 100000");
        java.nio.file.Files.writeString(root.resolve("memory.max"), "4294967296");
        assertEquals("CPU quota 1.5 cores, memory limit 4G", SystemFacts.limits(root).orElseThrow().plainValue());
        java.nio.file.Files.writeString(root.resolve("cpu.max"), "max 100000");
        java.nio.file.Files.writeString(root.resolve("memory.max"), "max");
        assertTrue(SystemFacts.limits(root).isEmpty());
    }
}
