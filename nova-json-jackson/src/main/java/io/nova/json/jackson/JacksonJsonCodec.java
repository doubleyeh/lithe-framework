package io.nova.json.jackson;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.nova.json.JsonCodec;
import io.nova.json.JsonConfig;
import io.nova.json.NovaJsonException;
import java.io.IOException;
import java.lang.reflect.Type;
import java.util.Objects;

/** Jackson-backed {@link JsonCodec}; exposes no Jackson types in its public API. */
public final class JacksonJsonCodec implements JsonCodec {

  private final ObjectMapper mapper;
  private final long maxInputSize;

  public JacksonJsonCodec(JsonConfig config) {
    Objects.requireNonNull(config, "config");
    this.maxInputSize = config.maxInputSize();
    this.mapper = new ObjectMapper();
    this.mapper.registerModule(new JavaTimeModule());
    this.mapper.disable(
        com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
  }

  @Override
  public byte[] encode(Object value) {
    try {
      return mapper.writeValueAsBytes(value);
    } catch (JsonProcessingException ex) {
      throw new NovaJsonException(
          NovaJsonException.Reason.ENCODE_FAILED, "JSON encoding failed", ex);
    }
  }

  @Override
  public <T> T decode(byte[] data, Type type) {
    Objects.requireNonNull(data, "data");
    Objects.requireNonNull(type, "type");
    if (data.length > maxInputSize) {
      throw new NovaJsonException(
          NovaJsonException.Reason.INPUT_TOO_LARGE,
          "JSON input exceeds maximum size of " + maxInputSize + " bytes");
    }
    if (data.length == 0) {
      throw new NovaJsonException(NovaJsonException.Reason.MALFORMED_JSON, "JSON input is empty");
    }
    JavaType javaType;
    try {
      javaType = mapper.getTypeFactory().constructType(type);
    } catch (IllegalArgumentException ex) {
      throw new NovaJsonException(
          NovaJsonException.Reason.UNSUPPORTED_TYPE, "Unsupported JSON type", ex);
    }
    try {
      return mapper.readValue(data, javaType);
    } catch (MismatchedInputException ex) {
      throw new NovaJsonException(NovaJsonException.Reason.TYPE_MISMATCH, "JSON type mismatch", ex);
    } catch (JsonMappingException ex) {
      throw new NovaJsonException(
          NovaJsonException.Reason.TYPE_MISMATCH, "JSON mapping failed", ex);
    } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
      throw new NovaJsonException(NovaJsonException.Reason.MALFORMED_JSON, "Malformed JSON", ex);
    } catch (IOException ex) {
      throw new NovaJsonException(NovaJsonException.Reason.MALFORMED_JSON, "Malformed JSON", ex);
    }
  }
}
