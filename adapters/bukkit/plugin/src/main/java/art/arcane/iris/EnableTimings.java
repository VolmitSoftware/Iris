package art.arcane.iris;

import art.arcane.iris.localization.ChatReport;
import art.arcane.iris.spi.IrisLogging;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Times the enable phases and the services that were slow to enable, and reports them once enable is done.
 */
final class EnableTimings {
    private static final long REPORTED_PHASE_MIN_MS = 100;
    private static final long SLOW_SERVICE_MIN_MS = 1000;

    private final long startedAt = System.nanoTime();
    private final Map<String, Long> phaseMillis = new LinkedHashMap<>();
    private final Map<String, Long> serviceMillis = new LinkedHashMap<>();
    private long lastMark = startedAt;

    void mark(String phase) {
        long now = System.nanoTime();
        phaseMillis.put(phase, TimeUnit.NANOSECONDS.toMillis(now - lastMark));
        lastMark = now;
    }

    void markService(String service, long serviceStartedAt) {
        serviceMillis.put(service, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - serviceStartedAt));
    }

    void report() {
        String total = seconds(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt));
        ChatReport.Builder report = ChatReport.of(ChatReport.Tone.SUCCESS, "Enabled in " + total).unlimited();
        slowestFirst(phaseMillis, REPORTED_PHASE_MIN_MS)
                .forEach(phase -> report.entry(titleCase(phase.getKey()), seconds(phase.getValue())));
        String slowServices = slowestFirst(serviceMillis, SLOW_SERVICE_MIN_MS).stream()
                .map(service -> service.getKey() + " " + seconds(service.getValue()))
                .collect(Collectors.joining(", "));
        if (!slowServices.isEmpty()) {
            report.entry("Slow Services", slowServices);
        }
        report.build().consoleLines().forEach(IrisLogging::notice);
    }

    private static List<Map.Entry<String, Long>> slowestFirst(Map<String, Long> millisByName, long minimumMillis) {
        return millisByName.entrySet().stream()
                .filter(entry -> entry.getValue() >= minimumMillis)
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .toList();
    }

    private static String titleCase(String camelCaseName) {
        String spaced = camelCaseName.replaceAll("(?<=[a-z])(?=[A-Z])", " ");
        return Arrays.stream(spaced.split(" "))
                .map(word -> word.isEmpty() ? word : Character.toUpperCase(word.charAt(0)) + word.substring(1))
                .collect(Collectors.joining(" "));
    }

    private static String seconds(long millis) {
        return String.format(Locale.ROOT, "%.1fs", millis / 1000.0);
    }
}
