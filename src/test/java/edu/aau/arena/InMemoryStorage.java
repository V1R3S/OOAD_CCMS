package edu.aau.arena;

import edu.aau.arena.repository.*;
import edu.aau.ccms.Model.State;
import java.io.IOException;

/** Keeps the state without any file, so a test can check rules and rollback alone. */
final class InMemoryStorage implements Storage {
  private State saved;
  boolean broken;

  @Override public State load() throws IOException { return saved == null ? null : copy(saved); }

  @Override public void save(State state) throws IOException {
    if (broken) throw new IOException("The storage is broken.");
    saved = copy(state);
  }

  @Override public State copy(State state) throws IOException {
    try { return Repository.decode(Repository.encode(state)); }
    catch (ClassNotFoundException e) { throw new IOException(e); }
  }
}
