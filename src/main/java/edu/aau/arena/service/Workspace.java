package edu.aau.arena.service;

import static edu.aau.ccms.Model.*;

import edu.aau.arena.repository.Storage;
import java.io.IOException;
import java.time.*;
import java.util.*;
import java.util.function.Supplier;

/** What all services share: the state, who is signed in, and the one way to change and save data. */
final class Workspace {
  private final Storage storage;
  private final Clock clock;
  private State state;
  private String session;

  Workspace(Storage storage, boolean demo, Clock clock) throws IOException {
    this.storage = storage;
    this.clock = clock;
    state = storage.load();
    boolean changed = state == null;
    if (state == null) state = new State();
    if (demo && state.users().isEmpty()) {
      DemoData.populate(state, now());
      changed = true;
    }
    if (changed) storage.save(state);
  }

  /** Ask again after every change: a failed change puts back an older copy. */
  State state() {
    return state;
  }

  LocalDateTime now() {
    return LocalDateTime.now(clock);
  }

  void signIn(String userId) {
    session = userId;
  }

  void signOut() {
    session = null;
  }

  User signedIn() {
    User user = state.users().get(session);
    if (user == null) throw new IllegalArgumentException("Sign in to continue.");
    return user;
  }

  /** Every operation asks for this account, so a temporary password opens nothing. */
  User account() {
    User user = signedIn();
    require(!user.temporaryPassword(), "Choose a new password first.");
    return user;
  }

  User role(Role... roles) {
    User user = account();
    require(Arrays.asList(roles).contains(user.role()), "Your role cannot perform this action.");
    return user;
  }

  List<Audit> audit() {
    role(Role.ADMIN, Role.ORGANIZER);
    return List.copyOf(state.audit());
  }

  /** Runs a change, records it and saves. If anything fails, the old state comes back. */
  <T> T change(String action, Supplier<T> operation) {
    State backup;
    try {
      backup = storage.copy(state);
    } catch (IOException e) {
      throw new IllegalStateException("Cannot prepare a safe update.", e);
    }
    try {
      T result = operation.get();
      state.audit().add(new Audit(now(), account().name(), action));
      if (state.audit().size() > 2000) state.audit().remove(0);
      storage.save(state);
      return result;
    } catch (Exception failure) {
      state = backup;
      if (failure instanceof RuntimeException runtime) throw runtime;
      throw new IllegalStateException(
          "The update could not be saved; no changes were applied.", failure);
    }
  }

  static String id() {
    return UUID.randomUUID().toString();
  }

  static String text(String value, String label, int max) {
    if (value == null || value.isBlank() || value.strip().length() > max)
      throw new IllegalArgumentException(label + " is required (maximum " + max + " characters).");
    return value.strip();
  }

  static void require(boolean condition, String message) {
    if (!condition) throw new IllegalArgumentException(message);
  }
}
