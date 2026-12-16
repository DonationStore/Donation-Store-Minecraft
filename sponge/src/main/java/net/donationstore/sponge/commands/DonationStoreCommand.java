package net.donationstore.sponge.commands;

import net.donationstore.commands.CommandFactory;
import net.donationstore.sponge.config.FileConfiguration;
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
import java.util.List;
import java.util.Optional;

public class DonationStoreCommand implements Command.Raw {

    private CommandFactory commandFactory;
    private FileConfiguration fileConfiguration;

    public DonationStoreCommand(FileConfiguration configuration) {
        this.fileConfiguration = configuration;
        this.commandFactory = new CommandFactory();
    }

    @Override
    public CommandResult process(CommandCause cause, ArgumentReader.Mutable arguments) {
        Optional<ServerPlayer> player = cause.first(ServerPlayer.class);
        Audience source = player.isPresent() ? player.get() : cause.audience();

        String input = arguments.remaining().trim();
        String[] args = input.isEmpty() ? new String[]{} : input.split(" +");

        if(args.length < 1) {
            Log.send(source, "Webstore and Helpdesk for Game Servers");
            Log.send(source, "Sponge Plugin - Version 2.3");
            Log.send(source, "https://donationstore.net");
            Log.send(source, "Type /ds help for command information");
        } else {
            if (fileConfiguration.getString("secret-key") == null || fileConfiguration.getString("webstore-api-location") == null) {
                if (args[0].equals("connect")) {
                    if (player.isPresent()) {
                        Log.send(source, "For security reasons, that command can only be executed from the console.");
                    } else {
                        try {
                            Log.displayLogs(source, commandFactory.getCommand(args).runCommand());

                            fileConfiguration.set("secret-key", args[1]);
                            fileConfiguration.set("webstore-api-location", args[2]);

                            fileConfiguration.save();
                        } catch(Exception exception) {
                            Log.send(source, exception.getMessage());
                        }
                    }
                } else {
                    Log.send(source, "Cannot run commands as this plugin has not yet been setup.");
                }
            } else {
                try {
                    List<String> listOfArgs = new ArrayList<>();

                    listOfArgs.add(args[0]);
                    listOfArgs.add(fileConfiguration.getString("secret-key"));
                    listOfArgs.add(fileConfiguration.getString("webstore-api-location"));

                    Collections.addAll(listOfArgs, Arrays.copyOfRange(args, 1, args.length));

                    if (player.isPresent()) {
                        listOfArgs.add(player.get().uniqueId().toString());

                        if (cause.hasPermission(commandFactory.getCommand(listOfArgs.toArray(new String[0])).getPermission())) {
                            Log.displayLogs(source, commandFactory.getCommand(listOfArgs.toArray(new String[0])).runCommand());
                        } else {
                            Log.send(source, "You don't have permission to execute that command.");
                        }
                    } else {
                        Log.displayLogs(source, commandFactory.getCommand(listOfArgs.toArray(new String[0])).runCommand());
                    }
                } catch(Exception exception) {
                    Log.send(source, exception.getMessage());
                }
            }
        }
        return CommandResult.success();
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
