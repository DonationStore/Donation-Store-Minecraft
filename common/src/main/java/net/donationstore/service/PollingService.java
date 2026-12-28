package net.donationstore.service;

import net.donationstore.commands.CommandManager;
import net.donationstore.commands.CommandService;
import net.donationstore.commands.QueueRunner;
import net.donationstore.config.ConfigFile;
import net.donationstore.config.PluginConfig;
import net.donationstore.enums.CommandType;
import net.donationstore.exception.ClientException;
import net.donationstore.http.HttpService;
import net.donationstore.http.WebstoreConnection;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.logging.Level;

/**
 * Owns the settings, the connections to the webstore and the one scheduled poll of the purchase queue.
 * Each poll schedules the next one, so there is never more than one waiting.
 */
public class PollingService {

    /** The API has no version number of its own. These are the Donation Store releases whose API the plugin uses. */
    static final String PROTOCOL_VERSION = "2.5 and 2.6";

    // Gives the server time to finish starting
    private static final int START_DELAY = 20;
    private static final int CHANGED_DELAY = 1;
    private static final int MAX_BACKOFF = 900;

    public interface Scheduler {
        /**
         * Runs the task once, off the main thread.
         *
         * @return cancels the task when it has not started yet
         */
        Runnable schedule(Runnable task, int delaySeconds);
    }

    private final HttpService httpService = new HttpService();
    private final ConfigFile configFile;
    private final Scheduler scheduler;
    // One for every webstore, because it keeps the state of the commands in one file
    private final QueueRunner queueRunner;
    private final BiConsumer<Level, String> log;

    // Held during a poll, so that a poll with new settings waits for one with the old settings
    private final ReentrantLock polling = new ReentrantLock();

    // The settings of the last poll. They can be older than the current ones.
    private volatile PluginConfig polledConfig = PluginConfig.DEFAULT;

    // Guarded by this. It is never held while the webstore is called or while a command runs.
    private PluginConfig config = PluginConfig.DEFAULT;
    private Runnable cancelScheduledPoll;
    private int generation;
    private boolean closed;
    private int failures;
    private Instant lastPoll;
    private Instant nextPoll;
    private String problem;

    /**
     * @param queueRunner creates the runner with the log it must use. That log never shows the secret key.
     */
    public PollingService(ConfigFile configFile, Scheduler scheduler,
                          Function<BiConsumer<Level, String>, QueueRunner> queueRunner, BiConsumer<Level, String> log) {
        this.configFile = configFile;
        this.scheduler = scheduler;
        this.log = log;
        this.queueRunner = queueRunner.apply((level, message) -> log.accept(level, polledConfig.redact(message)));
    }

    /**
     * Creates the /ds commands, which use and change the settings of this service. Close this service first.
     *
     * @param replies runs a task where senders may be messaged
     */
    public CommandService createCommandService(Executor replies) {
        CommandService.Platform platform = new CommandService.Platform() {
            @Override
            public void run(Runnable task) {
                replies.execute(task);
            }

            @Override
            public WebstoreConnection getConnection() {
                return getConfig().getConnection();
            }

            @Override
            public void saveConnection(WebstoreConnection connection) {
                PollingService.this.saveConnection(connection);
            }

            @Override
            public void log(String message) {
                warn(message);
            }
        };
        return new CommandService(platform, httpService,
                new SettingsCommand("status", "Shows the connection to your webstore", CommandType.ANY, this::status),
                new SettingsCommand("reload", "Reads the configuration file again", CommandType.ANY, this::reload),
                new SettingsCommand("reset", "Removes the connection to your webstore", CommandType.CONSOLE, this::reset));
    }

    public synchronized void start() {
        try {
            apply(configFile.load().validated(), START_DELAY);
        } catch (ClientException exception) {
            problem = exception.getMessage();
            warn(problem);
            warn("Purchases are not processed until this is corrected. Then use /ds reload");
        }
    }

    /** Reads the file again. The current settings stay in use when it is not valid. */
    public synchronized List<String> reload() {
        apply(configFile.load().validated(), CHANGED_DELAY);
        return messages("The configuration is reloaded.");
    }

    private synchronized void saveConnection(WebstoreConnection connection) {
        PluginConfig connected = configFile.load().withConnection(connection.getSecretKey(), connection.getApiLocation());
        configFile.save(connected);
        apply(connected, CHANGED_DELAY);
    }

    public synchronized List<String> reset() {
        PluginConfig disconnected = configFile.load().withoutConnection();
        configFile.save(disconnected);
        apply(disconnected, CHANGED_DELAY);
        return messages("The secret key and the webstore API location are removed.");
    }

