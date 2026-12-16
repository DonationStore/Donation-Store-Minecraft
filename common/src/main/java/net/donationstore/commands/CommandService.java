package net.donationstore.commands;

import net.donationstore.enums.CommandType;
import net.donationstore.exception.InvalidCommandUseException;
import net.donationstore.http.WebstoreConnection;
import net.donationstore.http.WebstoreHTTPClient;
import okhttp3.OkHttpClient;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Runs the /ds subcommands. Everything is checked on the thread of the caller, and API requests are made on a few
 * worker threads. Must be closed when the plugin is disabled.
 */
public class CommandService {

    public interface Platform {
        /**
         * Runs the task where senders may be messaged and the configuration may be changed. Called on a worker thread.
         */
        void run(Runnable task);

        /**
         * Called on the thread of the sender.
         *
         * @return null when the plugin is not connected to a webstore
         */
        WebstoreConnection getConnection();

        /**
         * Called through {@link #run}. Must keep the old connection when this fails.
         */
        void saveConnection(WebstoreConnection connection) throws Exception;

        void log(String message);
    }

    private static final String FAILED = "That did not work. The server log has the details.";

    private static final int THREADS = 4;
    private static final int MAX_WAITING_COMMANDS = 100;
    private static final long MAX_REQUEST_SECONDS = 30;

    private final Platform platform;
    private final List<Command> commands;
    private final ThreadPoolExecutor executor;

    // Not shared with the purchase queue, because closing this service cancels all of its requests
    private final OkHttpClient httpClient = new OkHttpClient.Builder().callTimeout(MAX_REQUEST_SECONDS, TimeUnit.SECONDS).build();

    // Players whose last command is still running. Only players are limited, because the console also runs purchased
    // commands, and those must not be refused.
    private final Set<UUID> busyPlayers = ConcurrentHashMap.newKeySet();

    // Held while a sender is messaged, so that nothing is sent anymore once close() has returned
    private final Object deliveryLock = new Object();
    private volatile boolean closed;

    /**
     * @param platformCommands commands which only exist on this platform
     */
    public CommandService(Platform platform, Command... platformCommands) {
        this.platform = platform;

        List<Command> allCommands = new ArrayList<>(Arrays.asList(
                new ConnectCommand(),
                new GetCurrencyBalancesCommand(),
                new GetCurrencyCodeCommand(),
                new GiveCurrencyCommand(),
                new HelpCommand(this::availableCommands)
        ));
        allCommands.addAll(Arrays.asList(platformCommands));
        commands = Collections.unmodifiableList(allCommands);

        executor = new ThreadPoolExecutor(THREADS, THREADS, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<>(MAX_WAITING_COMMANDS), task -> {
            Thread thread = new Thread(task, "donation-store-command");
            thread.setDaemon(true);
            return thread;
        });
        executor.allowCoreThreadTimeOut(true);
    }

    /**
     * Returns without waiting for the webstore.
     *
     * @param args the subcommand and its arguments
     */
    public void execute(CommandSource source, String[] args) {
        if (closed) {
            return;
        }

        try {
            Command command = findCommand(args[0]);
            checkAllowed(command, source);

            List<String> arguments = Arrays.asList(args).subList(1, args.length);
            if (arguments.size() != command.getParameters().size()) {
                throw invalid(String.format("Invalid usage of command. Usage: %s", command.getUsage()));
            }

            if (command.usesWebstore()) {
                WebstoreConnection current = platform.getConnection();
                WebstoreConnection selected = command.selectConnection(current, arguments);
                if (selected == null) {
                    throw invalid("Cannot run commands as this plugin has not yet been setup.");
                }
                submit(source, command, command.prepare(source, arguments), selected, selected != current);
            } else {
                command.prepare(source, arguments).run(null).forEach(source::sendMessage);
            }
        } catch (InvalidCommandUseException exception) {
            exception.logs.forEach(source::sendMessage);
        } catch (Exception exception) {
            platform.log(String.format("'/ds %s' from %s failed: %s", args[0], source.getName(), exception));
            source.sendMessage(FAILED);
        }
    }

