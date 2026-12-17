package net.donationstore.models;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.BeanProperty;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.deser.ContextualDeserializer;

import java.io.IOException;

/**
 * Reads a value which does not fit its class as null, so that it does not fail the whole response.
 */
public class MalformedToNullDeserializer extends JsonDeserializer<Object> implements ContextualDeserializer {

    private final JavaType type;

    public MalformedToNullDeserializer() {
        this(null);
    }

    private MalformedToNullDeserializer(JavaType type) {
        this.type = type;
    }

    @Override
    public JsonDeserializer<?> createContextual(DeserializationContext context, BeanProperty property) {
        return new MalformedToNullDeserializer(context.getContextualType());
    }

    @Override
    public Object deserialize(JsonParser parser, DeserializationContext context) throws IOException {
        JsonNode node = parser.readValueAsTree();
        try {
            return context.readTreeAsValue(node, type);
        } catch (JsonProcessingException exception) {
            return null;
        }
    }
}
