package io.lithe.json;

import java.lang.reflect.Type;
import java.util.Objects;

/** Thread-safe JSON codec SPI independent of any concrete JSON library. */
public interface JsonCodec {

  /**
   * Encodes a value as UTF-8 JSON bytes. Null values encode as JSON null.
   *
   * @throws LitheJsonException with ENCODE_FAILED on serialization errors
   */
  byte[] encode(Object value) throws LitheJsonException;

  /**
   * Decodes JSON bytes into a target type.
   *
   * @param data non-null JSON bytes
   * @param type non-null target type
   * @throws LitheJsonException with MALFORMED_JSON, TYPE_MISMATCH, UNSUPPORTED_TYPE or
   *     INPUT_TOO_LARGE
   */
  <T> T decode(byte[] data, Type type) throws LitheJsonException;

  /** Convenience overload decoding with a captured type reference. */
  default <T> T decode(byte[] data, TypeRef<T> type) throws LitheJsonException {
    Objects.requireNonNull(type, "type");
    return decode(data, type.type());
  }
}
