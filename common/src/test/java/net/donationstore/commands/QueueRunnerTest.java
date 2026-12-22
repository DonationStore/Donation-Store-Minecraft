package net.donationstore.commands;

import net.donationstore.exception.ClientException;
import net.donationstore.models.Command;
import net.donationstore.models.PurchasedCommand;
import net.donationstore.models.request.UpdateCommandExecutedRequest;
import net.donationstore.models.response.PaymentsResponse;
import net.donationstore.models.response.QueueResponse;
import net.donationstore.models.response.WebstoreResponse;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.Mock;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

public class QueueRunnerTest {

    private static final UUID BUYER = UUID.fromString("28408e37-5b7d-4c6d-b723-b7a845418dcd");

    @Rule
    public MockitoRule rule = MockitoJUnit.rule();

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Mock
    private CommandManager commandManager;

    @Mock
    private Clock clock;

    private List<UUID> onlinePlayers;

    private List<Integer> dispatched;
    private List<Integer> dispatchedWhenAcknowledged;
    private List<List<Integer>> acknowledged;
    private List<String> logs;

    @Before
    public void setup() throws Exception {
        dispatched = new ArrayList<>();
        acknowledged = new ArrayList<>();
        logs = new ArrayList<>();
        onlinePlayers = new ArrayList<>();

        acknowledgementsWork();
    }

    private Object recordAcknowledgement(InvocationOnMock invocation) {
        dispatchedWhenAcknowledged = new ArrayList<>(dispatched);
        acknowledged.add(invocation.<UpdateCommandExecutedRequest>getArgument(0).getCommands().stream()
                .map(Integer::valueOf).collect(Collectors.toList()));
        return null;
    }

    private QueueRunner runner(QueueRunner.CommandDispatcher commandDispatcher) {
        return runner(Runnable::run, commandDispatcher);
    }

    /** Every runner uses the same folder, so a second one behaves like the server after a restart. */
    private QueueRunner runner(QueueRunner.CommandThread commandThread, QueueRunner.CommandDispatcher commandDispatcher) {
        return new QueueRunner(commandThread, (command, offlineMode) -> onlinePlayers.contains(command.uuid),
                commandDispatcher, folder.getRoot().toPath(), (level, log) -> logs.add(log), clock);
    }

    private boolean dispatch(PurchasedCommand command) {
        return dispatched.add(Integer.valueOf(command.id));
    }

    private void acknowledgementsFail() throws Exception {
        willThrow(new ClientException("Exception when contacting the webstore API", new IOException("timeout")))
                .given(commandManager).updateCommandsToExecuted(any());
    }

    private void acknowledgementsWork() throws Exception {
        willAnswer(this::recordAcknowledgement).given(commandManager).updateCommandsToExecuted(any());
    }

    private boolean logged(String text) {
        return logs.stream().anyMatch(log -> log.contains(text));
    }

    private QueueResponse queue(String webstoreType, Integer... ids) {
        QueueResponse queueResponse = new QueueResponse();
        queueResponse.webstore = new WebstoreResponse();
        queueResponse.webstore.webstoreType = webstoreType;
        for (int id : ids) {
            Command command = new Command();
            command.id = String.valueOf(id);
            command.command = "give " + id;
            PaymentsResponse payment = new PaymentsResponse();
            payment.meta.paymentId = "7";
            payment.meta.transactionId = "tx-" + id;
            payment.commands = Collections.singletonList(command);
            queueResponse.payments.add(payment);
        }
        return queueResponse;
    }

    private QueueResponse requireOnline(QueueResponse queueResponse) {
        Command command = queueResponse.payments.get(0).commands.get(0);
        command.requireOnline = true;
        command.username = "Buyer";
        command.uuid = BUYER.toString();
        return queueResponse;
    }

