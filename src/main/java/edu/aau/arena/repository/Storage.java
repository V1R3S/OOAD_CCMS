package edu.aau.arena.repository;

import static edu.aau.ccms.Model.*;

import java.io.IOException;

/** Where the application keeps its state. The service does not know that Repository uses a file. */
public interface Storage {
  /** Returns null if nothing was saved yet. */
  State load() throws IOException;

  /** Saves everything, or throws and leaves the previous save untouched. */
  void save(State state) throws IOException;

  /** An independent copy, which the service puts back if a change fails. */
  State copy(State state) throws IOException;
}
