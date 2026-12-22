package io.nova.demo.support;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.nova.json.JsonCodec;
import io.nova.json.NovaJsonException;
import java.io.IOException;
import java.lang.reflect.Type;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** JSON 编解码：与 mini-mall 一致，Long 序列化为字符串，日期格式 yyyy-MM-dd HH:mm:ss。 */
public final class WebJsonCodec implements JsonCodec {

  private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");

  private final ObjectMapper mapper;

  public WebJsonCodec() {
    mapper = new ObjectMapper();
    mapper.registerModule(new JavaTimeModule());
    mapper.disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    SimpleModule module = new SimpleModule();
    module.addSerializer(Long.class, new ToStringSerializer());
    module.addSerializer(long.class, new ToStringSerializer());
    module.addSerializer(LocalDateTime.class,
        new JsonSerializer<LocalDateTime>() {
          @Override
          public void serialize(LocalDateTime value, JsonGenerator gen, SerializerProvider p)
              throws IOException {
            gen.writeString(value.format(DATE_TIME));
          }
        });
    module.addSerializer(LocalDate.class,
        new JsonSerializer<LocalDate>() {
          @Override
          public void serialize(LocalDate value, JsonGenerator gen, SerializerProvider p)
              throws IOException {
            gen.writeString(value.format(DATE));
          }
        });
    mapper.registerModule(module);
  }

  @Override
  public byte[] encode(Object value) throws NovaJsonException {
    try {
      return mapper.writeValueAsBytes(value);
    } catch (IOException ex) {
      throw new NovaJsonException(NovaJsonException.Reason.ENCODE_FAILED, "JSON encoding failed", ex);
    }
  }

  @Override
  public <T> T decode(byte[] data, Type type) throws NovaJsonException {
    try {
      JavaType javaType = mapper.getTypeFactory().constructType(type);
      return mapper.readValue(data, javaType);
    } catch (IOException ex) {
      throw new NovaJsonException(NovaJsonException.Reason.MALFORMED_JSON, "JSON decode failed", ex);
    }
  }

  private static final class ToStringSerializer extends JsonSerializer<Object> {
    @Override
    public void serialize(Object value, JsonGenerator gen, SerializerProvider serializers)
        throws IOException {
      gen.writeString(String.valueOf(value));
    }
  }
}
