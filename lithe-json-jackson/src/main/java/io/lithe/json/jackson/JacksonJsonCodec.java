package io.lithe.json.jackson;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.lithe.json.JsonCodec;
import io.lithe.json.JsonConfig;
import io.lithe.json.LitheJsonException;
import java.io.IOException;
import java.lang.reflect.Type;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/** Jackson-backed {@link JsonCodec}; exposes no Jackson types in its public API. */
public final class JacksonJsonCodec implements JsonCodec {

  private final ObjectMapper mapper;
  private final long maxInputSize;

  public JacksonJsonCodec(JsonConfig config) {
    Objects.requireNonNull(config, "config");
    this.maxInputSize = config.maxInputSize();
    this.mapper = new ObjectMapper();
    this.mapper.registerModule(new JavaTimeModule());
    this.mapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    SimpleModule module = new SimpleModule("lithe-custom");
    Map<Class<?>, Function<Object, ?>> serializers = config.serializers();
    if (config.writeLongAsString()) {
      if (!serializers.containsKey(Long.class)) {
        module.addSerializer(Long.class, ToStringSerializer.instance);
      }
      if (!serializers.containsKey(Long.TYPE)) {
        module.addSerializer(Long.TYPE, ToStringSerializer.instance);
      }
    }
    for (Map.Entry<Class<?>, Function<Object, ?>> entry : serializers.entrySet()) {
      registerSerializer(
          module, entry.getKey(), new ConverterSerializer(entry.getKey(), entry.getValue()));
    }
    this.mapper.registerModule(module);
  }

  @SuppressWarnings({"unchecked", "rawtypes"})
  private static void registerSerializer(
      SimpleModule module, Class<?> type, JsonSerializer<?> serializer) {
    module.addSerializer((Class) type, (JsonSerializer) serializer);
  }

  @Override
  public byte[] encode(Object value) {
    try {
      return mapper.writeValueAsBytes(value);
    } catch (JsonProcessingException ex) {
      throw new LitheJsonException(
          LitheJsonException.Reason.ENCODE_FAILED, "JSON encoding failed", ex);
    }
  }

  @Override
  public <T> T decode(byte[] data, Type type) {
    Objects.requireNonNull(data, "data");
    Objects.requireNonNull(type, "type");
    if (data.length > maxInputSize) {
      throw new LitheJsonException(
          LitheJsonException.Reason.INPUT_TOO_LARGE,
          "JSON input exceeds maximum size of " + maxInputSize + " bytes");
    }
    if (data.length == 0) {
      throw new LitheJsonException(LitheJsonException.Reason.MALFORMED_JSON, "JSON input is empty");
    }
    JavaType javaType;
    try {
      javaType = mapper.getTypeFactory().constructType(type);
    } catch (IllegalArgumentException ex) {
      throw new LitheJsonException(
          LitheJsonException.Reason.UNSUPPORTED_TYPE, "Unsupported JSON type", ex);
    }
    try {
      return mapper.readValue(data, javaType);
    } catch (MismatchedInputException ex) {
      throw new LitheJsonException(
          LitheJsonException.Reason.TYPE_MISMATCH, "JSON type mismatch", ex);
    } catch (JsonMappingException ex) {
      throw new LitheJsonException(
          LitheJsonException.Reason.TYPE_MISMATCH, "JSON mapping failed", ex);
    } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
      throw new LitheJsonException(LitheJsonException.Reason.MALFORMED_JSON, "Malformed JSON", ex);
    } catch (IOException ex) {
      throw new LitheJsonException(LitheJsonException.Reason.MALFORMED_JSON, "Malformed JSON", ex);
    }
  }

  private static final class ConverterSerializer extends JsonSerializer<Object> {

    private final Class<?> type;
    private final Function<Object, ?> converter;

    private ConverterSerializer(Class<?> type, Function<Object, ?> converter) {
      this.type = type;
      this.converter = converter;
    }

    @Override
    public void serialize(Object value, JsonGenerator generator, SerializerProvider serializers)
        throws IOException {
      Object converted;
      try {
        converted = converter.apply(value);
      } catch (RuntimeException ex) {
        throw JsonMappingException.from(
            generator, "custom serializer for " + type.getName() + " failed", ex);
      }
      if (converted != null && type.isInstance(converted)) {
        throw JsonMappingException.from(
            generator,
            "custom serializer for " + type.getName() + " returned a value of the same type");
      }
      if (converted == null) {
        generator.writeNull();
        return;
      }
      serializers.defaultSerializeValue(converted, generator);
    }
  }
}
