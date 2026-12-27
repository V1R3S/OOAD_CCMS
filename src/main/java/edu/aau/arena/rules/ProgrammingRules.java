package edu.aau.arena.rules;

import static edu.aau.ccms.Model.*;

import java.util.*;

final class ProgrammingRules implements CompetitionRules {
  public String explanation() {
    return "Programming contest · Most solved problems wins; ties use lowest penalty (elapsed"
        + " minutes + 20 per wrong attempt). One assigned judge records each official"
        + " result. No code is executed.";
  }

  public void validate(int solved, int minutes, int wrongAttempts) {
    CompetitionRules.range(solved, 10, "Problems solved");
    CompetitionRules.range(minutes, 300, "Elapsed minutes");
    CompetitionRules.range(wrongAttempts, 100, "Wrong attempts");
  }

  public double score(Evaluation e) {
    return e.problemsSolved();
  }

  public String summary(Evaluation e) {
    return e.problemsSolved() + " solved · " + e.elapsedMinutes() + " min · " + e.wrongAttempts() + " wrong";
  }

  @Override
  public int tieBreak(List<Evaluation> values) {
    Evaluation e = values.get(0);
    return e.elapsedMinutes() + 20 * e.wrongAttempts();
  }

  public String detail(List<Evaluation> values) {
    return tieBreak(values) + " penalty min";
  }
}
