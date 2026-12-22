package net.donationstore.commands;

import net.donationstore.commands.FulfillmentJournal.Entry;
import net.donationstore.commands.FulfillmentJournal.State;
import net.donationstore.enums.WebstoreMode;
import net.donationstore.exception.RejectedCommandException;
import net.donationstore.models.Command;
import net.donationstore.models.PurchasedCommand;
import net.donationstore.models.WebstoreId;
import net.donationstore.models.request.UpdateCommandExecutedRequest;
import net.donationstore.models.response.PaymentsResponse;
import net.donationstore.models.response.QueueResponse;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BiConsumer;
import java.util.logging.Level;

/**
 * Fetches purchased commands, runs them, and then tells the webstore which ones were run. The README describes what
 * happens to a command when something fails.
 */
public class QueueRunner {

    public static final String JOURNAL_FILE = "purchase-queue.json";

    // The wait starts at a minute and doubles, so the last attempt is about 34 hours after the first
    static final int MAX_ATTEMPTS = 12;

    public interface CommandThread {
        /**
         * Runs the task on the thread where players and commands may be used, and returns once it has finished.
         *
         * @throws Exception when the task was not run, because the server is stopping
         */
        void run(Runnable task) throws Exception;
    }

    public interface PlayerLookup {
        /**
         * Called on the command thread.
         *
         * @param offlineMode true when the webstore identifies players by username instead of UUID
         */
        boolean isOnline(PurchasedCommand command, boolean offlineMode);
    }

    public interface CommandDispatcher {
        /**
         * Runs a command on the server and returns once it has finished. Called on the command thread.
         *
         * @return false when the command did not start, for example because it does not exist (yet). It is tried again.
         * @throws Exception or an Error when the command started and then failed. It is not tried again, because a part of it may
         *                   have been done.
         */
        boolean dispatch(PurchasedCommand command) throws Exception;
    }

    private final CommandThread commandThread;
    private final PlayerLookup playerLookup;
    private final CommandDispatcher commandDispatcher;
    private final FulfillmentJournal journal;
    private final BiConsumer<Level, String> log;
    private final Clock clock;
    private final ReentrantLock running = new ReentrantLock();

    // What was wrong with the queue on the last poll. Commands which are not valid stay in the webstore queue, are
    // checked again on every poll, and are logged again only when the problem changes.
    private Set<String> rejections = new LinkedHashSet<>();

    // Read by /ds status on another thread, which must not use the journal
    private volatile int unacknowledged;

    /**
     * @param dataFolder keeps the state of the pending commands. Use one runner for it, also for another webstore.
     */
    public QueueRunner(CommandThread commandThread, PlayerLookup playerLookup, CommandDispatcher commandDispatcher,
                       Path dataFolder, BiConsumer<Level, String> log) {
        this(commandThread, playerLookup, commandDispatcher, dataFolder, log, Clock.systemUTC());
    }

    QueueRunner(CommandThread commandThread, PlayerLookup playerLookup, CommandDispatcher commandDispatcher,
                Path dataFolder, BiConsumer<Level, String> log, Clock clock) {
        this.commandThread = commandThread;
        this.playerLookup = playerLookup;
        this.commandDispatcher = commandDispatcher;
        this.journal = new FulfillmentJournal(dataFolder.resolve(JOURNAL_FILE));
        this.log = log;
        this.clock = clock;
    }

    /**
     * @throws Exception when the queue could not be processed. It is already logged.
     */
    public void run(CommandManager commandManager) throws Exception {
        // A poll which is slower than the queue delay would fetch the same commands again
        if (!running.tryLock()) {
            return;
        }

        String poll = UUID.randomUUID().toString().substring(0, 8);
        try {
            unacknowledged = succeededCommands().size();
            QueueResponse queueResponse = commandManager.getCommands();
            forgetUnlistedCommands(queueResponse);

            // One visit to the command thread for all commands. When this throws, the commands may still be running, so
            // the journal must not be touched.
            commandThread.run(() -> execute(queueResponse, poll));
            journal.save();

            acknowledge(commandManager, poll);
        } catch (Exception exception) {
            log(Level.WARNING, poll, "Could not process the purchase queue: %s", describe(exception));
            throw exception;
        } finally {
            running.unlock();
        }
    }

