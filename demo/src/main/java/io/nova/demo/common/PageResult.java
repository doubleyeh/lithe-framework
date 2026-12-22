package io.nova.demo.common;

import java.util.List;

/** 统一分页体 {total, list}，与 mini-mall 完全一致。 */
public record PageResult<T>(long total, List<T> list) {

  public static <T> PageResult<T> of(long total, List<T> list) {
    return new PageResult<>(total, list);
  }

  public static <T> PageResult<T> empty() {
    return new PageResult<>(0L, List.of());
  }
}
