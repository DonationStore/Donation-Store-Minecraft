package net.donationstore.velocity.queue;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.scheduler.ScheduledTask;
import net.donationstore.commands.CommandManager;
import net.donationstore.commands.CommandService;
import net.donationstore.commands.QueueRunner;
import net.donationstore.http.HttpService;
import net.donationstore.http.WebstoreConnection;
import net.donationstore.models.PurchasedCommand;
import net.donationstore.velocity.config.FileConfiguration;
import org.slf4j.Logger;

import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.logging.Level;

public class QueueTask {

    private static final int STOP_TIMEOUT_SECONDS = 10;

    private final ProxyServer server;
    private final Logger logger;
    private final HttpService httpService;
    private final QueueRunner queueRunner;
    private final ReentrantLock polling = new ReentrantLock();

    private ScheduledTask task;

    public QueueTask(ProxyServer server, Logger logger, Path dataDirectory, HttpService httpService) {
        this.server = server;
        this.logger = logger;
        this.httpService = httpService;
        // A proxy has no main thread
        this.queueRunner = new QueueRunner(Runnable::run,
                (command, offlineMode) -> getPlayer(command, offlineMode).isPresent(),
                this::dispatch,
                dataDirectory,
                this::log);
    }

    public void start(FileConfiguration configuration, CommandService.Platform platform, Object plugin) {
        task = server.getScheduler().buildTask(plugin, () -> poll(platform))
                .delay(20, TimeUnit.SECONDS).repeat(configuration.getInt("queue-delay"), TimeUnit.SECONDS).schedule();
    }

    /**
     * Waits for a running poll before the task is cancelled. Cancelling interrupts the poll, and it would
     * not be known after a restart if the purchased command which was running has finished.
     */
    public void stop() {
        if (task == null) {
            return;
        }

        try {
            // Never unlocked, so that no poll can start anymore
            if (!polling.tryLock(STOP_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                logger.warn("The purchase queue is still being processed. A command which is still running will need your attention after the restart.");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
        task.cancel();
    }

    private void poll(CommandService.Platform platform) {
        if (!polling.tryLock()) {
            return;
        }

        try {
            WebstoreConnection connection = platform.getConnection();

            if (connection == null) {
                logger.warn("You must connect the plugin to your webstore before it can start executing purchased packages.");
                logger.warn("Use /ds connect");
            } else {
                queueRunner.run(new CommandManager(connection.getSecretKey(), connection.getApiLocation(), httpService));
            }
        } finally {
            polling.unlock();
        }
    }

    private boolean dispatch(PurchasedCommand command) {
        try {
            return server.getCommandManager().executeAsync(server.getConsoleCommandSource(), command.command).join();
        } catch (CompletionException exception) {
            if (exception.getCause() instanceof RejectedExecutionException) {
                // The proxy is stopping, and did not start the command
                return false;
            }
            throw exception;
        }
    }

    private void log(Level level, String log) {
        if (level == Level.INFO) {
            logger.info(log);
        } else {
            logger.warn(log);
        }
    }

    private Optional<Player> getPlayer(PurchasedCommand command, boolean offlineMode) {
        return offlineMode ? server.getPlayer(command.username) : server.getPlayer(command.uuid);
    }
}