    /** How many commands were run, while the webstore has not confirmed that it knows. Known after the first poll. */
    public int getUnacknowledgedCount() {
        return unacknowledged;
    }

    /**
     * The webstore stops listing a command once it knows that the command was run, or when somebody cancels it. When it
     * lists the command again after that, somebody asked to send it again and it has to run again.
     */
    private void forgetUnlistedCommands(QueueResponse queueResponse) throws IOException {
        Map<String, Entry> entries = journal.entries();
        if (queueResponse == null || queueResponse.payments == null) {
            return;
        }

        boolean malformed = false;
        Set<String> listed = new HashSet<>();
        for (PaymentsResponse payment : queueResponse.payments) {
            if (payment == null || payment.commands == null || payment.commands.contains(null)) {
                malformed = true;
            }
            if (payment != null && payment.commands != null) {
                for (Command command : payment.commands) {
                    if (command != null && !WebstoreId.isValid(command.id)) {
                        malformed = true;
                    } else if (command != null) {
                        listed.add(command.id);
                        // Another webstore can use the same command ID
                        entries.computeIfPresent(command.id, (id, entry) -> isSamePayment(entry, payment) ? entry : null);
                    }
                }
            }
        }
        // The malformed part may be about a command which ran
        if (!malformed) {
            entries.keySet().retainAll(listed);
        }
    }

    private static boolean isSamePayment(Entry entry, PaymentsResponse payment) {
        return entry.payment == null || payment.meta == null || entry.payment.equals(paymentId(payment));
    }

