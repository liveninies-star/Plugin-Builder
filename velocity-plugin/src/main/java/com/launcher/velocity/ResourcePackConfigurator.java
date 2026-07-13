package com.launcher.velocity;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

/**
 * Updates the backend server's server.properties to configure (or clear)
 * the resource pack URL.
 */
public class ResourcePackConfigurator {

    private static final String RESOURCE_PACK_KEY = "resource-pack";
    private static final String RESOURCE_PACK_SHA1_KEY = "resource-pack-sha1";

    private final Logger logger;

    public ResourcePackConfigurator(Logger logger) {
        this.logger = logger;
    }

    /**
     * Sets or clears the resource-pack URL in server.properties.
     *
     * @param serverDirectory the backend server root folder
     * @param resourcePackUrl the URL to set, or empty/null to clear it
     * @throws IOException on file system errors
     */
    public void configure(Path serverDirectory, String resourcePackUrl) throws IOException {
        Path propsFile = serverDirectory.resolve("server.properties");

        if (!Files.exists(propsFile)) {
            logger.warning("[ResourcePackConfigurator] server.properties not found at " + propsFile
                    + " — skipping resource pack configuration.");
            return;
        }

        List<String> lines = new ArrayList<>(Files.readAllLines(propsFile, StandardCharsets.UTF_8));
        boolean urlSet = false;

        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.startsWith(RESOURCE_PACK_KEY + "=")) {
                String value = (resourcePackUrl != null && !resourcePackUrl.isBlank())
                        ? resourcePackUrl : "";
                lines.set(i, RESOURCE_PACK_KEY + "=" + value);
                urlSet = true;
            } else if (line.startsWith(RESOURCE_PACK_SHA1_KEY + "=")) {
                // Always clear SHA1 — we don't compute it
                lines.set(i, RESOURCE_PACK_SHA1_KEY + "=");
            }
        }

        // If the key wasn't present at all, append it
        if (!urlSet) {
            String value = (resourcePackUrl != null && !resourcePackUrl.isBlank()) ? resourcePackUrl : "";
            lines.add(RESOURCE_PACK_KEY + "=" + value);
            lines.add(RESOURCE_PACK_SHA1_KEY + "=");
        }

        Files.write(propsFile, lines, StandardCharsets.UTF_8);

        if (resourcePackUrl != null && !resourcePackUrl.isBlank()) {
            logger.info("[ResourcePackConfigurator] Resource pack set to: " + resourcePackUrl);
        } else {
            logger.info("[ResourcePackConfigurator] Resource pack cleared.");
        }
    }
}
