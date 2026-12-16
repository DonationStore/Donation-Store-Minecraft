package net.donationstore.commands;

import net.donationstore.exception.ClientException;
import net.donationstore.models.Command;
import net.donationstore.models.request.UpdateCommandExecutedRequest;
import net.donationstore.models.response.PaymentsResponse;
import net.donationstore.models.response.QueueResponse;
import net.donationstore.models.response.WebstoreResponse;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

public class QueueRunnerTest {

    @Rule
    public MockitoRule rule = MockitoJUnit.rule();

    @Mock
    private CommandManager commandManager;

    private List<Integer> dispatched;
    private List<Integer> dispatchedWhenAcknowledged;
    private List<List<Integer>> acknowledged;
    private List<String> logs;

    @Before
    public void setup() throws Exception {
        dispatched = new ArrayList<>();
        acknowledged = new ArrayList<>();
        logs = new ArrayList<>();

        given(commandManager.updateCommandsToExecuted(any())).willAnswer(this::recordAcknowledgement);
    }

    private Object recordAcknowledgement(InvocationOnMock invocation) {
        dispatchedWhenAcknowledged = new ArrayList<>(dispatched);
        acknowledged.add(new ArrayList<>(invocation.<UpdateCommandExecutedRequest>getArgument(0).getCommands()));
        return null;
    }

    private QueueRunner runner(QueueRunner.CommandExecutor commandExecutor) {
        return new QueueRunner(Runnable::run, commandExecutor, logs::add);
    }

    private boolean dispatch(Command command, boolean offlineMode) {
        return dispatched.add(command.id);
    }

    private QueueResponse queue(String webstoreType, Integer... ids) {
        QueueResponse queueResponse = new QueueResponse();
        queueResponse.webstore = new WebstoreResponse();
        queueResponse.webstore.webstoreType = webstoreType;
        for (int id : ids) {
            Command command = new Command();
            command.id = id;
            command.command = "give " + id;
            PaymentsResponse payment = new PaymentsResponse();
            payment.commands = Collections.singletonList(command);
            queueResponse.payments.add(payment);
        }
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
        assertTrue(logs.isEmpty());
    }

    @Test
    public void offlineModeIsPassedToThePlatformTest() throws Exception {
        // given
        given(commandManager.getCommands()).willReturn(queue("OFF", 1), queue("ON", 2));
        List<Boolean> modes = new ArrayList<>();
        QueueRunner queueRunner = runner((command, offlineMode) -> modes.add(offlineMode));

        // when
        queueRunner.run(commandManager);
        queueRunner.run(commandManager);

        // then
        assertEquals(Arrays.asList(true, false), modes);
    }

    @Test
    public void commandWaitingForItsPlayerIsNotAcknowledgedTest() throws Exception {
        // given
        given(commandManager.getCommands()).willReturn(queue("ON", 1, 2));

        // when
        runner((command, offlineMode) -> command.id != 1 && dispatch(command, offlineMode)).run(commandManager);

        // then
        assertEquals(Collections.singletonList(Collections.singletonList(2)), acknowledged);
    }

    @Test
    public void oneBrokenCommandDoesNotBlockTheOthersTest() throws Exception {
        // given
        given(commandManager.getCommands()).willReturn(queue("ON", 1, 2, 3));

        // when
        runner((command, offlineMode) -> {
            if (command.id == 2) {
                throw new IllegalArgumentException("Invalid UUID string");
            }
            return dispatch(command, offlineMode);
        }).run(commandManager);

        // then
        assertEquals(Collections.singletonList(Arrays.asList(1, 3)), acknowledged);
        assertEquals(1, logs.size());
        assertTrue(logs.get(0).contains("give 2"));
        assertTrue(logs.get(0).contains("Invalid UUID string"));
    }

    @Test
    public void failedAcknowledgementDoesNotRunCommandsAgainTest() throws Exception {
        // given
        given(commandManager.getCommands()).willReturn(queue("ON", 1), queue("ON", 1, 2));
        willThrow(new ClientException("Exception when contacting the webstore API", new IOException("timeout")))
                .willAnswer(this::recordAcknowledgement)
                .given(commandManager).updateCommandsToExecuted(any());
        QueueRunner queueRunner = runner(this::dispatch);

        // when
        queueRunner.run(commandManager);
        queueRunner.run(commandManager);

        // then
        assertEquals(Arrays.asList(1, 2), dispatched);
        assertEquals(Collections.singletonList(Arrays.asList(1, 2)), acknowledged);
        assertEquals(1, logs.size());
        assertTrue(logs.get(0).contains("timeout"));
    }

    @Test
    public void allCommandsRunInOneVisitToTheCommandThreadTest() throws Exception {
        // given
        given(commandManager.getCommands()).willReturn(queue("ON", 1, 2, 3));
        List<Integer> dispatchedPerVisit = new ArrayList<>();

        // when
        new QueueRunner(task -> {
            task.run();
            dispatchedPerVisit.add(dispatched.size());
        }, this::dispatch, logs::add).run(commandManager);

        // then
        assertEquals(Collections.singletonList(3), dispatchedPerVisit);
    }

    @Test
    public void nothingIsAcknowledgedWhenTheServerIsStoppingTest() throws Exception {
        // given
        given(commandManager.getCommands()).willReturn(queue("ON", 1));

        // when
        new QueueRunner(task -> {
            throw new InterruptedException();
        }, this::dispatch, logs::add).run(commandManager);

        // then
        assertTrue(dispatched.isEmpty());
        assertTrue(acknowledged.isEmpty());
        assertEquals(1, logs.size());
    }

    @Test
    public void brokenPlaceholderDoesNotBlockTheOthersTest() throws Exception {
        // given
        QueueResponse queueResponse = queue("ON", 1, 2);
        given(commandManager.getCommands()).willReturn(queueResponse);
        willThrow(new NullPointerException("username")).given(commandManager)
                .replacePlaceholders(queueResponse.payments.get(0), queueResponse.payments.get(0).commands.get(0));

        // when
        runner(this::dispatch).run(commandManager);

        // then
        assertEquals(Collections.singletonList(2), dispatched);
        assertEquals(Collections.singletonList(Collections.singletonList(2)), acknowledged);
    }

    @Test
    public void pollIsSkippedWhileAnotherIsRunningTest() throws Exception {
        // given
        given(commandManager.getCommands()).willReturn(queue("ON", 1));
        QueueRunner[] queueRunner = new QueueRunner[1];
        queueRunner[0] = new QueueRunner(task -> {
            Thread overlappingPoll = new Thread(() -> queueRunner[0].run(commandManager));
            overlappingPoll.start();
            overlappingPoll.join(5000);
            assertFalse(overlappingPoll.isAlive());
            task.run();
        }, this::dispatch, logs::add);

        // when
        queueRunner[0].run(commandManager);

        // then
        assertEquals(Collections.singletonList(1), dispatched);
        verify(commandManager, times(1)).getCommands();
    }

    @Test
    public void webstoreErrorIsLoggedAndNotThrownTest() throws Exception {
        // given
        given(commandManager.getCommands()).willThrow(new ClientException("Invalid secret key"));

        // when
        runner(this::dispatch).run(commandManager);

        // then
        assertTrue(dispatched.isEmpty());
        assertTrue(acknowledged.isEmpty());
        assertEquals(1, logs.size());
        assertTrue(logs.get(0).contains("Invalid secret key"));
    }
}
