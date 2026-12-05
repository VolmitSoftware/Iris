package art.arcane.iris.purity;

import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.Assert.assertTrue;

/**
 * Counts the process-wide lookups in every production source of core, the Bukkit plugin and the shared modded code,
 * and holds each file to the count recorded in {@code config/purity/global-lookups.tsv}.
 * <p>
 * The ledger only shrinks: a file may not gain a lookup, and a file that lost one must have its row lowered (or
 * removed at zero) in the same change, so every improvement stays locked in. Rows are keyed by the path below
 * {@code src/main/java}, so a file that moves between modules keeps its row. Comments and string literals are not
 * counted; the class that owns a lookup is not counted for its own kind.
 */
public class GlobalLookupLedgerTest {
    private static final Path LEDGER = Path.of("../config/purity/global-lookups.tsv");
    private static final List<Path> PRODUCTION_ROOTS = List.of(
            Path.of("src/main/java"),
            Path.of("../adapters/bukkit/plugin/src/main/java"),
            Path.of("../adapters/modded-common/src/main/java"));
    private static final int MINIMUM_SCANNED_FILES = 2000;

    enum Lookup {
        SERVICES("art/arcane/iris/spi/IrisServices.java", "\\bIrisServices(\\.\\w+\\(|::)|\\bIris\\.service\\("),
        PLATFORMS("art/arcane/iris/spi/IrisPlatforms.java", "\\bIrisPlatforms(\\.\\w+\\(|::)"),
        SETTINGS("art/arcane/iris/configuration/IrisSettings.java", "\\bIrisSettings(\\.get\\(\\)|::get\\b|\\.settings\\b)"),
        TOOLBELT("art/arcane/iris/world/IrisToolbelt.java", "\\bIrisToolbelt(\\.[a-z]\\w*\\(|::)|\\bGeneratedWorlds\\.live\\("),
        NMS("art/arcane/iris/platform/bukkit/nms/INMS.java", "\\bINMS(\\.get\\(\\)|::get\\b)"),
        PLUGIN_INSTANCE("art/arcane/iris/Iris.java", "\\bIris\\.instance\\b"),
        SCHEDULER(Set.of("art/arcane/iris/world/task/Scheduler.java", "art/arcane/iris/world/task/Scheduling.java"),
                "\\b(Scheduler|Scheduling)(\\.[a-z]\\w*\\(|::)");

        private final Set<String> owners;
        private final Pattern use;

        Lookup(String owner, String use) {
            this(Set.of(owner), use);
        }

        Lookup(Set<String> owners, String use) {
            this.owners = owners;
            this.use = Pattern.compile(use);
        }

        int countIn(String file, String code) {
            if (owners.contains(file)) {
                return 0;
            }
            Matcher matcher = use.matcher(code);
            int count = 0;
            while (matcher.find()) {
                count++;
            }
            return count;
        }
    }

    @Test
    public void noFileLooksUpMoreThanItsLedgerRowAllows() throws IOException {
        Map<String, Integer> ledger = readLedger();
        List<String> grown = new ArrayList<>();
        currentCounts().forEach((key, count) -> {
            int allowed = ledger.getOrDefault(key, 0);
            if (count > allowed) {
                grown.add("\n  " + key + " " + allowed + " -> " + count);
            }
        });

        assertTrue("These files look up process-wide state more often than the ledger allows; hand them the value "
                + "from whoever builds them instead:" + String.join("", grown), grown.isEmpty());
    }

    @Test
    public void everyLedgerRowMatchesItsFileSoImprovementsStayLockedIn() throws IOException {
        Map<String, Integer> current = currentCounts();
        List<String> stale = new ArrayList<>();
        readLedger().forEach((key, allowed) -> {
            int count = current.getOrDefault(key, 0);
            if (count < allowed) {
                stale.add("\n  " + key + " " + allowed + " -> " + count);
            }
        });

        assertTrue("These ledger rows are higher than their files need; lower them (drop a row at zero) in "
                + LEDGER + ":" + String.join("", stale), stale.isEmpty());
    }

    private static Map<String, Integer> currentCounts() throws IOException {
        Map<String, Integer> counts = new TreeMap<>();
        int scanned = 0;
        for (Path root : PRODUCTION_ROOTS) {
            try (Stream<Path> tree = Files.walk(root)) {
                for (Path source : tree.filter(path -> path.toString().endsWith(".java")).toList()) {
                    scanned++;
                    String file = root.relativize(source).toString().replace('\\', '/');
                    String code = JavaSourceCode.withoutCommentsAndLiterals(Files.readString(source));
                    for (Lookup lookup : Lookup.values()) {
                        int count = lookup.countIn(file, code);
                        if (count > 0) {
                            counts.merge(file + "\t" + lookup.name(), count, Integer::sum);
                        }
                    }
                }
            }
        }
        assertTrue("the ledger scan saw only " + scanned + " production sources, so it proves nothing",
                scanned >= MINIMUM_SCANNED_FILES);
        return counts;
    }

    private static Map<String, Integer> readLedger() throws IOException {
        Map<String, Integer> ledger = new TreeMap<>();
        for (String line : Files.readAllLines(LEDGER)) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            String[] columns = line.split("\t");
            ledger.put(columns[0] + "\t" + columns[1], Integer.parseInt(columns[2]));
        }
        return ledger;
    }

    /** Blanks comments and string, text-block and character literals so only code is matched. */
    static final class JavaSourceCode {
        private JavaSourceCode() {
        }

        static String withoutCommentsAndLiterals(String source) {
            StringBuilder code = new StringBuilder(source.length());
            int index = 0;
            while (index < source.length()) {
                char current = source.charAt(index);
                if (source.startsWith("//", index)) {
                    index = endOfLine(source, index);
                } else if (source.startsWith("/*", index)) {
                    int end = source.indexOf("*/", index + 2);
                    index = end < 0 ? source.length() : end + 2;
                    code.append(' ');
                } else if (source.startsWith("\"\"\"", index)) {
                    int end = source.indexOf("\"\"\"", index + 3);
                    index = end < 0 ? source.length() : end + 3;
                    code.append("\"\"");
                } else if (current == '"' || current == '\'') {
                    index = endOfQuoted(source, index, current);
                    code.append(current).append(current);
                } else {
                    code.append(current);
                    index++;
                }
            }
            return code.toString();
        }

        private static int endOfLine(String source, int index) {
            int end = source.indexOf('\n', index);
            return end < 0 ? source.length() : end;
        }

        private static int endOfQuoted(String source, int start, char quote) {
            int index = start + 1;
            while (index < source.length()) {
                char current = source.charAt(index);
                if (current == '\\') {
                    index += 2;
                } else if (current == quote || current == '\n') {
                    return index + 1;
                } else {
                    index++;
                }
            }
            return index;
        }
    }
}