    /**
     * @param args what was typed after /ds so far
     * @return the subcommands which the source may run
     */
    public List<String> complete(CommandSource source, String[] args) {
        if (args.length > 1) {
            return Collections.emptyList();
        }
        String prefix = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        return availableCommands(source).stream().map(Command::getName).filter(name -> name.startsWith(prefix)).collect(Collectors.toList());
    }

    /**
     * Cancels everything that is still running. No sender is messaged after this returns.
     */
    public void close() {
        synchronized (deliveryLock) {
            closed = true;
        }
        executor.shutdownNow();
        httpClient.dispatcher().cancelAll();
        httpClient.connectionPool().evictAll();
    }

    private Command findCommand(String name) {
        return commands.stream().filter(command -> command.getName().equalsIgnoreCase(name)).findFirst()
                .orElseThrow(() -> invalid("That command doesn't exist."));
    }

    private List<Command> availableCommands(CommandSource source) {
        return commands.stream().filter(command -> command.isSenderAllowed(source) && command.isPermitted(source)).collect(Collectors.toList());
    }

    private static void checkAllowed(Command command, CommandSource source) {
        if (!command.isSenderAllowed(source)) {
            throw invalid(command.getCommandType() == CommandType.CONSOLE
                    ? "For security reasons, that command can only be executed from the console."
                    : "That command can only be executed by a player.");
        }
        if (!command.isPermitted(source)) {
            throw invalid("You don't have permission to execute that command.");
        }
    }

    private static InvalidCommandUseException invalid(String message) {
        return new InvalidCommandUseException(Collections.singletonList(message));
    }

    private void submit(CommandSource source, Command command, Command.Call call, WebstoreConnection connection, boolean newConnection) {
        UUID playerId = source.getPlayerId();
        String description = String.format("'/ds %s' from %s", command.getName(), source.getName());

        if (playerId != null && !busyPlayers.add(playerId)) {
            throw invalid("Please wait for your previous command to finish.");
        }

        try {
            executor.execute(() -> {
                Runnable reply;
                try {
                    reply = request(source, description, call, connection, newConnection);
                } finally {
                    release(playerId);
                }
                deliver(reply);
            });
        } catch (RejectedExecutionException exception) {
            release(playerId);
            if (closed) {
                return;
            }
            throw invalid("The webstore is busy. Please try again later.");
        }
    }

    private void release(UUID playerId) {
        if (playerId != null) {
            busyPlayers.remove(playerId);
        }
    }

    /**
     * Makes the API request.
     *
     * @return what is left to do where senders may be messaged
     */
    private Runnable request(CommandSource source, String description, Command.Call call, WebstoreConnection connection, boolean newConnection) {
        List<String> messages;
        try {
            messages = call.run(new WebstoreHTTPClient(httpClient)
                    .setSecretKey(connection.getSecretKey())
                    .setWebstoreAPILocation(connection.getApiLocation()));
        } catch (Exception exception) {
            return () -> reportFailure(source, description, connection, exception);
        }

        return () -> {
            if (newConnection) {
                try {
                    platform.saveConnection(connection);
                } catch (Exception exception) {
                    reportFailure(source, description, connection, exception);
                    return;
                }
            }
            messages.forEach(source::sendMessage);
        };
    }

    private void deliver(Runnable task) {
        try {
            platform.run(() -> {
                synchronized (deliveryLock) {
                    if (!closed) {
                        task.run();
                    }
                }
            });
        } catch (RuntimeException exception) {
            if (!closed) {
                platform.log(String.format("Could not deliver the result of a command: %s", exception));
            }
        }
    }

    private void reportFailure(CommandSource source, String description, WebstoreConnection connection, Exception exception) {
        String details = exception.getCause() == null ? exception.toString() : exception + " caused by " + exception.getCause();
        platform.log(String.format("%s failed: %s", description, details.replace(connection.getSecretKey(), "[secret key]")));
        source.sendMessage(FAILED);
    }
}
