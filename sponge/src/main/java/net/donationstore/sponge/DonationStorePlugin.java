package net.donationstore.sponge;

import com.google.inject.Inject;
import net.donationstore.logging.Logging;
import net.donationstore.sponge.commands.DonationStoreCommand;
import net.donationstore.sponge.config.FileConfiguration;
import net.donationstore.sponge.logging.Log;
import net.donationstore.sponge.queue.QueueTask;
import org.spongepowered.api.Server;
import org.spongepowered.api.Sponge;
import org.spongepowered.api.command.Command;
import org.spongepowered.api.config.ConfigDir;
import org.spongepowered.api.event.Listener;
import org.spongepowered.api.event.lifecycle.RegisterCommandEvent;
import org.spongepowered.api.event.lifecycle.StartedEngineEvent;
import org.spongepowered.api.event.lifecycle.StoppingEngineEvent;
import org.spongepowered.plugin.PluginContainer;
import org.spongepowered.plugin.builtin.jvm.Plugin;

import java.nio.file.Path;

// The name, version and description are in META-INF/sponge_plugins.json
@Plugin("donationstore")
public class DonationStorePlugin {

    private final PluginContainer pluginContainer;

    private final Path configurationDir;

    private final FileConfiguration fileConfiguration;
    private final String version;
    private QueueTask queueTask;

    @Inject
    public DonationStorePlugin(PluginContainer pluginContainer, @ConfigDir(sharedRoot = false) Path configurationDir) {
        this.pluginContainer = pluginContainer;
        this.configurationDir = configurationDir;
        this.fileConfiguration = new FileConfiguration(configurationDir);
        this.version = pluginContainer.metadata().version().toString();

        if (fileConfiguration.getInt("queue-delay") < 1) {
            fileConfiguration.set("queue-delay", 180);
            fileConfiguration.save();
        }
    }

    @Listener
    public void onRegisterCommands(RegisterCommandEvent<Command.Raw> event) {
        event.register(pluginContainer, new DonationStoreCommand(fileConfiguration, version,
                task -> Sponge.asyncScheduler().executor(pluginContainer).execute(task),
                task -> Sponge.server().scheduler().executor(pluginContainer).execute(task)), "ds");
    }

    @Listener
    public void onServerStart(StartedEngineEvent<Server> event) {
        Log.toConsole(String.format(Logging.enableLog(), version, "Sponge"));

        queueTask = new QueueTask(fileConfiguration, pluginContainer, configurationDir);
        queueTask.start();
    }

    @Listener
    public void onServerStop(StoppingEngineEvent<Server> event) {
        Log.toConsole("Stopping plugin, bye bye!");
        // Missing when the server fails to start
        if (queueTask != null) {
            queueTask.stop();
        }
    }

}