    @Test
    public void executedCommandsAreAcknowledgedTest() throws Exception {
        // given
        given(commandManager.getCommands()).willReturn(queue("ON", 1, 2));

        // when
        runner(this::dispatch).run(commandManager);

        // then
        assertEquals(Arrays.asList(1, 2), dispatched);
        assertEquals(Arrays.asList(1, 2), dispatchedWhenAcknowledged);
        assertEquals(Collections.singletonList(Arrays.asList(1, 2)), acknowledged);
        assertTrue(logged("Purchased command 1 of payment 7/tx-1 was run (attempt 1)"));
    }

    @Test
    public void offlineModeIsPassedToThePlatformTest() throws Exception {
        // given
        given(commandManager.getCommands()).willReturn(requireOnline(queue("OFF", 1)), requireOnline(queue("ON", 2)));
        List<Boolean> modes = new ArrayList<>();
        QueueRunner queueRunner = new QueueRunner(Runnable::run, (command, offlineMode) -> modes.add(offlineMode),
                this::dispatch, folder.getRoot().toPath(), (level, log) -> logs.add(log));

        // when
        queueRunner.run(commandManager);
        queueRunner.run(commandManager);

        // then
        assertEquals(Arrays.asList(true, false), modes);
    }

    @Test
    public void commandWaitsForItsPlayerTest() throws Exception {
        // given
        given(commandManager.getCommands()).willAnswer(invocation -> requireOnline(queue("ON", 1)));
        QueueRunner queueRunner = runner(this::dispatch);

        // when
        for (int poll = 0; poll < QueueRunner.MAX_ATTEMPTS + 1; poll++) {
            queueRunner.run(commandManager);
        }

        // then
        assertTrue(dispatched.isEmpty());
        verify(commandManager, never()).updateCommandsToExecuted(any());

        // when
        onlinePlayers.add(BUYER);
        queueRunner.run(commandManager);

        // then
        assertEquals(Collections.singletonList(Collections.singletonList(1)), acknowledged);
    }

    @Test
    public void failedCommandIsNotAcknowledgedAndNotRunAgainTest() throws Exception {
        // given
        given(commandManager.getCommands()).willReturn(queue("ON", 1, 2, 3), queue("ON", 2));
        List<Integer> started = new ArrayList<>();
        QueueRunner.CommandDispatcher commandDispatcher = command -> {
            started.add(Integer.valueOf(command.id));
            if (command.id.equals("2")) {
                throw new NoClassDefFoundError("economy is down\nfake log line");
            }
            return true;
        };

        // when
        runner(commandDispatcher).run(commandManager);
        runner(commandDispatcher).run(commandManager);

        // then
        assertEquals(Arrays.asList(1, 2, 3), started);
        assertEquals(Collections.singletonList(Arrays.asList(1, 3)), acknowledged);
        assertTrue(logged("Purchased command 2 of payment 7/tx-2 failed (attempt 1) and will not be run again: "
                + "java.lang.NoClassDefFoundError: economy is down fake log line"));
        assertTrue(logged("Purchased command 2 of payment 7/tx-2 needs your attention. It failed"));
    }

    @Test
    public void unknownCommandIsTriedAgainLaterTest() throws Exception {
        // given
        given(commandManager.getCommands()).willAnswer(invocation -> queue("ON", 1));
        List<Boolean> results = new ArrayList<>(Arrays.asList(false, true));
        QueueRunner queueRunner = runner(command -> results.remove(0));

        // when
        queueRunner.run(commandManager);
        given(clock.millis()).willReturn(59_999L);
        queueRunner.run(commandManager);

        // then
        assertEquals(1, results.size());
        verify(commandManager, never()).updateCommandsToExecuted(any());
        assertTrue(logged("the server did not accept the command 'give'"));

        // when
        given(clock.millis()).willReturn(60_000L);
        queueRunner.run(commandManager);

        // then
        assertEquals(Collections.singletonList(Collections.singletonList(1)), acknowledged);
        assertTrue(logged("was run (attempt 2)"));
    }

