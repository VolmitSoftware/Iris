package art.arcane.iris.diagnostics;

import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.iris.platform.agent.Agent;

import java.io.File;
import java.io.IOException;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.OperatingSystemMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The system block: what the host gives this JVM and what Iris made of it. */
public final class SystemFacts {
    private static final String TITLE = "System";
    private static final Path CPU_INFO = Path.of("/proc/cpuinfo");
    private static final Path MEMORY_INFO = Path.of("/proc/meminfo");
    private static final List<Path> CONTAINER_MARKERS = List.of(
            Path.of("/.dockerenv"), Path.of("/run/.containerenv"), Path.of("/run/systemd/container"));
    private static final String CPU_THREAD_ENTRY = "processor";
    private static final String CPU_MODEL_ENTRY = "model name";
    private static final String AVAILABLE_MEMORY_ENTRY = "MemAvailable:";
    private static final long BYTES_PER_KIB = 1024;
    private static final String PRE_TOUCH_FLAG = "-XX:+AlwaysPreTouch";
    private static final Pattern MAJOR_MINOR_VERSION = Pattern.compile("^(\\d+\\.\\d+)");
    private static final List<Pattern> CPU_MODEL_NOISE = List.of(
            Pattern.compile("\\((?:R|TM|tm)\\)"),
            Pattern.compile("\\s*@.*$"),
            Pattern.compile("\\s+\\d+-Core Processor$"),
            Pattern.compile("\\s+(?:CPU|Processor)\\b"),
            Pattern.compile("^(?:AMD|Intel)\\s+"));

    private SystemFacts() {
    }

    record Cpu(int availableThreads, OptionalInt hostThreads, Optional<String> model) {
    }

    record Pools(int generation, int io, int pregen) {
    }

    record Memory(long maxHeapBytes, OptionalLong hostBytes, OptionalLong hostAvailableBytes) {
    }

    record Jvm(int feature, Optional<String> collector, boolean preTouch, boolean agentAttached) {
    }

    record Os(String name, String version, String architecture, boolean container) {
    }

    public static DiagnosticSection current(File levelRoot, int plannedWorkers) {
        return DiagnosticSection.gather(TITLE, List.of(
                () -> cpu(currentCpu()),
                () -> pools(currentPools(plannedWorkers)),
                () -> memory(currentMemory()),
                () -> jvm(currentJvm()),
                () -> os(currentOs()),
                () -> limits(Path.of("/sys/fs/cgroup")),
                () -> disk(levelRoot.getUsableSpace())));
    }

    static Optional<DiagnosticFact> cpu(Cpu cpu) {
        DiagnosticFact.Items items = new DiagnosticFact.Items();
        if (cpu.hostThreads().isEmpty()) {
            items.plain(cpu.availableThreads() + " threads available");
            cpu.model().ifPresent(items::muted);
            return items.fact("CPU");
        }
        int hostThreads = cpu.hostThreads().getAsInt();
        boolean limited = cpu.availableThreads() < hostThreads;
        items.flagged(cpu.availableThreads() + " of " + hostThreads + " threads available", limited);
        cpu.model().ifPresent(items::muted);
        if (limited) {
            items.warning("limited");
        }
        return items.fact("CPU");
    }

    static Optional<DiagnosticFact> pools(Pools pools) {
        DiagnosticFact.Items items = new DiagnosticFact.Items();
        addPool(items, "generation", pools.generation());
        addPool(items, "io", pools.io());
        addPool(items, "planned pregen", pools.pregen());
        return items.fact("Iris pools");
    }

    private static void addPool(DiagnosticFact.Items items, String pool, int workers) {
        if (workers > 0) {
            items.plain(pool + " " + workers);
        }
    }

    static Optional<DiagnosticFact> memory(Memory memory) {
        String heap = "heap " + FactFormat.size(memory.maxHeapBytes());
        DiagnosticFact.Items items = new DiagnosticFact.Items();
        memory.hostBytes().ifPresentOrElse(
                host -> items.plain(heap + " of " + FactFormat.size(host) + " host"),
                () -> items.plain(heap));
        memory.hostAvailableBytes().ifPresent(available -> items.muted(FactFormat.size(available) + " available"));
        return items.fact("Memory");
    }

    static Optional<DiagnosticFact> jvm(Jvm jvm) {
        DiagnosticFact.Items items = new DiagnosticFact.Items().plain("Java " + jvm.feature());
        jvm.collector().ifPresent(items::plain);
        if (jvm.preTouch()) {
            items.muted("pretouch");
        }
        items.muted(jvm.agentAttached() ? "agent attached" : "no agent");
        return items.fact("JVM");
    }

    static Optional<DiagnosticFact> os(Os os) {
        Matcher majorMinor = MAJOR_MINOR_VERSION.matcher(os.version());
        String version = majorMinor.find() ? majorMinor.group(1) : os.version();
        DiagnosticFact.Items items = new DiagnosticFact.Items()
                .plain(os.name() + " " + version)
                .muted(os.architecture());
        if (os.container()) {
            items.muted("container");
        }
        return items.fact("OS");
    }

