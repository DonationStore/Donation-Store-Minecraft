package net.donationstore.sponge.commands;

import net.donationstore.commands.CommandService;
import net.kyori.adventure.text.Component;
import org.spongepowered.api.command.Command;
import org.spongepowered.api.command.CommandCause;
import org.spongepowered.api.command.CommandCompletion;
import org.spongepowered.api.command.CommandResult;
import org.spongepowered.api.command.parameter.ArgumentReader;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

public class DonationStoreCommand implements Command.Raw {

    private final CommandService commandService;
    private final String version;

    public DonationStoreCommand(CommandService commandService, String version) {
        this.commandService = commandService;
        this.version = version;
    }

    @Override
    public CommandResult process(CommandCause cause, ArgumentReader.Mutable arguments) {
        SpongeCommandSource source = new SpongeCommandSource(cause);

        String input = arguments.remaining().trim();
        if (input.isEmpty()) {
            source.sendMessage("Webstore and Helpdesk for Game Servers");
            source.sendMessage(String.format("Sponge Plugin - Version %s", version));
            source.sendMessage("https://donationstore.net");
            source.sendMessage("Type /ds help for command information");
        } else {
            commandService.execute(source, input.split(" +"));
        }
        return CommandResult.success();
    }

    @Override
    public List<CommandCompletion> complete(CommandCause cause, ArgumentReader.Mutable arguments) {
        // The limit keeps the empty argument after a trailing space
        return commandService.complete(new SpongeCommandSource(cause), arguments.remaining().split(" +", -1)).stream()
                .map(CommandCompletion::of).collect(Collectors.toList());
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