    @Test
    public void unknownCommandIsGivenUpAfterTheLastAttemptTest() throws Exception {
        // given
        given(commandManager.getCommands()).willAnswer(invocation -> queue("ON", 1));
        QueueRunner queueRunner = runner(command -> !dispatch(command));

        // when
        for (long day = 0; day < QueueRunner.MAX_ATTEMPTS + 5; day++) {
            given(clock.millis()).willReturn(TimeUnit.DAYS.toMillis(2 * day));
            queueRunner.run(commandManager);
        }

        // then
        assertEquals(QueueRunner.MAX_ATTEMPTS, dispatched.size());
        assertTrue(acknowledged.isEmpty());
        assertTrue(logged("could not be run in 12 attempts"));
    }

    @Test
    public void failedAcknowledgementDoesNotRunCommandsAgainAfterARestartTest() throws Exception {
        // given
        given(commandManager.getCommands()).willReturn(queue("ON", 1));
        acknowledgementsFail();
        QueueRunner afterRestart = runner(this::dispatch);

        // when
        assertThrows(ClientException.class, () -> runner(this::dispatch).run(commandManager));
        given(commandManager.getCommands()).willThrow(new ClientException("unreachable")).willReturn(queue("ON", 1, 2));
        assertThrows(ClientException.class, () -> afterRestart.run(commandManager));

        // then
        assertEquals(1, afterRestart.getUnacknowledgedCount());

        // when
        acknowledgementsWork();
        afterRestart.run(commandManager);

        // then
        assertEquals(Arrays.asList(1, 2), dispatched);
        assertEquals(Collections.singletonList(Arrays.asList(1, 2)), acknowledged);
        assertEquals(0, afterRestart.getUnacknowledgedCount());
        assertTrue(logged("timeout"));
    }

    @Test
    public void commandInterruptedByACrashIsNotRunAgainTest() throws Exception {
        // given
        given(commandManager.getCommands()).willAnswer(invocation -> queue("ON", 1));
        Path journal = folder.getRoot().toPath().resolve(QueueRunner.JOURNAL_FILE);
        byte[][] journalAtCrash = new byte[1][];
        runner(command -> {
            journalAtCrash[0] = Files.readAllBytes(journal);
            return true;
        }).run(commandManager);
        acknowledged.clear();
        Files.write(journal, journalAtCrash[0]);

        // when
        runner(this::dispatch).run(commandManager);

        // then
        assertTrue(dispatched.isEmpty());
        assertTrue(acknowledged.isEmpty());
        assertTrue(logged("needs your attention. The server stopped while it was running"));
    }

    @Test
    public void commandSentAgainByTheWebstoreRunsAgainTest() throws Exception {
        // given
        given(commandManager.getCommands()).willReturn(queue("ON", 1), queue("ON", 1), queue("ON"), queue("ON", 1));
        QueueRunner queueRunner = runner(this::dispatch);

        // when a confirmed command is listed again
        queueRunner.run(commandManager);
        acknowledgementsFail();
        assertThrows(ClientException.class, () -> queueRunner.run(commandManager));

        // then
        assertEquals(Arrays.asList(1, 1), dispatched);

        // when the webstore did get the acknowledgement which seemed to fail, so it stopped listing the command
        queueRunner.run(commandManager);
        assertThrows(ClientException.class, () -> queueRunner.run(commandManager));

        // then
        assertEquals(Arrays.asList(1, 1, 1), dispatched);
    }

    @Test
    public void sameCommandIdFromAnotherWebstoreRunsTest() throws Exception {
        // given
        QueueResponse otherWebstore = queue("ON", 1);
        otherWebstore.payments.get(0).meta.transactionId = "other";
        given(commandManager.getCommands()).willReturn(queue("ON", 1), otherWebstore);
        acknowledgementsFail();
        QueueRunner queueRunner = runner(this::dispatch);

        // when
        assertThrows(ClientException.class, () -> queueRunner.run(commandManager));
        assertThrows(ClientException.class, () -> queueRunner.run(commandManager));

        // then
        assertEquals(Arrays.asList(1, 1), dispatched);
    }