    // Standard container mounts expose cgroup v2 at the root or separate v1 controller folders.
    static Optional<DiagnosticFact> limits(Path root) {
        DiagnosticFact.Items items = new DiagnosticFact.Items();
        String[] cpu = readLines(root.resolve("cpu.max")).stream().findFirst().orElse("").strip().split("\\s+");
        long quota = cpu.length == 2 ? positive(cpu[0]) : limit(root.resolve("cpu/cpu.cfs_quota_us"));
        long period = cpu.length == 2 ? positive(cpu[1]) : limit(root.resolve("cpu/cpu.cfs_period_us"));
        if (quota > 0 && period > 0) {
            items.plain("CPU quota " + (double) quota / period + " cores");
        }
        Path memory = root.resolve("memory.max");
        long bytes = limit(Files.exists(memory) ? memory : root.resolve("memory/memory.limit_in_bytes"));
        // v1 represents an unlimited allocation as LONG_MAX rounded down to a page boundary.
        if (bytes > 0 && bytes < Long.MAX_VALUE / 2) {
            items.plain("memory limit " + FactFormat.size(bytes));
        }
        return items.fact("Cgroup");
    }

    private static long limit(Path file) {
        return readLines(file).stream().findFirst().map(SystemFacts::positive).orElse(0L);
    }

    private static long positive(String value) {
        try {
            return Math.max(0, Long.parseLong(value.strip()));
        } catch (NumberFormatException unavailable) {
            return 0;
        }
    }

    static Optional<DiagnosticFact> disk(long worldFreeBytes) {
        return new DiagnosticFact.Items().plain("world folder " + FactFormat.size(worldFreeBytes) + " free").fact("Disk");
    }

    /** Drops trademarks, vendor, clock and core count, so "AMD Ryzen 9 7950X 16-Core Processor" reads "Ryzen 9 7950X". */
    static String compactCpuModel(String model) {
        String compact = model.strip();
        for (Pattern noise : CPU_MODEL_NOISE) {
            compact = noise.matcher(compact).replaceAll("");
        }
        return compact.replaceAll("\\s+", " ").strip();
    }

    private static Cpu currentCpu() {
        int availableThreads = Runtime.getRuntime().availableProcessors();
        List<String> cpuInfo = readLines(CPU_INFO);
        long hostThreads = cpuInfo.stream().filter(line -> line.startsWith(CPU_THREAD_ENTRY)).count();
        Optional<String> model = cpuInfo.stream()
                .filter(line -> line.startsWith(CPU_MODEL_ENTRY))
                .findFirst()
                .map(line -> compactCpuModel(line.substring(line.indexOf(':') + 1)));
        return new Cpu(availableThreads, hostThreads > 0 ? OptionalInt.of((int) hostThreads) : OptionalInt.empty(), model);
    }

    private static Pools currentPools(int plannedWorkers) {
        return new Pools(MultiBurst.burst.parallelism(), MultiBurst.ioBurst.parallelism(),
                plannedWorkers);
    }

    private static Memory currentMemory() {
        long maxHeap = Runtime.getRuntime().maxMemory();
        OperatingSystemMXBean system = ManagementFactory.getOperatingSystemMXBean();
        if (!(system instanceof com.sun.management.OperatingSystemMXBean host)) {
            return new Memory(maxHeap, OptionalLong.empty(), OptionalLong.empty());
        }
        OptionalLong total = memoryInfo("MemTotal:");
        OptionalLong available = memoryInfo(AVAILABLE_MEMORY_ENTRY);
        return new Memory(maxHeap, total.isPresent() ? total : OptionalLong.of(host.getTotalMemorySize()),
                available.isPresent() ? available : OptionalLong.of(host.getFreeMemorySize()));
    }

    /** Linux counts page cache as used in its free figure, so the reclaimable estimate says more about headroom. */
    private static OptionalLong memoryInfo(String key) {
        return readLines(MEMORY_INFO).stream()
                .filter(line -> line.startsWith(key))
                .findFirst()
                .map(line -> line.substring(key.length()).replace("kB", "").strip())
                .map(kibibytes -> OptionalLong.of(Long.parseLong(kibibytes) * BYTES_PER_KIB))
                .orElse(OptionalLong.empty());
    }

    private static Jvm currentJvm() {
        Optional<String> collector = ManagementFactory.getGarbageCollectorMXBeans().stream()
                .findFirst()
                .map(GarbageCollectorMXBean::getName)
                .map(SystemFacts::collectorName);
        boolean preTouch = ManagementFactory.getRuntimeMXBean().getInputArguments().contains(PRE_TOUCH_FLAG);
        return new Jvm(Runtime.version().feature(), collector, preTouch, Agent.isInstalled());
    }

    /** Collector beans are named per generation, like "G1 Young Generation" or "PS Scavenge". */
    static String collectorName(String beanName) {
        String family = beanName.split(" ", 2)[0];
        return switch (family) {
            case "PS" -> "Parallel";
            case "Copy", "MarkSweepCompact" -> "Serial";
            default -> family;
        };
    }

    private static Os currentOs() {
        boolean container = CONTAINER_MARKERS.stream().anyMatch(Files::exists);
        return new Os(System.getProperty("os.name", "unknown"), System.getProperty("os.version", ""),
                System.getProperty("os.arch", "unknown"), container);
    }

    private static List<String> readLines(Path file) {
        if (!Files.isReadable(file)) {
            return List.of();
        }
        try {
            return Files.readAllLines(file);
        } catch (IOException unreadable) {
            return List.of();
        }
    }
}
