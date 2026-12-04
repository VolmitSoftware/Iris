package art.arcane.iris.pack;

import art.arcane.iris.pack.DefaultPackBootstrapProvisioner.PackSpec;
import art.arcane.iris.pack.DefaultPackBootstrapProvisioner.ProvisionOptions;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Properties;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Supplies the release archive of a managed pack: the cached archive while it is fresh, otherwise a download
 * (revalidated against the cache when it still matches the source), falling back to the cache or to the pack
 * already installed when every attempt fails.
 */
final class BootstrapArchiveSource {
    private static final int HTTP_OK = 200;
    private static final int HTTP_NOT_MODIFIED = 304;
    private static final int HTTP_REQUEST_TIMEOUT = 408;
    private static final int HTTP_TOO_EARLY = 425;
    private static final int HTTP_TOO_MANY_REQUESTS = 429;
    private static final int HTTP_SERVER_ERROR = 500;

    private final Path cacheRoot;
    private final Consumer<String> feedback;
    private final ProvisionOptions options;

    BootstrapArchiveSource(Path cacheRoot, Consumer<String> feedback, ProvisionOptions options) {
        this.cacheRoot = cacheRoot;
        this.feedback = feedback;
        this.options = options;
    }

    BootstrapArchive acquire(Properties marker, PackSpec spec) throws IOException {
        Path archivePath = cacheRoot.resolve("default-" + spec.key() + ".zip");
        Path metadataPath = cacheRoot.resolve("default-" + spec.key() + ".properties");
        Properties metadata = Files.isRegularFile(metadataPath) ? BootstrapFiles.loadProperties(metadataPath) : new Properties();
        boolean validCache = isValidCachedArchive(archivePath, spec);
        String cachedSource = metadata.getProperty("source", "");
        boolean cacheMatchesSource = validCache && (spec.source().toString().equals(cachedSource)
                || cachedSource.isBlank() && "overworld".equals(spec.key()));
        CachedArchive cache = new CachedArchive(archivePath, metadataPath, metadata, cacheMatchesSource);
        long fetchedAt = parseLong(metadata.getProperty("fetchedAt"), 0L);
        boolean fresh = cacheMatchesSource
                && options.clock().millis() - fetchedAt < options.refreshInterval().toMillis();
        if (fresh) {
            if (cachedSource.isBlank()) {
                metadata.setProperty("source", spec.source().toString());
                BootstrapFiles.storePropertiesAtomic(metadataPath, metadata);
            }
            return new BootstrapArchive(archivePath, BootstrapFingerprints.sha256(archivePath));
        }
        Download download = download(spec, cache);
        if (download.archive() != null) {
            return download.archive();
        }
        return fallback(marker, spec, cache, download.failure());
    }

    private boolean isValidCachedArchive(Path archivePath, PackSpec spec) {
        if (!Files.isRegularFile(archivePath)) {
            return false;
        }
        try {
            return BootstrapPackArchive.isValid(archivePath, spec);
        } catch (IOException exception) {
            feedback.accept("Cached Iris " + spec.key() + " release archive is invalid; downloading a replacement.");
            return false;
        }
    }