    private void execute(QueueResponse queueResponse, String poll) {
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
                    payment.commands.forEach(command -> execute(mode, payment, command, found, poll));
                }
            }
        }

        found.stream().filter(rejection -> !rejections.contains(rejection))
                .forEach(rejection -> log(Level.WARNING, poll, "%s", rejection));
        rejections = found;
    }

    private void execute(WebstoreMode mode, PaymentsResponse payment, Command command, Set<String> found, String poll) {
        if (command == null) {
            found.add("A command in the purchase queue is malformed. It was not run");
            return;
        }
        if (!WebstoreId.isValid(command.id)) {
            // The ID itself is not logged, because it can be anything
            found.add("A command in the purchase queue has no valid id. It was not run");
            return;
        }

        try {
            Entry previous = journal.entries().get(command.id);
            if (previous != null && !isDue(previous, command, poll)) {
                return;
            }

            PurchasedCommand purchasedCommand = PurchasedCommand.from(mode, payment, command);
            if (purchasedCommand.requireOnline && !playerLookup.isOnline(purchasedCommand, mode == WebstoreMode.OFFLINE)) {
                return;
            }

            Entry entry = new Entry();
            entry.payment = paymentId(payment);
            entry.attempts = previous == null ? 1 : previous.attempts + 1;
            entry.poll = poll;
            claim(command, entry, previous);
            dispatch(purchasedCommand, entry);
        } catch (RejectedCommandException exception) {
            found.add(String.format("Purchased command %s was not run, because %s. It stays in the webstore queue until that is fixed",
                    command.id, exception.getMessage()));
        } catch (Exception exception) {
            log(Level.WARNING, poll, "Could not run purchased command %s of payment %s: %s", command.id,
                    paymentId(payment), describe(exception));
        }
    }

    private void dispatch(PurchasedCommand command, Entry entry) {
        try {
            if (commandDispatcher.dispatch(command)) {
                entry.state = State.SUCCEEDED;
                log(Level.INFO, entry.poll, "Purchased command %s of payment %s was run (attempt %d)", command.id,
                        entry.payment, entry.attempts);
            } else {
                // Only the name of the command, because its arguments may hold details of the buyer
                retryLater(entry, command, String.format("the server did not accept the command '%s'. Does it exist?",
                        command.command.split(" ", 2)[0]));
            }
        } catch (Throwable throwable) {
            // Also an Error, such as a missing class in the plugin of the command. The command did start.
            entry.state = State.FAILED;
            entry.reported = true;
            log(Level.SEVERE, entry.poll, "Purchased command %s of payment %s failed (attempt %d) and will not be run again: %s",
                    command.id, entry.payment, entry.attempts, describe(throwable));
        }
    }

    private boolean isDue(Entry entry, Command command, String poll) {
        if (entry.state == State.RETRY) {
            return clock.millis() >= entry.retryAt;
        }
        if (entry.state != State.SUCCEEDED && !entry.reported) {
            entry.reported = true;
            log(Level.WARNING, poll, "Purchased command %s of payment %s needs your attention. %s in poll %s. See the README of the plugin.",
                    command.id, entry.payment, entry.state == State.FAILED ? "It failed"
                            : "The server stopped while it was running", entry.poll);
        }
        return false;
    }

    /** Must be on disk before the command runs. Otherwise a crash could run it again. */
    private void claim(Command command, Entry entry, Entry previous) throws IOException {
        entry.state = State.DISPATCHING;
        journal.entries().put(command.id, entry);
        try {
            journal.save();
        } catch (IOException exception) {
            if (previous == null) {
                journal.entries().remove(command.id);
            } else {
                journal.entries().put(command.id, previous);
            }
            throw exception;
        }
    }

    private void retryLater(Entry entry, PurchasedCommand command, String reason) {
        if (entry.attempts >= MAX_ATTEMPTS) {
            entry.state = State.FAILED;
            entry.reported = true;
            log(Level.SEVERE, entry.poll, "Purchased command %s of payment %s could not be run in %d attempts and will not be tried again: %s",
                    command.id, entry.payment, entry.attempts, reason);
            return;
        }
        long minutes = 1L << (entry.attempts - 1);
        entry.state = State.RETRY;
        entry.retryAt = clock.millis() + TimeUnit.MINUTES.toMillis(minutes);
        log(Level.WARNING, entry.poll, "Purchased command %s of payment %s could not be run (attempt %d of %d). Next attempt in %d minute(s): %s",
                command.id, entry.payment, entry.attempts, MAX_ATTEMPTS, minutes, reason);
    }

    private void acknowledge(CommandManager commandManager, String poll) throws Exception {
        ArrayList<String> succeeded = succeededCommands();
        unacknowledged = succeeded.size();
        if (succeeded.isEmpty()) {
            return;
        }

        commandManager.updateCommandsToExecuted(new UpdateCommandExecutedRequest().setCommands(succeeded));
        log(Level.INFO, poll, "The webstore confirmed purchased commands %s", succeeded);
        journal.entries().keySet().removeAll(succeeded);
        unacknowledged = 0;
        journal.save();
    }

    private ArrayList<String> succeededCommands() throws IOException {
        ArrayList<String> succeeded = new ArrayList<>();
        journal.entries().forEach((id, entry) -> {
            if (entry.state == State.SUCCEEDED) {
                succeeded.add(id);
            }
        });
        return succeeded;
    }

    private static String paymentId(PaymentsResponse payment) {
        return payment.meta == null ? null : payment.meta.paymentId + "/" + payment.meta.transactionId;
    }

    private void log(Level level, String poll, String message, Object... arguments) {
        // Payment IDs and error messages come from elsewhere, and must not be able to write their own log lines
        log.accept(level, String.format("[poll %s] %s", poll, String.format(message, arguments)).replaceAll("\\p{Cntrl}", " "));
    }

    private static String describe(Throwable throwable) {
        return throwable.getCause() == null ? throwable.toString() : throwable + " caused by " + throwable.getCause();
    }
}
