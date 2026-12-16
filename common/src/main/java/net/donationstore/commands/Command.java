package net.donationstore.commands;

import net.donationstore.enums.CommandType;
import net.donationstore.http.WebstoreConnection;
import net.donationstore.http.WebstoreHTTPClient;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Describes a /ds subcommand. One instance is shared by every sender, so it holds nothing that belongs to a single
 * use of the command. That is kept in the {@link Call} which {@link #prepare} returns.
 */
public abstract class Command {

    public interface Call {
        /**
         * @param webstoreHTTPClient null when the command does not use the webstore
         * @return the messages for the sender
         */
        List<String> run(WebstoreHTTPClient webstoreHTTPClient) throws Exception;
    }

    private final String name;
    private final String description;
    private final String permission;
    private final CommandType commandType;
    private final List<String> parameters;

    protected Command(String name, String description, String permission, CommandType commandType, String... parameters) {
        this.name = name;
        this.description = description;
        this.permission = permission;
        this.commandType = commandType;
        this.parameters = Collections.unmodifiableList(Arrays.asList(parameters));
    }

    /**
     * Turns the arguments into a call. Must not use the network.
     *
     * @param arguments one argument for each parameter
     * @throws net.donationstore.exception.InvalidCommandUseException when an argument is not valid
     */
    public abstract Call prepare(CommandSource source, List<String> arguments);

    /**
     * Only used when {@link #usesWebstore} is true.
     *
     * @return the connection to run the command with, null when there is none
     */
    public WebstoreConnection selectConnection(WebstoreConnection current, List<String> arguments) {
        return current;
    }

    /**
     * @return false when the command makes no API request. It then runs right away on the thread of the sender, and
     *         also before the plugin is connected to a webstore.
     */
    public boolean usesWebstore() {
        return true;
    }

    public boolean isPermitted(CommandSource source) {
        return source.hasPermission(permission);
    }

    public boolean isSenderAllowed(CommandSource source) {
        switch (commandType) {
            case PLAYER:
                return source.getPlayerId() != null;
            case CONSOLE:
                return source.isConsole();
            default:
                return true;
        }
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public String getPermission() {
        return permission;
    }

    public CommandType getCommandType() {
        return commandType;
    }

    public List<String> getParameters() {
        return parameters;
    }

    public String getUsage() {
        StringBuilder usage = new StringBuilder("/ds ").append(name);
        for (String parameter : parameters) {
            usage.append(" <").append(parameter).append(">");
        }
        return usage.toString();
    }
}
