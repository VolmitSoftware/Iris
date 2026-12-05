package art.arcane.iris.generation.kernel;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

public final class GenerationBuildRevision {
    private static final int MAXIMUM_BYTES = 8 * 1024 * 1024;
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern POSITIVE_VERSION = Pattern.compile("[1-9][0-9]{0,8}");
    private static final int MAXIMUM_ENTRIES = 30_000;

    private GenerationBuildRevision() {
    }

    public static String requireFingerprint(int abi, Class<?> factory) {
        Descriptor descriptor = load(abi);
        if (!descriptor.factoryClass().equals(factory.getName())) {
            throw new IllegalStateException("Generation ABI " + abi + " declares factory " + descriptor.factoryClass() + ".");
        }
        return descriptor.fingerprint();
    }

    static Descriptor load(int abi) {
        String resource = "/META-INF/iris/generation-kernels/abi-" + abi + ".revision";
        try (InputStream input = GenerationBuildRevision.class.getResourceAsStream(resource)) {
            if (input == null) {
                throw new IOException("Missing generation kernel build revision " + resource + ".");
            }
            byte[] bytes = input.readNBytes(MAXIMUM_BYTES + 1);
            String[] lines = new String(bytes, StandardCharsets.UTF_8).split("\n", -1);
            if (lines.length < 4 || !lines[2].startsWith("factory\t")) {
                throw new IOException("Generation build revision has no factory identity.");
            }
            String factoryClass = lines[2].substring("factory\t".length());
            if (!factoryClass.matches("[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)+")) {
                throw new IOException("Invalid generation kernel factory identity.");
            }
            String fingerprint = fingerprint(abi, factoryClass, bytes);
            List<GenerationKernelRegistry.AlgorithmVersion> algorithms = new ArrayList<>();
            for (String line : lines) {
                if (line.startsWith("algorithm\t")) {
                    String[] fields = line.split("\t", -1);
                    algorithms.add(new GenerationKernelRegistry.AlgorithmVersion(
                            Integer.parseInt(fields[1]), Integer.parseInt(fields[2])));
                }
            }
            return new Descriptor(abi, factoryClass, List.copyOf(algorithms), fingerprint);
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot load Iris generation build revision for ABI " + abi + ".", failure);
        }
    }

    static String fingerprint(int abi, String factoryClass, byte[] bytes) throws IOException {
        Objects.requireNonNull(factoryClass, "factoryClass");
        Objects.requireNonNull(bytes, "bytes");
        if (abi < 1 || bytes.length == 0 || bytes.length > MAXIMUM_BYTES) {
            throw new IOException("Invalid generation build revision size or ABI.");
        }
        String source = new String(bytes, StandardCharsets.UTF_8);
        String prefix = "iris-generation-build-revision-v1\nabi\t" + abi + "\nfactory\t" + factoryClass + "\n";
        if (!source.startsWith(prefix) || !source.endsWith("\n") || source.indexOf('\r') >= 0
                || !source.contains("\nsource\t") || !source.contains("\ndependency\t")) {
            throw new IOException("Generation build revision does not match ABI " + abi + " and factory " + factoryClass + ".");
        }
        requireCanonicalEntries(source.substring(prefix.length()));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static void requireCanonicalEntries(String source) throws IOException {
        String[] entries = source.split("\n", -1);
        if (entries.length > MAXIMUM_ENTRIES) {
            throw new IOException("Generation build revision has too many entries.");
        }
        CanonicalEntryOrder order = new CanonicalEntryOrder();
        for (int index = 0; index < entries.length - 1; index++) {
            order.accept(entries[index].split("\t", -1));
        }
        order.requireScopeAndAlgorithm();
    }

    record Descriptor(int abi, String factoryClass, List<GenerationKernelRegistry.AlgorithmVersion> algorithms,
                      String fingerprint) {
    }

    /**
     * Checks a revision's entries one at a time: algorithm versions first, strictly ascending, then keyed entries
     * grouped by type in {@link EntryType} order with strictly ascending keys inside each group.
     */
    private static final class CanonicalEntryOrder {
        private static final int NO_TYPE_YET = -1;

        private int previousTypeOrder = NO_TYPE_YET;
        private String previousKey = "";
        private boolean hasScope;
        private boolean hasAlgorithm;
        private int previousRng;
        private int previousSeed;

        void accept(String[] fields) throws IOException {
            if (fields[0].equals("algorithm")) {
                acceptAlgorithm(fields);
                return;
            }
            acceptKeyed(EntryType.named(fields[0]), fields);
        }

        void requireScopeAndAlgorithm() throws IOException {
            if (!hasScope || !hasAlgorithm) {
                throw new IOException("Generation build revision has no source scope or algorithm version.");
            }
        }

        private void acceptAlgorithm(String[] fields) throws IOException {
            if (previousTypeOrder != NO_TYPE_YET || fields.length != 3
                    || !POSITIVE_VERSION.matcher(fields[1]).matches()
                    || !POSITIVE_VERSION.matcher(fields[2]).matches()) {
                throw new IOException("Generation build revision contains an invalid algorithm version.");
            }
            int rng = Integer.parseInt(fields[1]);
            int seed = Integer.parseInt(fields[2]);
            if (rng < previousRng || (rng == previousRng && seed <= previousSeed)) {
                throw new IOException("Generation kernel algorithm versions are not canonical.");
            }
            previousRng = rng;
            previousSeed = seed;
            hasAlgorithm = true;
        }

        private void acceptKeyed(EntryType type, String[] fields) throws IOException {
            if (type == null || type.ordinal() < previousTypeOrder || !type.isWellFormed(fields)
                    || (type.ordinal() == previousTypeOrder && fields[1].compareTo(previousKey) <= 0)) {
                throw new IOException("Generation build revision contains an invalid or noncanonical entry.");
            }
            previousTypeOrder = type.ordinal();
            previousKey = fields[1];
            hasScope |= type == EntryType.SCOPE;
        }
    }

    /** The keyed entry types, in the order a canonical revision lists them. Hashed entries carry a SHA-256. */
    private enum EntryType {
        SCOPE("scope", false),
        EXCLUDE("exclude", false),
        SOURCE("source", true),
        DEPENDENCY("dependency", true);

        private final String name;
        private final boolean hashed;

        EntryType(String name, boolean hashed) {
            this.name = name;
            this.hashed = hashed;
        }

        static EntryType named(String name) {
            for (EntryType type : values()) {
                if (type.name.equals(name)) {
                    return type;
                }
            }
            return null;
        }

        boolean isWellFormed(String[] fields) {
            return fields.length == (hashed ? 3 : 2)
                    && !fields[1].isBlank()
                    && fields[1].chars().noneMatch(Character::isWhitespace)
                    && (!hashed || SHA256.matcher(fields[2]).matches());
        }
    }
}
