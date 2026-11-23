package deskpost.config;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RateGateTest {

  @Test
  void blocksAfterTheLimitUntilTheWindowMoves() {
    RateGate gate = new RateGate(2, 1_000);
    assertTrue(gate.allow(0));
    assertTrue(gate.allow(10));
    assertFalse(gate.allow(20));
    assertTrue(gate.allow(1_100));
  }
}
