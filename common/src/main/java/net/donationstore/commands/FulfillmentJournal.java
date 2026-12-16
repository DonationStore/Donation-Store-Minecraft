package net.donationstore.commands;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Remembers on disk what happened to each command which the webstore still lists, so that a crash or a restart
 * cannot run a command twice.
 */
class FulfillmentJournal {

    enum State {
        /** Handed to the server. When this is read after a restart, it is unknown if the command ran. */
        DISPATCHING,
        /** Ran, but the webstore has not confirmed that it knows. */
        SUCCEEDED,
        /** Did not run. It is tried again after retryAt. */
        RETRY,
        /** Failed, or could not be run too many times. It is not tried again. */
        FAILED
    }

    static class Entry {
        public State state;
        /** "payment ID/transaction ID", because another webstore can use the same command ID */
        public String payment;
        public int attempts;
        /** Milliseconds since 1970 */
        public long retryAt;
        /** The poll of the last attempt, as written in the server log */
        public String poll;

        @JsonIgnore
        boolean reported;
    }

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final Path file;
    private Map<Integer, Entry> entries;
    private byte[] saved;

    FulfillmentJournal(Path file) {
        this.file = file;
    }

    /** The entries by command ID. They are only read from disk the first time. */
    Map<Integer, Entry> entries() throws IOException {
        if (entries == null) {
            entries = Files.exists(file)
                    ? OBJECT_MAPPER.readValue(Files.readAllBytes(file), new TypeReference<LinkedHashMap<Integer, Entry>>() {})
                    : new LinkedHashMap<>();
            saved = toJson();
        }
        return entries;
    }

    /** Replaces the file in one step when something changed, and returns once it is on disk. */
    void save() throws IOException {
        byte[] json = toJson();
        if (Arrays.equals(json, saved)) {
            return;
        }

        Files.createDirectories(file.getParent());
        Path temporaryFile = file.resolveSibling(file.getFileName() + ".tmp");
        try (FileChannel channel = FileChannel.open(temporaryFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING)) {
            ByteBuffer buffer = ByteBuffer.wrap(json);
            while (buffer.hasRemaining()) {
                channel.write(buffer);
            }
            channel.force(true);
        }
        Files.move(temporaryFile, file, StandardCopyOption.ATOMIC_MOVE);
        saved = json;
    }

    private byte[] toJson() throws IOException {
        return OBJECT_MAPPER.writerWithDefaultPrettyPrinter().writeValueAsBytes(entries);
    }
}
