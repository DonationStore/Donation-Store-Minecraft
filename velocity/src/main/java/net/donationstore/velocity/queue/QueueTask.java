package net.donationstore.velocity.queue;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.scheduler.ScheduledTask;
import net.donationstore.commands.CommandManager;
import net.donationstore.commands.QueueRunner;
import net.donationstore.models.PurchasedCommand;
import net.donationstore.velocity.config.FileConfiguration;
import org.slf4j.Logger;

import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

public class QueueTask {

    private static final int STOP_TIMEOUT_SECONDS = 10;

    private final ProxyServer server;
    private final Logger logger;
    private final QueueRunner queueRunner;
    private final ReentrantLock polling = new ReentrantLock();

    private ScheduledTask task;

    public QueueTask(ProxyServer server, Logger logger) {
        this.server = server;
        this.logger = logger;
        // A proxy has no main thread
        this.queueRunner = new QueueRunner(Runnable::run, this::execute, logger::warn);
    }

    public void start(FileConfiguration configuration, Object plugin) {
        task = server.getScheduler().buildTask(plugin, () -> poll(configuration))
                .delay(20, TimeUnit.SECONDS).repeat(configuration.getInt("queue-delay"), TimeUnit.SECONDS).schedule();
    }

    /**
     * Waits for a running poll before the task is cancelled. Cancelling interrupts the poll, and a purchased
     * command which was run but not acknowledged would run again after a restart.
     */
    public void stop() {
        if (task == null) {
            return;
        }

        try {
            // Never unlocked, so that no poll can start anymore
            if (!polling.tryLock(STOP_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                logger.warn("The purchase queue is still being processed. Purchased commands may run again after a restart.");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
        task.cancel();
    }

    private void poll(FileConfiguration configuration) {
        if (!polling.tryLock()) {
            return;
        }

        try {
            String secretKey = configuration.getString("secret-key");
            String webstoreAPILocation = configuration.getString("webstore-api-location");

            if (secretKey == null || webstoreAPILocation == null) {
                logger.warn("You must connect the plugin to your webstore before it can start executing purchased packages.");
                logger.warn("Use /ds connect");
            } else {
                queueRunner.run(new CommandManager(secretKey, webstoreAPILocation));
            }
        } finally {
            polling.unlock();
        }
    }

    private boolean execute(PurchasedCommand command, boolean offlineMode) {
        if (command.requireOnline && !getPlayer(command, offlineMode).isPresent()) {
            return false;
        }

        try {
            if (!server.getCommandManager().executeAsync(server.getConsoleCommandSource(), command.command).join()) {
                logger.warn("Purchased command {} '{}' does not exist on this server. It will be tried again.", command.id, command.command);
                return false;
            }
        } catch (CompletionException exception) {
            if (exception.getCause() instanceof RejectedExecutionException) {
                // The proxy is stopping, and did not start the command
                throw exception;
            }
            logger.error("Purchased command {} '{}' failed", command.id, command.command, exception.getCause());
        }
        return true;
    }

    private Optional<Player> getPlayer(PurchasedCommand command, boolean offlineMode) {
        return offlineMode ? server.getPlayer(command.username) : server.getPlayer(command.uuid);
    }
}
