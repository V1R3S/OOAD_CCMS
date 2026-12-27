package edu.aau.arena;

import static org.junit.jupiter.api.Assertions.*;

import edu.aau.arena.service.ArenaService;
import java.util.Locale;
import org.junit.jupiter.api.function.Executable;

/** What all test classes share. */
final class TestSupport {
  static final String PASSWORD = "Campus@2026";

  private TestSupport() {}

  static void as(ArenaService service, String account) {
    service.login(account + "@campus.test", PASSWORD);
  }

  /** The action must be refused with a message that contains the fragment. */
  static void rejects(String fragment, Executable action) {
    RuntimeException error = assertThrows(RuntimeException.class, action, "Expected rejection: " + fragment);
    assertTrue(error instanceof IllegalArgumentException || error instanceof IllegalStateException,
        "Not a refusal: " + error);
    assertTrue(error.getMessage().toLowerCase(Locale.ROOT).contains(fragment.toLowerCase(Locale.ROOT)),
        "Expected '" + fragment + "', got: " + error);
  }
}
