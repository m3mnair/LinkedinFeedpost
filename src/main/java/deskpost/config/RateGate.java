package deskpost.config;

import java.util.ArrayDeque;

/** Fixed-window counter for mutating requests. */
public final class RateGate {

  private final int limit;
  private final long windowMillis;
  private final ArrayDeque<Long> hits = new ArrayDeque<>();

  public RateGate(int limit, long windowMillis) {
    this.limit = limit;
    this.windowMillis = windowMillis;
  }

  public synchronized boolean allow(long now) {
    long cutoff = now - windowMillis;
    while (!hits.isEmpty() && hits.peekFirst() < cutoff) {
      hits.removeFirst();
    }
    if (hits.size() >= limit) {
      return false;
    }
    hits.addLast(now);
    return true;
  }
}
