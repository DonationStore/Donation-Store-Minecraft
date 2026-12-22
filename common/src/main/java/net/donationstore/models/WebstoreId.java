package net.donationstore.models;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;

import java.io.IOException;
import java.util.regex.Pattern;

/**
 * An ID given by the webstore. Donation Store 2.5 and older use whole numbers, and 2.6 and later use UUIDs. Both are kept
 * as text.
 */
public final class WebstoreId {

    private static final Pattern NUMBER = Pattern.compile("[1-9][0-9]{0,17}");
    private static final Pattern UUID = Pattern.compile("\\p{XDigit}{8}(-\\p{XDigit}{4}){3}-\\p{XDigit}{12}");

    private WebstoreId() {
    }

    public static boolean isValid(String id) {
        return id != null && (NUMBER.matcher(id).matches() || UUID.matcher(id).matches());
    }

    /** Writes a number as a JSON number, because that is how the webstore sent it. */
    public static class Serializer extends JsonSerializer<String> {
        @Override
        public void serialize(String id, JsonGenerator generator, SerializerProvider serializers) throws IOException {
            if (NUMBER.matcher(id).matches()) {
                generator.writeNumber(Long.parseLong(id));
            } else {
                generator.writeString(id);
            }
        }
    }
}
