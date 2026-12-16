package net.donationstore.commands;

import net.donationstore.enums.WebstoreMode;
import net.donationstore.exception.RejectedCommandException;
import net.donationstore.models.Command;
import net.donationstore.models.PurchasedCommand;
import net.donationstore.models.request.UpdateCommandExecutedRequest;
import net.donationstore.models.response.PaymentsResponse;
import net.donationstore.models.response.QueueResponse;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

/**
 * Fetches purchased commands, runs them, and then tells the webstore which ones were run.
 */
public class QueueRunner {

    public interface CommandThread {
        /**
         * Runs the task on the thread where players and commands may be used, and returns once it has finished.
         *
         * @throws Exception when the task was not run, because the server is stopping
         */
        void run(Runnable task) throws Exception;
    }

    public interface CommandExecutor {
        /**
         * Runs a command on the server and returns once it has finished. Called on the command thread.
         *
         * @param offlineMode true when the webstore identifies players by username instead of UUID
         * @return false when the command was not run and has to be tried again on the next poll, because its
         *         player has to be online or because the command does not exist (yet)
         * @throws Exception when the command was not run. A command which started and then failed must
         *                   return true, or it would be run again on the next poll.
         */
        boolean execute(PurchasedCommand command, boolean offlineMode) throws Exception;
    }

    private final CommandThread commandThread;
    private final CommandExecutor commandExecutor;
    private final Consumer<String> log;
    private final ReentrantLock running = new ReentrantLock();

    // Commands which were run, but which the webstore does not know about yet. They must not run again.
    private final Set<Integer> unacknowledged = new LinkedHashSet<>();

    // What was wrong with the queue on the last poll. Commands which are not valid stay in the webstore queue, are
    // checked again on every poll, and are logged again only when the problem changes.
    private Set<String> rejections = new LinkedHashSet<>();

    public QueueRunner(CommandThread commandThread, CommandExecutor commandExecutor, Consumer<String> log) {
        this.commandThread = commandThread;
        this.commandExecutor = commandExecutor;
        this.log = log;
    }

    public void run(CommandManager commandManager) {
        // A poll which is slower than the queue delay would fetch the same commands again
        if (!running.tryLock()) {
            return;
        }

        try {
            QueueResponse queueResponse = commandManager.getCommands();

            // One visit to the command thread for all commands. When the server stops, either none of them were
            // run, or all of them were and only the request below is left to do.
            commandThread.run(() -> execute(queueResponse));

            commandManager.updateCommandsToExecuted(
                    new UpdateCommandExecutedRequest().setCommands(new ArrayList<>(unacknowledged)));
            unacknowledged.clear();
        } catch (Exception exception) {
            log.accept(String.format("Could not process the purchase queue: %s", describe(exception)));
        } finally {
            running.unlock();
        }
    }

    private void execute(QueueResponse queueResponse) {
        Set<String> found = new LinkedHashSet<>();

        if (queueResponse == null || queueResponse.payments == null) {
            found.add("The purchase queue has no list of payments");
        } else {
            WebstoreMode mode = WebstoreMode.fromType(
                    queueResponse.webstore == null ? null : queueResponse.webstore.webstoreType);

            for (PaymentsResponse payment : queueResponse.payments) {
                if (payment == null || payment.commands == null) {
                    found.add("A payment in the purchase queue is malformed. Its commands were not run");
                } else {
                    payment.commands.forEach(command -> execute(mode, payment, command, found));
                }
            }
        }

        found.stream().filter(rejection -> !rejections.contains(rejection)).forEach(log);
        rejections = found;
    }

    private void execute(WebstoreMode mode, PaymentsResponse payment, Command command, Set<String> found) {
        if (command == null) {
            found.add("A command in the purchase queue is malformed. It was not run");
            return;
        }
        if (unacknowledged.contains(command.id)) {
            return;
        }

        try {
            PurchasedCommand purchasedCommand = PurchasedCommand.from(mode, payment, command);
            if (commandExecutor.execute(purchasedCommand, mode == WebstoreMode.OFFLINE)) {
                unacknowledged.add(command.id);
            }
        } catch (RejectedCommandException exception) {
            found.add(String.format("Purchased command %d was not run, because %s. It stays in the webstore queue until that is fixed",
                    command.id, exception.getMessage()));
        } catch (Exception exception) {
            log.accept(String.format("Could not run purchased command %d: %s", command.id, describe(exception)));
        }
    }

    private static String describe(Exception exception) {
        return exception.getCause() == null ? exception.toString() : exception + " caused by " + exception.getCause();
    }
}
