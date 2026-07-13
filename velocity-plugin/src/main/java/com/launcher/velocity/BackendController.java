package com.launcher.velocity;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;

/**
 * Manages the backend Minecraft server as a child Java process.
 *
 * Responsible only for process lifecycle:
 *   - starting the server
 *   - detecting readiness via a configurable stdout pattern
 *   - stopping gracefully (stop command → timeout → force kill)
 *   - force-killing
 *   - sending stdin commands
 *   - tracking the active version id
 *
 * No deployment, downloading, archive extraction, world replacement,
 * GUI logic or configuration belongs here.
 */
public class BackendController {

    private static final int GRACEFUL_STOP_TIMEOUT_SECONDS = 30;

    private final Logger logger;

    private final AtomicReference<Process> process = new AtomicReference<>(null);
    private final AtomicBoolean ready = new AtomicBoolean(false);
    private final AtomicReference<String> activeVersion = new AtomicReference<>(null);

    public BackendController(Logger logger) {
        this.logger = logger;
    }

    /**
     * Starts the backend server and blocks until it signals readiness or fails.
     *
     * @param serverDirectory    the server folder to run from
     * @param versionId          logical version identifier (for tracking)
     * @param command            command array (e.g. ["java", "-jar", "server.jar", "nogui"])
     * @param readinessPattern   substring that, when found in stdout, marks the server as ready
     * @param timeoutSeconds     how long to wait for readiness before giving up
     * @throws IOException          if the process cannot be started
     * @throws InterruptedException if the calling thread is interrupted
     * @throws IllegalStateException if a server is already running
     */
    public void start(Path serverDirectory, String versionId, String[] command,
                      String readinessPattern, long timeoutSeconds)
            throws IOException, InterruptedException {

        if (isRunning()) {
            throw new IllegalStateException(
                    "Backend is already running. Stop it before starting again.");
        }

        logger.info("[BackendController] Starting backend version '" + versionId
                + "' from " + serverDirectory + " (waiting for '" + readinessPattern + "')");

        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(serverDirectory.toFile());
        pb.redirectErrorStream(true);

        Process p = pb.start();
        process.set(p);
        ready.set(false);
        activeVersion.set(versionId);

        // Read stdout in a background thread; flag ready when the pattern is seen
        Thread reader = new Thread(
                () -> readOutput(p, readinessPattern),
                "backend-stdout-reader");
        reader.setDaemon(true);
        reader.start();

        // Wait for readiness or process exit, up to timeout
        long deadline = System.currentTimeMillis() + timeoutSeconds * 1000L;
        synchronized (ready) {
            while (!ready.get() && p.isAlive()) {
                long remaining = deadline - System.currentTimeMillis();
                if (remaining <= 0) break;
                ready.wait(Math.min(remaining, 500));
            }
        }

        if (!ready.get()) {
            // Timed out or process died
            boolean alive = p.isAlive();
            if (alive) p.destroyForcibly();
            process.set(null);
            activeVersion.set(null);
            String reason = alive
                    ? "timed out after " + timeoutSeconds + "s waiting for readiness pattern"
                    : "exited before becoming ready (exit code " + p.exitValue() + ")";
            throw new IOException("Backend failed to start: " + reason);
        }

        logger.info("[BackendController] Backend version '" + versionId + "' is ready.");
    }

    /**
     * Gracefully stops the backend by sending the Minecraft 'stop' command,
     * then waits up to GRACEFUL_STOP_TIMEOUT_SECONDS before force-killing.
     */
    public void stop() throws InterruptedException {
        Process p = process.get();
        if (p == null || !p.isAlive()) {
            logger.info("[BackendController] No running backend to stop.");
            clearState();
            return;
        }

        logger.info("[BackendController] Sending 'stop' to backend...");
        sendCommand("stop");

        boolean exited = p.waitFor(GRACEFUL_STOP_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        if (!exited) {
            logger.warning("[BackendController] Backend did not stop in time; force-killing.");
            p.destroyForcibly();
            p.waitFor(5, TimeUnit.SECONDS);
        }

        clearState();
        logger.info("[BackendController] Backend stopped.");
    }

    /**
     * Forcefully kills the backend process immediately.
     */
    public void forceStop() throws InterruptedException {
        Process p = process.get();
        if (p != null) {
            logger.warning("[BackendController] Force-stopping backend.");
            p.destroyForcibly();
            p.waitFor(5, TimeUnit.SECONDS);
        }
        clearState();
    }

    /**
     * Sends a newline-terminated command to the backend's standard input.
     */
    public void sendCommand(String command) {
        Process p = process.get();
        if (p == null || !p.isAlive()) return;
        try {
            OutputStream stdin = p.getOutputStream();
            stdin.write((command + "\n").getBytes(StandardCharsets.UTF_8));
            stdin.flush();
        } catch (IOException e) {
            logger.warning("[BackendController] Failed to send command '" + command
                    + "': " + e.getMessage());
        }
    }

    public boolean isRunning() {
        Process p = process.get();
        return p != null && p.isAlive();
    }

    public boolean isReady() {
        return ready.get();
    }

    public String getActiveVersion() {
        return activeVersion.get();
    }

    // ─── Private ─────────────────────────────────────────────────────────────

    private void readOutput(Process p, String readinessPattern) {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(p.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                logger.info("[Backend] " + line);
                if (!ready.get() && line.contains(readinessPattern)) {
                    synchronized (ready) {
                        ready.set(true);
                        ready.notifyAll();
                    }
                }
            }
        } catch (IOException e) {
            logger.warning("[BackendController] stdout reader error: " + e.getMessage());
        } finally {
            // Wake any thread waiting for readiness in case the process died early
            synchronized (ready) {
                ready.notifyAll();
            }
        }
    }

    private void clearState() {
        process.set(null);
        ready.set(false);
        activeVersion.set(null);
    }
}