    @Test
    public void nothingRunsWhenTheJournalCannotBeWrittenTest() throws Exception {
        // given
        given(commandManager.getCommands()).willReturn(queue("ON", 1));
        folder.newFolder(QueueRunner.JOURNAL_FILE + ".tmp");

        // when
        runner(this::dispatch).run(commandManager);

        // then
        assertTrue(dispatched.isEmpty());
        assertTrue(acknowledged.isEmpty());
        assertTrue(logged("Could not run purchased command 1 of payment 7/tx-1: "));
    }

    @Test
    public void nothingRunsWhenTheJournalIsDamagedTest() throws Exception {
        // given
        given(commandManager.getCommands()).willReturn(queue("ON", 1));
        Files.write(folder.getRoot().toPath().resolve(QueueRunner.JOURNAL_FILE), "{".getBytes());

        // when
        assertThrows(IOException.class, () -> runner(this::dispatch).run(commandManager));

        // then
        assertTrue(dispatched.isEmpty());
        assertTrue(logged("Could not process the purchase queue"));
    }

    @Test
    public void allCommandsRunInOneVisitToTheCommandThreadTest() throws Exception {
        // given
        given(commandManager.getCommands()).willReturn(queue("ON", 1, 2, 3));
        List<Integer> dispatchedPerVisit = new ArrayList<>();

        // when
        runner(task -> {
            task.run();
            dispatchedPerVisit.add(dispatched.size());
        }, this::dispatch).run(commandManager);

        // then
        assertEquals(Collections.singletonList(3), dispatchedPerVisit);
    }

    @Test
    public void nothingIsAcknowledgedWhenTheServerIsStoppingTest() throws Exception {
        // given
        given(commandManager.getCommands()).willReturn(queue("ON", 1));

        // when
        assertThrows(InterruptedException.class, () -> runner(task -> {
            throw new InterruptedException();
        }, this::dispatch).run(commandManager));

        // then
        assertTrue(dispatched.isEmpty());
        assertTrue(acknowledged.isEmpty());
        assertEquals(1, logs.size());
    }

    @Test
    public void malformedQueueDoesNotForgetCommandsTest() throws Exception {
        // given
        QueueResponse malformed = queue("ON");
        malformed.payments.add(null);
        given(commandManager.getCommands()).willReturn(queue("ON", 1), malformed, queue("ON", 1));
        acknowledgementsFail();
        QueueRunner queueRunner = runner(this::dispatch);

        // when
        for (int poll = 0; poll < 3; poll++) {
            assertThrows(ClientException.class, () -> queueRunner.run(commandManager));
        }

        // then
        assertEquals(Collections.singletonList(1), dispatched);
    }

    @Test
    public void pollIsSkippedWhileAnotherIsRunningTest() throws Exception {
        // given
        given(commandManager.getCommands()).willReturn(queue("ON", 1));
        QueueRunner[] queueRunner = new QueueRunner[1];
        queueRunner[0] = runner(task -> {
            Thread overlappingPoll = new Thread(new FutureTask<>(() -> {
                queueRunner[0].run(commandManager);
                return null;
            }));
            overlappingPoll.start();
            overlappingPoll.join(5000);
            assertFalse(overlappingPoll.isAlive());
            task.run();
        }, this::dispatch);

        // when
        queueRunner[0].run(commandManager);

        // then
        assertEquals(Collections.singletonList(1), dispatched);
        verify(commandManager, times(1)).getCommands();
    }

    @Test
    public void webstoreErrorIsLoggedAndThrownTest() throws Exception {
        // given
        given(commandManager.getCommands()).willThrow(new ClientException("Invalid secret key"));

        // when
        assertThrows(ClientException.class, () -> runner(this::dispatch).run(commandManager));

        // then
        assertTrue(dispatched.isEmpty());
        assertTrue(acknowledged.isEmpty());
        assertEquals(1, logs.size());
        assertTrue(logs.get(0).contains("Invalid secret key"));
    }
}
