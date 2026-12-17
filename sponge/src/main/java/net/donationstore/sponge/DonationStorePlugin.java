package net.donationstore.sponge;

import com.google.inject.Inject;
import net.donationstore.commands.CommandService;
import net.donationstore.config.ConfigFile;
import net.donationstore.logging.Logging;
import net.donationstore.service.PollingService;
import net.donationstore.sponge.commands.DonationStoreCommand;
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
import org.spongepowered.configurate.ConfigurateException;
import org.spongepowered.configurate.ConfigurationNode;
import org.spongepowered.configurate.hocon.HoconConfigurationLoader;
import org.spongepowered.plugin.PluginContainer;
import org.spongepowered.plugin.builtin.jvm.Plugin;

import java.io.BufferedReader;
import java.io.StringReader;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

// The name, version and description are in META-INF/sponge_plugins.json
@Plugin("donationstore")
public class DonationStorePlugin {

    private final PluginContainer pluginContainer;

    private final Path configurationDir;
    private final String version;

    // A game client can start more than one server, and each gets its own. Missing when the server failed to start.
    private QueueTask queueTask;
    private PollingService pollingService;
    private CommandService commandService;

    @Inject
    public DonationStorePlugin(PluginContainer pluginContainer, @ConfigDir(sharedRoot = false) Path configurationDir) {
        this.pluginContainer = pluginContainer;
        this.configurationDir = configurationDir;
        this.version = pluginContainer.metadata().version().toString();
    }

    private static Map<String, Object> parse(String text) throws ConfigurateException {
        ConfigurationNode hocon = HoconConfigurationLoader.builder()
                .source(() -> new BufferedReader(new StringReader(text))).build().load();
        Map<String, Object> values = new HashMap<>();
        hocon.childrenMap().forEach((key, node) -> values.put(key.toString(), node.raw()));
        return values;
    }

    @Listener
    public void onRegisterCommands(RegisterCommandEvent<Command.Raw> event) {
        // Commands may be registered again while the server runs
        if (commandService == null) {
            ConfigFile configFile = new ConfigFile(configurationDir.resolve("config.conf"), ConfigFile.Format.HOCON,
                    DonationStorePlugin::parse, Log::toConsole);
            queueTask = new QueueTask(pluginContainer, configurationDir);
            pollingService = new PollingService(configFile, queueTask::schedule, queueTask::createRunner,
                    (level, message) -> Log.toConsole(message));
            commandService = pollingService.createCommandService(
                    task -> Sponge.server().scheduler().executor(pluginContainer).execute(task));
        }
        event.register(pluginContainer, new DonationStoreCommand(commandService, version), "ds");
    }

    @Listener
    public void onServerStart(StartedEngineEvent<Server> event) {
        Log.toConsole(String.format(Logging.enableLog(), version, "Sponge"));

        pollingService.start();
    }

    @Listener
    public void onServerStop(StoppingEngineEvent<Server> event) {
        Log.toConsole("Stopping plugin, bye bye!");
        if (commandService != null) {
            pollingService.close(0);
            queueTask.stop();
            commandService.close();
            commandService = null;
        }
    }

}
