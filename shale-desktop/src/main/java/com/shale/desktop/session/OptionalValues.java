package com.shale.desktop.session;

import com.google.gson.*;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.*;
import java.io.IOException;
import java.lang.reflect.ParameterizedType;
import java.util.Optional;

/** Jackson transports an Optional as the value itself, or JSON null. */
final class OptionalValues implements TypeAdapterFactory {
    @Override @SuppressWarnings("unchecked")
    public <T> TypeAdapter<T> create(Gson gson, TypeToken<T> type) {
        if (type.getRawType()!=Optional.class) return null;
        var element=((ParameterizedType)type.getType()).getActualTypeArguments()[0];
        TypeAdapter<Object> delegate=(TypeAdapter<Object>)gson.getAdapter(TypeToken.get(element));
        return (TypeAdapter<T>)new TypeAdapter<Optional<Object>>() {
            @Override public Optional<Object> read(JsonReader reader) throws IOException {
                if (reader.peek()==JsonToken.NULL) {
                    reader.nextNull();
                    return Optional.empty();
                }
                return Optional.ofNullable(delegate.read(reader));
            }
            @Override public void write(JsonWriter writer,Optional<Object> value) throws IOException {
                if (value==null || value.isEmpty()) writer.nullValue();
                else delegate.write(writer,value.get());
            }
        };
    }
}
