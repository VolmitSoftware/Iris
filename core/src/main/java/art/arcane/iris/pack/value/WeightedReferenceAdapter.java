package art.arcane.iris.pack.value;

import com.google.gson.JsonParseException;
import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;

import java.io.IOException;

public abstract class WeightedReferenceAdapter<E extends WeightedReference> extends TypeAdapter<E> {
    private static final String WEIGHT_FIELD = "weight";

    private final String keyField;

    protected WeightedReferenceAdapter(String keyField) {
        this.keyField = keyField;
    }

    protected abstract E create(String key, int weight, boolean writtenAsObject);

    @Override
    public void write(JsonWriter writer, E entry) throws IOException {
        if (entry == null) {
            writer.nullValue();
            return;
        }
        if (!entry.isWrittenAsObject()) {
            writer.value(entry.getReferenceKey());
            return;
        }
        writer.beginObject();
        writer.name(keyField).value(entry.getReferenceKey());
        writer.name(WEIGHT_FIELD).value(entry.getWeight());
        writer.endObject();
    }

    @Override
    public E read(JsonReader reader) throws IOException {
        JsonToken token = reader.peek();
        if (token == JsonToken.STRING) {
            return create(readKey(reader), Weighted.MIN_WEIGHT, false);
        }
        if (token != JsonToken.BEGIN_OBJECT) {
            throw new JsonParseException("Expected a " + keyField + " key or an object with \"" + keyField
                    + "\" and \"" + WEIGHT_FIELD + "\" at " + reader.getPath());
        }
        return readObject(reader);
    }

    private String readKey(JsonReader reader) throws IOException {
        if (reader.peek() != JsonToken.STRING) {
            throw new JsonParseException("Expected a string at " + reader.getPath());
        }
        String key = reader.nextString();
        if (key.isBlank()) {
            throw new JsonParseException("Empty " + keyField + " key at " + reader.getPath());
        }
        return key;
    }

    private E readObject(JsonReader reader) throws IOException {
        String key = null;
        int weight = Weighted.MIN_WEIGHT;
        reader.beginObject();
        while (reader.hasNext()) {
            String name = reader.nextName();
            if (name.equals(keyField)) {
                key = readKey(reader);
            } else if (name.equals(WEIGHT_FIELD)) {
                if (reader.peek() != JsonToken.NUMBER) {
                    throw new JsonParseException("Expected an integer at " + reader.getPath());
                }
                try {
                    weight = reader.nextInt();
                } catch (NumberFormatException e) {
                    throw new JsonParseException("Expected an integer at " + reader.getPath(), e);
                }
            } else {
                throw new JsonParseException("Unknown reference field at " + reader.getPath());
            }
        }
        reader.endObject();
        if (key == null) {
            throw new JsonParseException("Missing required \"" + keyField + "\" at " + reader.getPath());
        }
        if (weight < Weighted.MIN_WEIGHT || weight > Weighted.MAX_WEIGHT) {
            throw new JsonParseException("Weight must be from " + Weighted.MIN_WEIGHT + " to " + Weighted.MAX_WEIGHT
                    + ": " + weight + " at " + reader.getPath());
        }
        return create(key, weight, true);
    }
}