    /**
     * Stops polling, and cancels requests which only read from the webstore. The service can not be started again.
     *
     * @param waitSeconds how long to wait for a running poll, so that it can still tell the webstore which commands it
     *                    has run. Use 0 on the main thread of a server, because the poll may be waiting for that thread.
     */
    public void close(int waitSeconds) {
        synchronized (this) {
            closed = true;
            cancel();
        }
        httpService.close();
        try {
            if (polling.tryLock(waitSeconds, TimeUnit.SECONDS)) {
                polling.unlock();
            } else if (waitSeconds > 0) {
                warn("The purchase queue is still being processed. A command which is still running will need your attention after the restart.");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    public synchronized PluginConfig getConfig() {
        return config;
    }

    public synchronized List<String> status() {
        List<String> status = new ArrayList<>();
        status.add("API protocol version: " + PROTOCOL_VERSION);

        if (!config.isConnected()) {
            status.add("Webstore: not connected");
            status.add(problem == null ? "Use /ds connect from the server console." : "Problem: " + problem);
            return status;
        }

        Instant now = Instant.now();
        status.add("Webstore: " + URI.create(config.getWebstoreApiLocation()).getHost() + (config.isInsecure() ? " (not encrypted)" : ""));
        if (lastPoll == null) {
            status.add("Last poll: none yet with these settings");
        } else {
            status.add(String.format("Last poll: %s, %d seconds ago, %s", lastPoll.truncatedTo(ChronoUnit.SECONDS),
                    Duration.between(lastPoll, now).getSeconds(), problem == null ? "succeeded" : "failed"));
        }
        status.add(nextPoll == null ? "Next poll: one is running now"
                : String.format("Next poll: in %d seconds", Math.max(0, Duration.between(now, nextPoll).getSeconds())));
        if (problem != null) {
            status.add(String.format("Problem: %s (failed polls in a row: %d)", problem, failures));
        }
        if (lastPoll != null) {
            status.add("Commands which were run but not yet confirmed to the webstore: " + queueRunner.getUnacknowledgedCount());
        }
        return status;
    }

    private void apply(PluginConfig newConfig, int delay) {
        config = newConfig;
        lastPoll = null;
        failures = 0;
        problem = null;

        if (!config.isConnected()) {
            cancel();
            warn("You must connect the plugin to your webstore before it can start executing purchased packages.");
            warn("Use /ds connect");
            return;
        }
        if (config.isInsecure()) {
            warn("WARNING: the webstore API location does not use HTTPS. The secret key is sent without encryption. Use this for development only.");
        }
        schedule(delay);
    }

    private void schedule(int delay) {
        cancel();
        if (!closed) {
            int scheduled = generation;
            nextPoll = Instant.now().plusSeconds(delay);
            cancelScheduledPoll = scheduler.schedule(() -> poll(scheduled), delay);
        }
    }

    private void cancel() {
        // Also stops a poll which has just started, and stops a busy one from scheduling the next
        generation++;
        nextPoll = null;
        if (cancelScheduledPoll != null) {
            cancelScheduledPoll.run();
            cancelScheduledPoll = null;
        }
    }

    private void poll(int scheduled) {
        polling.lock();
        try {
            synchronized (this) {
                if (scheduled != generation) {
                    return;
                }
                // Some platforms interrupt a running task when it is cancelled, which could lose the confirmation
                cancelScheduledPoll = null;
                nextPoll = null;
                polledConfig = config;
            }

            String failure = "the poll stopped unexpectedly";
            try {
                queueRunner.run(new CommandManager(polledConfig.getSecretKey(), polledConfig.getWebstoreApiLocation(), httpService));
                failure = null;
            } catch (Exception exception) {
                failure = polledConfig.describe(exception);
            } finally {
                finish(scheduled, failure);
            }
        } finally {
            polling.unlock();
        }
    }

    private synchronized void finish(int scheduled, String failure) {
        if (scheduled != generation) {
            return;
        }
        lastPoll = Instant.now();
        problem = failure;
        failures = failure == null ? 0 : failures + 1;
        schedule(nextDelay(config.getQueueDelay(), failures));
    }

    /** Doubles the delay after each failure, up to 15 minutes. */
    static int nextDelay(int queueDelay, int failures) {
        long backoff = (long) queueDelay << Math.min(failures, 10);
        return (int) Math.max(queueDelay, Math.min(MAX_BACKOFF, backoff));
    }

    private void warn(String message) {
        log.accept(Level.WARNING, message);
    }

    private static List<String> messages(String message) {
        List<String> messages = new ArrayList<>();
        messages.add(message);
        return messages;
    }
}
