package edu.aau.arena.rules;

import static edu.aau.ccms.Model.*;
import java.util.List;

final class QuizRules implements CompetitionRules {
  private final int maximum;

  QuizRules(int maximum) { this.maximum = maximum; }

  public String explanation() {
    return "Quiz / academic competition · Award 0–" + maximum
        + " points (one point per correct answer, or an announced points rubric). "
        + "Ranking events use one official result per team; equal scores share a rank. "
        + "Match events use the selected tournament rules. Questions are administered outside Arena.";
  }

  public boolean requiresSubmission() { return false; }

  public void validate(int points, int unusedB, int unusedC) {
    CompetitionRules.range(points, maximum, "Quiz points");
    if (unusedB != 0 || unusedC != 0) throw new IllegalArgumentException("Quiz scoring uses only awarded points.");
  }

  public double score(Evaluation evaluation) { return evaluation.quizPoints(); }
  public String summary(Evaluation evaluation) { return evaluation.quizPoints() + " / " + maximum + " points"; }
  public String detail(List<Evaluation> evaluations) { return "Points / " + maximum; }
}
