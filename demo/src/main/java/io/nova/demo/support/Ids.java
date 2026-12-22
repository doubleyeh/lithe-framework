package io.nova.demo.support;

import java.util.concurrent.atomic.AtomicLong;

/** 雪花风格 ID：时间戳 + 进程内序号，保证单机内递增且不为固定小整数。 */
public final class Ids {

  private static final long EPOCH = 1735689600000L; // 2025-01-01
  private static final AtomicLong SEQ = new AtomicLong();

  private Ids() {}

  public static long next() {
    long ts = System.currentTimeMillis() - EPOCH;
    long seq = SEQ.updateAndGet(v -> v + 1) & 0xFFFFF;
    return (ts << 20) | seq;
  }
}
