package net.donationstore.sponge.queue;

import net.donationstore.commands.CommandManager;
import net.donationstore.commands.QueueRunner;
import net.donationstore.models.PurchasedCommand;
import net.donationstore.sponge.config.FileConfiguration;
import net.donationstore.sponge.config.FileConfiguration.Connection;
import net.donationstore.sponge.logging.Log;
import org.spongepowered.api.Sponge;
import org.spongepowered.api.command.exception.CommandException;
import org.spongepowered.api.entity.living.player.server.ServerPlayer;
import org.spongepowered.api.scheduler.ScheduledTask;
import org.spongepowered.api.scheduler.Task;
import org.spongepowered.plugin.PluginContainer;

import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

public class QueueTask {

    private final FileConfiguration configuration;
    private final PluginContainer pluginContainer;
    private final QueueRunner queueRunner;

    private ScheduledTask scheduledTask;
    private Future<?> serverThreadWork;
    private boolean stopped;

    public QueueTask(FileConfiguration configuration, PluginContainer pluginContainer) {
        this.configuration = configuration;
        this.pluginContainer = pluginContainer;
        this.queueRunner = new QueueRunner(this::runOnServerThread, this::execute, Log::toConsole);
    }

    public synchronized void start() {
        scheduledTask = Sponge.asyncScheduler().submit(Task.builder().plugin(pluginContainer).execute(this::poll)
                .delay(20, TimeUnit.SECONDS).interval(configuration.getInt("queue-delay"), TimeUnit.SECONDS).build());
    }

    /**
     * Must be called on the server thread. A poll which is waiting for that thread gives up without running its
     * commands, so they stay in the queue. A poll which already ran them can still tell the webstore.
     */
    public synchronized void stop() {
        stopped = true;
        scheduledTask.cancel();
        if (serverThreadWork != null) {
            serverThreadWork.cancel(false);
        }
    }

    private void poll() {
        Optional<Connection> connection = configuration.getConnection();
        if (connection.isPresent()) {
            queueRunner.run(new CommandManager(connection.get().secretKey(), connection.get().webstoreApiLocation()));
        } else {
            Log.toConsole("You must connect the plugin to your webstore before it can start executing purchased packages.");
            Log.toConsole("Use /ds connect");
        }
    }

    private void runOnServerThread(Runnable task) throws Exception {
        Future<?> work;
        synchronized (this) {
            if (stopped) {
                throw new CancellationException("The server is stopping");
            }
            work = Sponge.server().scheduler().executor(pluginContainer).submit(task);
            serverThreadWork = work;
        }
        work.get();
    }

    private boolean execute(PurchasedCommand command, boolean offlineMode) {
        if (command.requireOnline && !getPlayer(command, offlineMode).isPresent()) {
            return false;
        }

        if (!Sponge.server().commandManager().commandMapping(command.command.split(" ")[0]).isPresent()) {
            Log.toConsole(String.format("Purchased command '%s' does not exist on this server. It will be tried again.", command.command));
            return false;
        }

        try {
            Sponge.server().commandManager().process(Sponge.systemSubject(), command.command);
        } catch (CommandException exception) {
            Log.toConsole(String.format("Purchased command '%s' failed: %s", command.command, exception.getMessage()));
        }
        return true;
    }

    private Optional<ServerPlayer> getPlayer(PurchasedCommand command, boolean offlineMode) {
        return offlineMode ? Sponge.server().player(command.username) : Sponge.server().player(command.uuid);
    }
}
