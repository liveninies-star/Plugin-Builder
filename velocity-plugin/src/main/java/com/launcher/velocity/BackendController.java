package com.launcher.velocity;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;

/**
 * Manages the backend Minecraft server as a child Java process.
 * Responsible only for process lifecycle — start, stop, force-kill,
 * readiness detection and stdin command dispatch.
 * No deployment, GUI or download logic belongs here.
 */
public class BackendController {

    private static final String READY_MARKER = "Done (";
    private static final int GRACEFUL_STOP_TIMEOUT_SECONDS = 30;

    private final Logger logger;

    private final AtomicReference<Process> process = new AtomicReference<>(null);
    private final AtomicBoolean ready = new AtomicBoolean(false);
    private final AtomicReference<String> activeVersion = new AtomicReference<>(null);

    public BackendController(Logger logger) {
        this.logger = logger;
    }

    /**
     * Starts the Minecraft server located in the given directory.
     * Blocks until the server signals it is ready to accept connections,
     * or until an error occurs.
     *
     * @param serverDirectory  absolute path to the server folder
     * @param versionId        logical version identifier (for tracking)
     * @param startCommand     command array to launch the server (e.g. ["java", "-jar", "server.jar", "nogui"])
     * @throws IOException          if the process cannot be started
     * @throws InterruptedException if the calling thread is interrupted while waiting
     */
    public void start(Path serverDirectory, String versionId, String[] startCommand)
            throws IOException, InterruptedException {

        if (isRunning()) {
            throw new IllegalStateException("Backend is already running. Stop it before starting again.");
        }

        logger.info("[BackendController] Starting backend version '" + versionId
                + "' from " + serverDirectory);

        ProcessBuilder pb = new ProcessBuilder(startCommand);
        pb.directory(serverDirectory.toFile());
        pb.redirectErrorStream(true);

        Process p = pb.start();
        process.set(p);
        ready.set(false);
        activeVersion.set(versionId);

        // Read stdout in a dedicated thread; detect the ready marker
        Thread reader = new Thread(() -> readOutput(p), "backend-stdout-reader");
        reader.setDaemon(true);
        reader.start();

        // Wait for the ready signal (reader sets ready=true and notifies)
        synchronized (ready) {
            while (!ready.get() && p.isAlive()) {
                ready.wait(500);
            }
        }

        if (!p.isAlive()) {
            process.set(null);
            activeVersion.set(null);
            throw new IOException("Backend process exited before becoming ready (exit code "
                    + p.exitValue() + ").");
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
            process.set(null);
            ready.set(false);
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

        process.set(null);
        ready.set(false);
        activeVersion.set(null);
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
        process.set(null);
        ready.set(false);
        activeVersion.set(null);
    }

    /**
     * Sends a command string to the backend's standard input.
     */
    public void sendCommand(String command) {
        Process p = process.get();
        if (p == null || !p.isAlive()) return;
        try {
            OutputStream stdin = p.getOutputStream();
            stdin.write((command + "\n").getBytes());
            stdin.flush();
        } catch (IOException e) {
            logger.warning("[BackendController] Failed to send command '" + command + "': " + e.getMessage());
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

    private void readOutput(Process p) {
        try (var reader = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                logger.info("[Backend] " + line);
                if (!ready.get() && line.contains(READY_MARKER)) {
                    synchronized (ready) {
                        ready.set(true);
                        ready.notifyAll();
                    }
                }
            }
        } catch (IOException e) {
            logger.warning("[BackendController] stdout reader error: " + e.getMessage());
        } finally {
            // If the process ends without ever signalling ready, wake up any waiting thread
            synchronized (ready) {
                ready.notifyAll();
            }
        }
    }
}
