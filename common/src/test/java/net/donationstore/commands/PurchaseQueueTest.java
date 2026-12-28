package net.donationstore.commands;

import com.sun.net.httpserver.HttpServer;
import net.donationstore.http.HttpService;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.logging.Level;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Runs the purchase queue against JSON in the format the webstore sends.
 */
public class PurchaseQueueTest {

    private static final String UUID = "28408e37-5b7d-4c6d-b723-b7a845418dcd";
    private static final String VALID = command(2, "say valid", "");

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private HttpServer webstore;
    private CommandManager commandManager;
    private QueueRunner queueRunner;

    private String queue;
    private String acknowledged;
    private List<String> dispatched;
    private List<String> logs;

    @Before
    public void setup() throws Exception {
        dispatched = new ArrayList<>();
        logs = new ArrayList<>();

        webstore = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        webstore.createContext("/", exchange -> {
            String response = queue;
            if (exchange.getRequestMethod().equals("POST")) {
                acknowledged = read(exchange.getRequestBody());
                response = "{\"message\": \"Executed commands\"}";
            }
            byte[] body = response.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        webstore.start();

        commandManager = new CommandManager("secret", "http://127.0.0.1:" + webstore.getAddress().getPort(), new HttpService());
        queueRunner = runner();
    }

    private QueueRunner runner() {
        return new QueueRunner(Runnable::run, (command, offlineMode) -> true, command -> dispatched.add(command.command),
                folder.getRoot().toPath(), (level, log) -> {
            if (level != Level.INFO) {
                logs.add(log);
            }
        });
    }

    @After
    public void stop() {
        webstore.stop(0);
    }

    private static String read(InputStream stream) throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        for (int value = stream.read(); value != -1; value = stream.read()) {
            body.write(value);
        }
        return body.toString("UTF-8");
    }

    /** Later fields win, so a test can replace any of them. */
    private static String command(int id, String command, String fields) {
        return "{\"id\": " + id + ", \"command\": \"" + command + "\", \"uuid\": \"" + UUID + "\", \"username\": \"Buyer\","
                + " \"require_online\": false, \"server\": \"Survival 1\", \"amount\": \"9.99\","
                + " \"package\": {\"id\": 7, \"price\": \"4.99\", \"name\": \"VIP $1 Rank\"}" + fields + "}";
    }

    private static String payment(String variables, String... commands) {
        return "{\"meta\": {\"payment_id\": 1, \"user\": \"Buyer\", \"uuid\": \"" + UUID + "\", \"transaction_id\": \"TX-1\","
                + " \"currency\": \"USD\", \"email\": null}, \"variables\": " + variables
                + ", \"commands\": [" + String.join(", ", commands) + "]}";
    }

    private static String queue(String webstore, String... payments) {
        return "{\"webstore\": " + webstore + ", \"payments\": [" + String.join(", ", payments) + "]}";
    }

    private void poll(String json) throws Exception {
        queue = json;
        queueRunner.run(commandManager);
    }

    private void assertRejected(String name, String json, String reason) throws Exception {
        dispatched.clear();
        logs.clear();
        acknowledged = null;
        queueRunner = runner();
        poll(json);
        assertEquals(name, Collections.singletonList("say valid"), dispatched);
        assertEquals(name, "{\"commands\":[2]}", acknowledged);
        assertEquals(name + logs, 1, logs.size());
        assertTrue(name + logs, logs.get(0).contains(reason));
        assertFalse(name + logs, logs.get(0).contains("private"));
    }

    private void assertCommandRejected(String command, String fields, String reason) throws Exception {
        assertRejected(command + fields, queue("{\"type\": \"ON\"}", payment("[]", command(1, command, fields), VALID)), reason);
    }

    @Test
    public void everyPlaceholderIsFilledInTest() throws Exception {
        poll(queue("{\"type\": \"ON\"}", payment("[{\"identifier\": \"item type\", \"choice\": \"diamond_sword\"}]",
                command(1, "a {username} {uuid} {transactionId} {server} {amount} {packageId} {packagePrice} {packageName} {item type} {username}", ""))));

        assertEquals(Collections.singletonList("a Buyer " + UUID + " TX-1 Survival 1 9.99 7 4.99 VIP $1 Rank diamond_sword Buyer"), dispatched);
        assertTrue(logs.toString(), logs.isEmpty());
    }

    @Test
    public void variablesOfTheCommandReplaceThoseOfThePaymentTest() throws Exception {
        String variables = "[{\"identifier\": \"color\", \"choice\": \"red\"}, {\"identifier\": \"color\", \"choice\": \"blue\"}]";
        poll(queue("{\"type\": \"ON\"}", payment(variables,
                command(1, "say {color}", ", \"variables\": [{\"identifier\": \"color\", \"choice\": \"blue\"}]"),
                command(2, "say no {color}", ", \"variables\": []"),
                command(3, "say old {color}", ""))));

        assertEquals(Arrays.asList("say blue", "say old red"), dispatched);
        assertEquals("{\"commands\":[1,3]}", acknowledged);
    }

    /** The answer of Donation Store 2.6.0-beta5, once it can write the UUIDs, with another command text. */
    @Test
    public void uuidsOfDonationStore26AreUsedTest() throws Exception {
        try (InputStream stream = getClass().getResourceAsStream("/queue-2.6.json")) {
            poll(read(stream));
        }

        assertEquals(Collections.singletonList("say Buyer 75c598d2-a01b-4c4f-b6b3-8a88f21e4428"), dispatched);
        assertEquals("{\"commands\":[\"9820478a-65da-47e4-8761-419933994081\"]}", acknowledged);
        assertTrue(logs.toString(), logs.isEmpty());
    }

    @Test
    public void journalOfAnOlderPluginIsUsedTest() throws Exception {
        String entry = "{\"state\": \"SUCCEEDED\", \"payment\": \"1/TX-1\", \"attempts\": 1, \"retryAt\": 0, \"poll\": \"abc\"}";
        Files.write(folder.getRoot().toPath().resolve(QueueRunner.JOURNAL_FILE), ("{\"2\": " + entry + "}").getBytes(StandardCharsets.UTF_8));

        poll(queue("{\"type\": \"ON\"}", payment("[]", VALID)));

        assertTrue(dispatched.isEmpty());
        assertEquals("{\"commands\":[2]}", acknowledged);
    }

    @Test
    public void invalidIdDoesNotForgetCommandsWhichRanTest() throws Exception {
        String entry = "{\"state\": \"FAILED\", \"payment\": \"1/TX-1\", \"attempts\": 1, \"retryAt\": 0, \"poll\": \"abc\"}";
        Files.write(folder.getRoot().toPath().resolve(QueueRunner.JOURNAL_FILE), ("{\"2\": " + entry + "}").getBytes(StandardCharsets.UTF_8));

        poll(queue("{\"type\": \"ON\"}", payment("[]", command(1, "say private", ", \"id\": \"private\""))));
        poll(queue("{\"type\": \"ON\"}", payment("[]", VALID)));

        assertTrue(dispatched.isEmpty());
        assertNull(acknowledged);
    }

    @Test
    public void otherBracesAreKeptTest() throws Exception {
        String command = "give Buyer stone{Enchantments:[{id:sharpness,lvl:5}]} {} {#ff0000}";
        poll(queue("{\"type\": \"ON\"}", payment("[]", command(1, command, ""))));

        assertEquals(Collections.singletonList(command), dispatched);
    }

    @Test
    public void fieldsWhichAreNotUsedAreNotCheckedTest() throws Exception {
        poll(queue("null", "{\"meta\": null, \"variables\": null, \"commands\": [{\"id\": 1, \"command\": \"say hi\", \"uuid\": \"None\", \"package\": []}]}"));

        assertEquals(Collections.singletonList("say hi"), dispatched);
        assertEquals("{\"commands\":[1]}", acknowledged);
        assertTrue(logs.toString(), logs.isEmpty());
    }

    @Test
    public void malformedItemDoesNotBlockValidCommandsTest() throws Exception {
        String valid = payment("[]", VALID);
        for (String malformed : Arrays.asList("null", "\"private\"", "{\"commands\": null}", "{\"commands\": \"private\"}")) {
            assertRejected(malformed, queue("{\"type\": \"ON\"}", malformed, valid), "A payment in the purchase queue is malformed");
        }
        for (String malformed : Arrays.asList("null", "\"private\"", "{\"id\": {}}")) {
            assertRejected(malformed, queue("{\"type\": \"ON\"}", payment("[]", malformed, VALID)), "A command in the purchase queue is malformed");
        }
    }

    @Test
    public void invalidCommandIsRejectedTest() throws Exception {
        for (String id : Arrays.asList("null", "0", "-1", "1.5", "true", "\"\"", "\"private\"", "\"9820478a\"")) {
            assertCommandRejected("say private", ", \"id\": " + id, "no valid id");
        }
        assertCommandRejected("say private", ", \"command\": null", "command text is missing");
        assertCommandRejected("say private\\nop Buyer", "", "command text contains a control character");
        assertCommandRejected("say {player}", "", "placeholder {player}");
        assertCommandRejected("say {username}", ", \"username\": null", "username is missing");
        assertCommandRejected("say {username}", ", \"username\": \"private vip\"", "username contains a space");
        assertCommandRejected("say {username}", ", \"username\": \"private\\u0000\"", "username contains a control character");
        assertCommandRejected("say {username}", ", \"username\": \"private{uuid}\"", "username contains a placeholder");
        assertCommandRejected("say {uuid}", ", \"uuid\": \"private\"", "uuid is malformed");
        assertCommandRejected("say {packageName}", ", \"package\": null", "packageName is missing");
        assertCommandRejected("say {packageId}", ", \"package\": \"private\"", "packageId is missing");
        assertCommandRejected("say {server}", ", \"server\": \"" + String.join("", Collections.nCopies(257, "x")) + "\"", "server is longer than 256");
        assertCommandRejected("say private", ", \"require_online\": true, \"uuid\": \"None\"", "uuid is malformed");
    }

    @Test
    public void invalidVariableIsRejectedTest() throws Exception {
        for (String choice : Arrays.asList("null", "\"private\\r\\nop Buyer\"")) {
            assertRejected(choice, queue("{\"type\": \"ON\"}", payment("[null, {\"identifier\": \"nick\", \"choice\": " + choice + "}]",
                    command(1, "nick {nick}", ""), VALID)), "its nick ");
        }
    }

    @Test
    public void onlinePlayerNeedsAKnownWebstoreTypeTest() throws Exception {
        String payment = payment("[]", command(1, "say private", ", \"require_online\": true"), VALID);
        for (String webstore : Arrays.asList("null", "[]", "{}", "{\"type\": \"private\"}")) {
            assertRejected(webstore, queue(webstore, payment), "webstore type is missing or unknown");
        }
    }

    @Test
    public void rejectionIsLoggedOnceAndRunsWhenFixedTest() throws Exception {
        String rejected = queue("{\"type\": \"ON\"}", payment("[]", command(1, "say {username}", ", \"username\": null")));
        poll(rejected);
        poll(rejected);
        assertEquals(1, logs.size());
        assertNull(acknowledged);

        poll(queue("{\"type\": \"ON\"}", payment("[]", command(1, "say {username}", ""))));
        assertEquals(Collections.singletonList("say Buyer"), dispatched);
        assertEquals("{\"commands\":[1]}", acknowledged);
    }
}
