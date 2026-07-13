package com.launcher.velocity;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.logging.Logger;

/**
 * Downloads a map ZIP (or server JAR) from a URL to a temporary file.
 * The caller is responsible for deleting the file after use.
 *
 * A single HttpClient instance is reused for all requests to avoid
 * creating a new thread pool on every download.
 */
public class DownloadManager {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration REQUEST_TIMEOUT = Duration.ofMinutes(10);

    private final Logger logger;
    private final Path tempDirectory;
    private final HttpClient client;

    public DownloadManager(Logger logger, Path tempDirectory) {
        this.logger = logger;
        this.tempDirectory = tempDirectory;
        this.client = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    /**
     * Downloads the given URL to a temp file inside the plugin's temp directory.
     *
     * @param url the download URL
     * @return path to the downloaded file
     * @throws IOException          on network or file system errors
     * @throws InterruptedException if interrupted
     */
    public Path download(String url) throws IOException, InterruptedException {
        Files.createDirectories(tempDirectory);
        Path dest = Files.createTempFile(tempDirectory, "launcher-download-", ".tmp");

        logger.info("[DownloadManager] Downloading: " + url);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(REQUEST_TIMEOUT)
                .GET()
                .build();

        HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());

        try (InputStream body = response.body()) {
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                Files.deleteIfExists(dest);
                throw new IOException("Download failed with HTTP status "
                        + response.statusCode() + " for URL: " + url);
            }
            Files.copy(body, dest, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }

        long size = Files.size(dest);
        logger.info("[DownloadManager] Downloaded " + size + " bytes to " + dest.getFileName());
        return dest;
    }

    /**
     * Silently deletes a file, logging a warning on failure.
     */
    public void deleteSilently(Path file) {
        if (file == null) return;
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            logger.warning("[DownloadManager] Could not delete temp file " + file + ": " + e.getMessage());
        }
    }
}
