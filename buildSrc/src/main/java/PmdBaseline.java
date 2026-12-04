import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.File;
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

/**
 * The accepted PMD violations, keyed by rule, source type and symbol rather than line so unrelated edits do not
 * move them. The source type is the fully qualified name of the file's top-level type, so moving a file to another
 * module or source root keeps its entries. Size and complexity rules carry their metric; the other rules carry an
 * occurrence count.
 */
final class PmdBaseline {
    static final String HEADER = """
            # PMD violations that predate the rules. `check` fails on any violation missing here or whose value grew.
            # Columns: rule, source type (the file's top-level type), symbol, value (the metric for size and complexity rules,
            # otherwise the count).
            # `./gradlew pmdBaselineShrink` drops fixed entries and lowers improved values; it never adds or raises one.
            """;
    private static final Set<String> METRIC_RULES = Set.of("CyclomaticComplexity", "NcssCount");
    private static final Pattern QUOTED = Pattern.compile("'([^']*)'");
    private static final Pattern NUMBER = Pattern.compile("\\d+");
    private static final String JAVA_SUFFIX = ".java";

    private final Map<Key, Integer> values;

    private PmdBaseline(Map<Key, Integer> values) {
        this.values = values;
    }

    static PmdBaseline fromReports(Iterable<File> reports) throws IOException {
        Map<Key, Integer> values = new TreeMap<>();
        for (File report : reports) {
            if (report.isFile()) {
                readReport(report, values);
            }
        }
        return new PmdBaseline(values);
    }

    static PmdBaseline read(Path file) throws IOException {
        Map<Key, Integer> values = new TreeMap<>();
        if (!Files.isRegularFile(file)) {
            return new PmdBaseline(values);
        }
        for (String line : Files.readAllLines(file)) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            String[] columns = line.split("\t", -1);
            if (columns.length != 4) {
                throw new IOException("Malformed PMD baseline line: " + line);
            }
            values.put(new Key(columns[0], columns[1], columns[2]), Integer.parseInt(columns[3]));
        }
        return new PmdBaseline(values);
    }

    void write(Path file) throws IOException {
        StringBuilder text = new StringBuilder(HEADER);
        values.forEach((key, value) -> text.append(key.rule()).append('\t').append(key.sourceType()).append('\t')
                .append(key.symbol()).append('\t').append(value).append('\n'));
        Files.writeString(file, text);
    }

    int size() {
        return values.size();
    }

    /** Every current violation that is absent from this baseline or larger than its accepted value. */
    List<String> regressionsIn(PmdBaseline current) {
        List<String> regressions = new ArrayList<>();
        current.values.forEach((key, value) -> {
            Integer accepted = values.get(key);
            if (accepted == null) {
                regressions.add("new: " + key + " (" + value + ")");
            } else if (value > accepted) {
                regressions.add("worse: " + key + " (" + accepted + " -> " + value + ")");
            }
        });
        return regressions;
    }

    /** This baseline limited to violations that still exist, each lowered to its current value. */
    PmdBaseline shrunkTo(PmdBaseline current) {
        Map<Key, Integer> kept = new TreeMap<>();
        values.forEach((key, accepted) -> {
            Integer value = current.values.get(key);
            if (value != null) {
                kept.put(key, Math.min(accepted, value));
            }
        });
        return new PmdBaseline(kept);
    }

    boolean sameAs(PmdBaseline other) {
        return values.equals(other.values);
    }

    private static void readReport(File report, Map<Key, Integer> values) throws IOException {
        NodeList files = parse(report).getElementsByTagName("file");
        for (int fileIndex = 0; fileIndex < files.getLength(); fileIndex++) {
            Element file = (Element) files.item(fileIndex);
            String topLevelTypeName = topLevelTypeName(file.getAttribute("name"));
            NodeList violations = file.getElementsByTagName("violation");
            for (int index = 0; index < violations.getLength(); index++) {
                Element violation = (Element) violations.item(index);
                String rule = violation.getAttribute("rule");
                String message = violation.getTextContent().trim();
                int value = METRIC_RULES.contains(rule) ? metric(message) : 1;
                Key key = new Key(rule, sourceType(violation, topLevelTypeName), symbol(violation, message));
                values.merge(key, value, Integer::sum);
            }
        }
    }

    private static Document parse(File report) throws IOException {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            return factory.newDocumentBuilder().parse(report);
        } catch (ParserConfigurationException | SAXException e) {
            throw new IOException("Unreadable PMD report " + report, e);
        }
    }

    private static String topLevelTypeName(String file) {
        String fileName = Path.of(file).getFileName().toString();
        return fileName.endsWith(JAVA_SUFFIX) ? fileName.substring(0, fileName.length() - JAVA_SUFFIX.length()) : fileName;
    }

    private static String sourceType(Element violation, String topLevelTypeName) {
        String packageName = violation.getAttribute("package");
        return packageName.isEmpty() ? topLevelTypeName : packageName + "." + topLevelTypeName;
    }

    private static String symbol(Element violation, String message) {
        Matcher quoted = QUOTED.matcher(message);
        String member = quoted.find() ? quoted.group(1) : firstPresent(violation, "method", "variable");
        return violation.getAttribute("class") + "#" + member;
    }

    private static String firstPresent(Element violation, String... attributes) {
        for (String attribute : attributes) {
            if (violation.hasAttribute(attribute)) {
                return violation.getAttribute(attribute);
            }
        }
        return "";
    }

    private static int metric(String message) {
        Matcher number = NUMBER.matcher(QUOTED.matcher(message).replaceAll(""));
        if (!number.find()) {
            throw new IllegalArgumentException("PMD metric message has no value: " + message);
        }
        return Integer.parseInt(number.group());
    }

    record Key(String rule, String sourceType, String symbol) implements Comparable<Key> {
        @Override
        public int compareTo(Key other) {
            int bySourceType = sourceType.compareTo(other.sourceType);
            if (bySourceType != 0) {
                return bySourceType;
            }
            int byRule = rule.compareTo(other.rule);
            return byRule != 0 ? byRule : symbol.compareTo(other.symbol);
        }

        @Override
        public String toString() {
            return rule + " " + sourceType + " " + symbol;
        }
    }
}
