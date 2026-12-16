package net.donationstore.sponge.queue;

import net.donationstore.commands.CommandManager;
import net.donationstore.commands.QueueRunner;
import net.donationstore.http.HttpService;
import net.donationstore.models.PurchasedCommand;
import net.donationstore.sponge.config.FileConfiguration;
import net.donationstore.sponge.config.FileConfiguration.Connection;
import net.donationstore.sponge.logging.Log;
import net.kyori.adventure.text.Component;
import org.spongepowered.api.Sponge;
import org.spongepowered.api.command.CommandResult;
import org.spongepowered.api.command.exception.CommandException;
import org.spongepowered.api.entity.living.player.server.ServerPlayer;
import org.spongepowered.api.scheduler.ScheduledTask;
import org.spongepowered.api.scheduler.Task;
import org.spongepowered.plugin.PluginContainer;

import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

public class QueueTask {

    private final FileConfiguration configuration;
    private final PluginContainer pluginContainer;
    private final HttpService httpService;
    private final QueueRunner queueRunner;

    private ScheduledTask scheduledTask;
    private Future<?> serverThreadWork;
    private boolean stopped;

    public QueueTask(FileConfiguration configuration, PluginContainer pluginContainer, Path configurationDir, HttpService httpService) {
        this.configuration = configuration;
        this.pluginContainer = pluginContainer;
        this.httpService = httpService;
        this.queueRunner = new QueueRunner(this::runOnServerThread,
                (command, offlineMode) -> getPlayer(command, offlineMode).isPresent(),
                this::dispatch,
                configurationDir,
                (level, log) -> Log.toConsole(log));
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
            queueRunner.run(new CommandManager(connection.get().secretKey(), connection.get().webstoreApiLocation(), httpService));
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

    private boolean dispatch(PurchasedCommand command) throws CommandException {
        if (!Sponge.server().commandManager().commandMapping(command.command.split(" ")[0]).isPresent()) {
            return false;
        }

        CommandResult result = Sponge.server().commandManager().process(Sponge.systemSubject(), command.command);
        if (!result.isSuccess()) {
            throw new CommandException(result.errorMessage().orElse(Component.text("The command reported a failure")));
        }
        return true;
    }

    private Optional<ServerPlayer> getPlayer(PurchasedCommand command, boolean offlineMode) {
        return offlineMode ? Sponge.server().player(command.username) : Sponge.server().player(command.uuid);
    }
}
