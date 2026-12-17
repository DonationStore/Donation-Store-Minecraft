package net.donationstore.velocity.queue;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import net.donationstore.commands.QueueRunner;
import net.donationstore.models.PurchasedCommand;

import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.logging.Level;

public class QueueTask {

    private final Object plugin;
    private final ProxyServer server;
    private final Path dataDirectory;

    public QueueTask(Object plugin, ProxyServer server, Path dataDirectory) {
        this.plugin = plugin;
        this.server = server;
        this.dataDirectory = dataDirectory;
    }

    public QueueRunner createRunner(BiConsumer<Level, String> log) {
        // A proxy has no main thread
        return new QueueRunner(Runnable::run,
                (command, offlineMode) -> getPlayer(command, offlineMode).isPresent(),
                this::dispatch,
                dataDirectory,
                log);
    }

    public Runnable schedule(Runnable task, int delaySeconds) {
        return server.getScheduler().buildTask(plugin, task).delay(delaySeconds, TimeUnit.SECONDS).schedule()::cancel;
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

    private Optional<Player> getPlayer(PurchasedCommand command, boolean offlineMode) {
        return offlineMode ? server.getPlayer(command.username) : server.getPlayer(command.uuid);
    }
}
