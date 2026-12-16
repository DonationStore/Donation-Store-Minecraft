package net.donationstore.sponge.queue;

import net.donationstore.commands.CommandManager;
import net.donationstore.commands.QueueRunner;
import net.donationstore.models.Command;
import net.donationstore.sponge.config.FileConfiguration;
import net.donationstore.sponge.logging.Log;
import org.spongepowered.api.Sponge;
import org.spongepowered.api.command.exception.CommandException;
import org.spongepowered.api.entity.living.player.server.ServerPlayer;
import org.spongepowered.api.scheduler.Task;
import org.spongepowered.plugin.PluginContainer;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

public class QueueTask {

    public void run(FileConfiguration configuration, PluginContainer pluginContainer) {
        QueueRunner queueRunner = new QueueRunner(
                task -> Sponge.server().scheduler().executor(pluginContainer).submit(task).get(),
                this::execute,
                Log::toConsole);

        Sponge.asyncScheduler().submit(Task.builder().plugin(pluginContainer).execute(() -> {
            if (configuration.getString("secret-key") == null || configuration.getString("webstore-api-location") == null) {
                Log.toConsole("You must connect the plugin to your webstore before it can start executing purchased packages.");
                Log.toConsole("Use /ds connect");
            } else {
                queueRunner.run(new CommandManager(configuration.getString("secret-key"), configuration.getString("webstore-api-location")));
            }
        }).delay(20, TimeUnit.SECONDS).interval(configuration.getInt("queue-delay"), TimeUnit.SECONDS).build());
    }

    private boolean execute(Command command, boolean offlineMode) {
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

    private Optional<ServerPlayer> getPlayer(Command command, boolean offlineMode) {
        return offlineMode ? Sponge.server().player(command.username) : Sponge.server().player(UUID.fromString(command.uuid));
    }
}