    private Download download(PackSpec spec, CachedArchive cache) throws IOException {
        IOException networkFailure = null;
        for (int attempt = 1; attempt <= options.attempts(); attempt++) {
            try {
                HttpResponse<InputStream> response = options.client().send(request(spec, cache), HttpResponse.BodyHandlers.ofInputStream());
                int status = response.statusCode();
                if (status == HTTP_NOT_MODIFIED && cache.matchesSource()) {
                    close(response.body());
                    return Download.of(revalidated(spec, cache));
                }
                if (status == HTTP_OK) {
                    return Download.of(stored(spec, cache, response));
                }
                close(response.body());
                networkFailure = new IOException("Iris " + spec.key() + " release download returned HTTP " + status);
                if (!retryableStatus(status)) {
                    break;
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IOException("Iris " + spec.key() + " release download was interrupted", exception);
            } catch (IOException exception) {
                networkFailure = exception;
            }
            if (attempt < options.attempts()) {
                pause(options.retryDelay().multipliedBy(attempt));
            }
        }
        return Download.failed(networkFailure);
    }

    private HttpRequest request(PackSpec spec, CachedArchive cache) {
        HttpRequest.Builder request = HttpRequest.newBuilder(spec.source())
                .timeout(options.requestTimeout())
                .header("Accept", "application/octet-stream")
                .header("User-Agent", "Iris-Bootstrap")
                .GET();
        if (cache.matchesSource()) {
            String etag = cache.metadata().getProperty("etag");
            String lastModified = cache.metadata().getProperty("lastModified");
            if (etag != null && !etag.isBlank()) {
                request.header("If-None-Match", etag);
            }
            if (lastModified != null && !lastModified.isBlank()) {
                request.header("If-Modified-Since", lastModified);
            }
        }
        return request.build();
    }

    private BootstrapArchive revalidated(PackSpec spec, CachedArchive cache) throws IOException {
        Properties metadata = cache.metadata();
        metadata.setProperty("source", spec.source().toString());
        metadata.setProperty("fetchedAt", Long.toString(options.clock().millis()));
        BootstrapFiles.storePropertiesAtomic(cache.metadataPath(), metadata);
        return new BootstrapArchive(cache.archivePath(), BootstrapFingerprints.sha256(cache.archivePath()));
    }

    private BootstrapArchive stored(PackSpec spec, CachedArchive cache, HttpResponse<InputStream> response)
            throws IOException {
        Path temporary = cacheRoot.resolve(".download-" + UUID.randomUUID() + ".zip");
        try {
            try (InputStream input = response.body(); OutputStream output = Files.newOutputStream(temporary)) {
                BootstrapPackArchive.copyLimited(input, output, options.maxArchiveBytes(), spec);
            }
            if (!BootstrapPackArchive.isValid(temporary, spec)) {
                throw new IOException("Downloaded Iris " + spec.key() + " release archive is invalid");
            }
            BootstrapFiles.move(temporary, cache.archivePath(), true);
        } finally {
            Files.deleteIfExists(temporary);
        }
        Properties updated = new Properties();
        response.headers().firstValue("etag").ifPresent(value -> updated.setProperty("etag", value));
        response.headers().firstValue("last-modified").ifPresent(value -> updated.setProperty("lastModified", value));
        updated.setProperty("source", spec.source().toString());
        updated.setProperty("fetchedAt", Long.toString(options.clock().millis()));
        updated.setProperty("sha256", BootstrapFingerprints.sha256(cache.archivePath()));
        BootstrapFiles.storePropertiesAtomic(cache.metadataPath(), updated);
        feedback.accept("Downloaded the Iris " + spec.key() + " release archive.");
        return new BootstrapArchive(cache.archivePath(), updated.getProperty("sha256"));
    }

    private BootstrapArchive fallback(Properties marker, PackSpec spec, CachedArchive cache,
                                      IOException networkFailure) throws IOException {
        if (cache.matchesSource()) {
            feedback.accept("Iris " + spec.key() + " release download failed; using the validated cached archive.");
            return new BootstrapArchive(cache.archivePath(), BootstrapFingerprints.sha256(cache.archivePath()));
        }
        if (isManagedPackOutputUsable(marker, cacheRoot.getParent().getParent(), spec)) {
            String sourceSha = BootstrapMarker.property(marker, spec, "sourceSha256");
            return new BootstrapArchive(null, sourceSha);
        }
        throw networkFailure == null
                ? new IOException("Iris " + spec.key() + " release archive is unavailable and no valid cache exists")
                : new IOException("Iris " + spec.key() + " release archive is unavailable and no valid cache exists", networkFailure);
    }

    private static boolean isManagedPackOutputUsable(Properties marker, Path dataDirectory, PackSpec spec) {
        String sourceSha = BootstrapMarker.property(marker, spec, "sourceSha256");
        String expectedFingerprint = BootstrapMarker.property(marker, spec, "fingerprint");
        if (sourceSha == null || sourceSha.isBlank() || expectedFingerprint == null || expectedFingerprint.isBlank()) {
            return false;
        }
        Path packRoot = dataDirectory.toAbsolutePath().normalize().resolve("packs").resolve(spec.key());
        try {
            return BootstrapLayout.isPackRoot(packRoot, spec) && BootstrapFingerprints.directoryFingerprint(packRoot).equals(expectedFingerprint);
        } catch (IOException | RuntimeException exception) {
            return false;
        }
    }

    private static boolean retryableStatus(int status) {
        return status == HTTP_REQUEST_TIMEOUT || status == HTTP_TOO_EARLY || status == HTTP_TOO_MANY_REQUESTS
                || status >= HTTP_SERVER_ERROR;
    }

    private static void pause(Duration duration) throws IOException {
        if (duration.isZero() || duration.isNegative()) {
            return;
        }
        try {
            Thread.sleep(duration.toMillis());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("Iris bootstrap pack retry wait was interrupted", exception);
        }
    }

    private static long parseLong(String value, long fallback) {
        if (value == null) {
            return fallback;
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException exception) {
            return fallback;
        }
    }

    private static void close(InputStream input) {
        try {
            input.close();
        } catch (IOException ignored) {
        }
    }

    private record CachedArchive(Path archivePath, Path metadataPath, Properties metadata, boolean matchesSource) {
    }

    /** One download run: the archive it produced, or the last failure when it produced none. */
    private record Download(BootstrapArchive archive, IOException failure) {
        static Download of(BootstrapArchive archive) {
            return new Download(archive, null);
        }

        static Download failed(IOException failure) {
            return new Download(null, failure);
        }
    }
}
