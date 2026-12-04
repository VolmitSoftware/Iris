package art.arcane.iris.localization;

import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.util.localization.LanguageCatalogMerge;
import art.arcane.volmlib.util.localization.LanguageUpstreamSync;
import art.arcane.volmlib.util.localization.LocalizationIssue;
import art.arcane.volmlib.util.localization.LocalizationReloadResult;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/** What Iris says about its languages: the debug report, the log lines after a sync and a rejected reload. */
final class LanguageReports {
    private static final int SHORT_REVISION_LENGTH = 7;
    private static final int MAX_REPORTED_ISSUES = 12;

    private LanguageReports() {
    }

    static void rejectedReload(String locale, String activeLocale, LocalizationReloadResult result) {
        IrisLogging.error("Rejected locale reload for " + locale + "; continuing with " + activeLocale + ".");
        List<LocalizationIssue> issues = result.validation().errors();
        for (int index = 0; index < Math.min(issues.size(), MAX_REPORTED_ISSUES); index++) {
            LocalizationIssue issue = issues.get(index);
            IrisLogging.error(issue.source() + " [" + issue.key() + "]: " + issue.detail());
        }
        if (issues.size() > MAX_REPORTED_ISSUES) {
            IrisLogging.error((issues.size() - MAX_REPORTED_ISSUES) + " additional locale errors were omitted.");
        }
        if (result.failure() != null) {
            IrisLogging.reportError(result.failure());
        }
    }

    static String debugReport(String activeLocale, String sourceDescription, Optional<LanguageUpstreamSync.Status> status) {
        StringBuilder report = new StringBuilder("Language: ").append(activeLocale)
                .append(" (source ").append(sourceDescription).append(')');
        if (status.isEmpty()) {
            return report.append("\n  Upstream sync: unavailable").toString();
        }
        LanguageUpstreamSync.Status current = status.get();
        report.append("\n  Revision: ").append(current.revision().orElse("none"));
        report.append("\n  Last check: ").append(timestamp(current.lastCheckMillis()));
        report.append("\n  Last stored check: ").append(timestamp(current.checkedMillis()));
        report.append("\n  Last error: ").append(current.lastError().orElse("none"));
        if (current.checking()) {
            report.append("\n  Check in progress");
        }
        return report.toString();
    }

    static LanguageUpstreamSync.SyncReport log(LanguageUpstreamSync.SyncReport report, String englishLocale,
                                               Supplier<String> sourceDescription) {
        String revision = report.revision().map(sha -> sha.substring(0, Math.min(SHORT_REVISION_LENGTH, sha.length())))
                .orElse("unknown");
        for (String locale : report.changedLocales()) {
            LanguageCatalogMerge.MergeResult result = report.merged().get(locale);
            String source = locale.equals(englishLocale)
                    ? "the built-in catalog" : sourceDescription.get() + " (" + revision + ")";
            IrisLogging.info("Updated Iris language " + locale + " from " + source + ": " + result.summary() + ".");
        }
        if (report.coolingDown()) {
            IrisLogging.debug("Iris language source " + sourceDescription.get() + " was checked recently; the next check is allowed in "
                    + report.cooldownRemaining() + ".");
        } else if (isQuietMatch(report)) {
            IrisLogging.debug("Iris languages match " + sourceDescription.get() + " (" + revision + ").");
        }
        return report;
    }

    private static boolean isQuietMatch(LanguageUpstreamSync.SyncReport report) {
        return report.failure().isEmpty() && report.changedLocales().isEmpty() && report.failures().isEmpty()
                && report.revision().isPresent();
    }

    private static String timestamp(long millis) {
        return millis == 0L ? "never" : Instant.ofEpochMilli(millis).toString();
    }
}
