package net.donationstore.commands;

import net.donationstore.enums.CommandType;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

public class HelpCommand extends Command {

    private final Function<CommandSource, List<Command>> availableCommands;

    public HelpCommand(Function<CommandSource, List<Command>> availableCommands) {
        super("help", "Runs the help command", "donationstore.help", CommandType.ANY);
        this.availableCommands = availableCommands;
    }

    @Override
    public boolean usesWebstore() {
        return false;
    }

    @Override
    public Call prepare(CommandSource source, List<String> arguments) {
        return client -> {
            List<String> messages = new ArrayList<>();
            messages.add("Help: ");
            for (Command command : availableCommands.apply(source)) {
                messages.add(String.format("%s : %s", command.getUsage(), command.getDescription()));
            }
            return messages;
        };
    }
}
