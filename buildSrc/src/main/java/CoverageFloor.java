import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The covered ratio of each tracked JaCoCo counter, rounded down to {@value #RATIO_DECIMALS} decimals so a recorded
 * floor never sits above the run it came from. The floor may only rise: a check fails when a ratio drops more than
 * {@link #TOLERANCE} below it, and raising keeps the higher of the recorded and the measured ratio. A floor file's
 * comment lines name the module and its tasks, so rewriting the file keeps them.
 */
final class CoverageFloor {
    private static final String COMMENT_PREFIX = "#";
    /** Concurrency tests take different branches from run to run, so identical code measures slightly differently. */
    static final BigDecimal TOLERANCE = new BigDecimal("0.0010");
    static final int RATIO_DECIMALS = 4;
    private static final String LOAD_EXTERNAL_DTD = "http://apache.org/xml/features/nonvalidating/load-external-dtd";

    private final List<String> comments;
    private final Map<Counter, BigDecimal> ratios;

    private CoverageFloor(List<String> comments, Map<Counter, BigDecimal> ratios) {
        this.comments = comments;
        this.ratios = ratios;
    }

    static CoverageFloor read(Path file) throws IOException {
        List<String> comments = new ArrayList<>();
        Map<Counter, BigDecimal> ratios = new EnumMap<>(Counter.class);
        for (String line : Files.readAllLines(file)) {
            if (line.startsWith(COMMENT_PREFIX)) {
                comments.add(line);
                continue;
            }
            if (line.isBlank()) {
                continue;
            }
            String[] entry = line.split("=", -1);
            if (entry.length != 2) {
                throw new IOException("Malformed coverage floor line: " + line);
            }
            ratios.put(Counter.forKey(entry[0].trim()), new BigDecimal(entry[1].trim()));
        }
        requireEveryCounter(ratios, file.toString());
        return new CoverageFloor(List.copyOf(comments), ratios);
    }

    /** The whole-report totals of a JaCoCo XML report: the counters that sit directly under its root element. */
    static CoverageFloor fromReport(File report) throws IOException {
        Map<Counter, BigDecimal> ratios = new EnumMap<>(Counter.class);
        NodeList children = parse(report).getChildNodes();
        for (int index = 0; index < children.getLength(); index++) {
            Node child = children.item(index);
            if (child instanceof Element counter && "counter".equals(counter.getTagName())) {
                Counter.forReportType(counter.getAttribute("type")).ifPresent(tracked -> ratios.put(tracked,
                        coveredRatio(counter.getAttribute("covered"), counter.getAttribute("missed"))));
            }
        }
        requireEveryCounter(ratios, report.toString());
        return new CoverageFloor(List.of(), ratios);
    }

    void write(Path file) throws IOException {
        StringBuilder text = new StringBuilder();
        comments.forEach(comment -> text.append(comment).append('\n'));
        ratios.forEach((counter, ratio) -> text.append(counter.key).append('=').append(ratio.toPlainString()).append('\n'));
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    /** Every counter whose measured ratio falls more than the tolerance below this floor. */
    List<String> dropsIn(CoverageFloor measured) {
        List<String> drops = new ArrayList<>();
        ratios.forEach((counter, floor) -> {
            BigDecimal ratio = measured.ratios.get(counter);
            if (ratio.compareTo(floor.subtract(TOLERANCE)) < 0) {
                drops.add(counter.key + ": " + floor.toPlainString() + " -> " + ratio.toPlainString());
            }
        });
        return drops;
    }

    /** This floor with each counter raised to the measured ratio where that is higher. */
    CoverageFloor raisedTo(CoverageFloor measured) {
        Map<Counter, BigDecimal> raised = new EnumMap<>(Counter.class);
        ratios.forEach((counter, floor) -> raised.put(counter, floor.max(measured.ratios.get(counter))));
        return new CoverageFloor(comments, raised);
    }

    boolean sameAs(CoverageFloor other) {
        return ratios.equals(other.ratios);
    }

    @Override
    public String toString() {
        List<String> entries = new ArrayList<>();
        ratios.forEach((counter, ratio) -> entries.add(counter.key + " " + ratio.toPlainString()));
        return String.join(", ", entries);
    }

    private static BigDecimal coveredRatio(String coveredCount, String missedCount) {
        long covered = Long.parseLong(coveredCount);
        long total = covered + Long.parseLong(missedCount);
        if (total == 0) {
            return BigDecimal.ZERO.setScale(RATIO_DECIMALS);
        }
        return BigDecimal.valueOf(covered).divide(BigDecimal.valueOf(total), RATIO_DECIMALS, RoundingMode.DOWN);
    }

    private static void requireEveryCounter(Map<Counter, BigDecimal> ratios, String source) throws IOException {
        for (Counter counter : Counter.values()) {
            if (!ratios.containsKey(counter)) {
                throw new IOException(source + " has no " + counter.key + " coverage");
            }
        }
    }

    private static Element parse(File report) throws IOException {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(LOAD_EXTERNAL_DTD, false);
            return factory.newDocumentBuilder().parse(report).getDocumentElement();
        } catch (ParserConfigurationException | SAXException e) {
            throw new IOException("Unreadable JaCoCo report " + report, e);
        }
    }

    enum Counter {
        INSTRUCTION("instruction"),
        BRANCH("branch");

        private final String key;

        Counter(String key) {
            this.key = key;
        }

        static Counter forKey(String key) throws IOException {
            for (Counter counter : values()) {
                if (counter.key.equals(key)) {
                    return counter;
                }
            }
            throw new IOException("Unknown coverage counter: " + key);
        }

        static Optional<Counter> forReportType(String type) {
            for (Counter counter : values()) {
                if (counter.name().equals(type)) {
                    return Optional.of(counter);
                }
            }
            return Optional.empty();
        }
    }
}
