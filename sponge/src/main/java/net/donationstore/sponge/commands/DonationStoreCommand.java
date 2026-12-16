package net.donationstore.sponge.commands;

import net.donationstore.commands.CommandFactory;
import net.donationstore.sponge.config.FileConfiguration;
import net.donationstore.sponge.config.FileConfiguration.Connection;
import net.donationstore.sponge.logging.Log;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import org.spongepowered.api.command.Command;
import org.spongepowered.api.command.CommandCause;
import org.spongepowered.api.command.CommandCompletion;
import org.spongepowered.api.command.CommandResult;
import org.spongepowered.api.command.parameter.ArgumentReader;
import org.spongepowered.api.entity.living.player.server.ServerPlayer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;

public class DonationStoreCommand implements Command.Raw {

    private final FileConfiguration fileConfiguration;
    private final String version;
    private final Executor asyncThread;
    private final Executor serverThread;

    // Senders whose last command is still running. Only used on the server thread.
    private final Set<String> busy = new HashSet<>();

    public DonationStoreCommand(FileConfiguration configuration, String version, Executor asyncThread, Executor serverThread) {
        this.fileConfiguration = configuration;
        this.version = version;
        this.asyncThread = asyncThread;
        this.serverThread = serverThread;
    }

    @Override
    public CommandResult process(CommandCause cause, ArgumentReader.Mutable arguments) {
        Optional<ServerPlayer> player = cause.first(ServerPlayer.class);
        Audience source = player.isPresent() ? player.get() : cause.audience();
        String input = arguments.remaining().trim();
        String[] args = input.isEmpty() ? new String[]{} : input.split(" +");

        if (args.length < 1) {
            Log.send(source, "Webstore and Helpdesk for Game Servers");
            Log.send(source, String.format("Sponge Plugin - Version %s", version));
            Log.send(source, "https://donationstore.net");
            Log.send(source, "Type /ds help for command information");
            return CommandResult.success();
        }

        boolean connect = args[0].equals("connect");
        Optional<Connection> connection = fileConfiguration.getConnection();

        // Players, command blocks and signs have a location. The console and RCON do not.
        if (connect && cause.location().isPresent()) {
            Log.send(source, "For security reasons, that command can only be executed from the console.");
        } else if (!connect && connection.isEmpty()) {
            Log.send(source, "Cannot run commands as this plugin has not yet been setup.");
        } else {
            try {
                List<String> listOfArgs = new ArrayList<>(Arrays.asList(args));
                if (!connect) {
                    listOfArgs.add(1, connection.get().secretKey());
                    listOfArgs.add(2, connection.get().webstoreApiLocation());
                    player.ifPresent(value -> listOfArgs.add(value.uniqueId().toString()));
                }

                // A new factory each time, because its commands keep the arguments and may still be running
                net.donationstore.commands.Command command = new CommandFactory().getCommand(listOfArgs.toArray(new String[0]));
                String sender = player.map(value -> value.uniqueId().toString()).orElse("server");
                if (!cause.hasPermission(command.getPermission())) {
                    Log.send(source, "You don't have permission to execute that command.");
                } else if (!busy.add(sender)) {
                    Log.send(source, "Please wait for your previous command to finish.");
                } else {
                    asyncThread.execute(() -> run(command, source, sender, connect ? args : null));
                }
            } catch (Exception exception) {
                Log.send(source, exception.getMessage());
            }
        }

        return CommandResult.success();
    }

    // Contacts the webstore, so this must not run on the server thread
    private void run(net.donationstore.commands.Command command, Audience source, String sender, String[] connectArgs) {
        List<String> logs;
        try {
            logs = command.runCommand();
            if (connectArgs != null) {
                fileConfiguration.saveConnection(connectArgs[1], connectArgs[2]);
            }
        } catch (Exception exception) {
            logs = Collections.singletonList(exception.getMessage());
        }

        List<String> reply = logs;
        serverThread.execute(() -> {
            busy.remove(sender);
            Log.displayLogs(source, reply);
        });
    }

    @Override
    public List<CommandCompletion> complete(CommandCause cause, ArgumentReader.Mutable arguments) {
        return Collections.emptyList();
    }

    // Anyone may use /ds. Each subcommand checks its own permission.
    @Override
    public boolean canExecute(CommandCause cause) {
        return true;
    }

    @Override
    public Optional<Component> shortDescription(CommandCause cause) {
        return Optional.of(Component.text("Main command for the Donation Store plugin."));
    }

    @Override
    public Optional<Component> extendedDescription(CommandCause cause) {
        return Optional.empty();
    }

    @Override
    public Component usage(CommandCause cause) {
        return Component.text("/ds");
    }
}
