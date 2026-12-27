package edu.aau.arena.rules;

import static edu.aau.ccms.Model.*;

import java.util.*;
import java.util.function.Function;

/** How judges score a team and how those scores become a ranking. Matches follow TournamentRules. */
public interface CompetitionRules {
  String RANKING =
      "Score-based ranking. Complete the required submissions and official reviews before"
          + " publication. Equal results share a rank.";

  String explanation();

  void validate(int a, int b, int c);

  double score(Evaluation evaluation);

  String detail(List<Evaluation> evaluations);

  /** One review in words, for example "8 solved · 180 min · 2 wrong". */
  String summary(Evaluation evaluation);

  /** Decides between equal scores, the lower value wins. By default nothing does and teams share the rank. */
  default int tieBreak(List<Evaluation> evaluations) { return 0; }

  default boolean requiresSubmission() { return true; }

  default boolean requiresAllJudges() { return false; }

  /** Ranks the evaluated teams. The name only decides the order on screen. */
  default List<Standing> standings(
      Map<String, List<Evaluation>> evaluationsByTeam, Function<String, String> teamName) {
    record Result(String teamId, String team, double score, int tieBreak, String detail) {
      // Averages can differ in the last digits, so they are compared as millionths.
      long comparableScore() { return Math.round(score * 1_000_000); }
    }
    Comparator<Result> byResult =
        Comparator.comparingLong(Result::comparableScore)
            .reversed()
            .thenComparingInt(Result::tieBreak);
    List<Result> results =
        evaluationsByTeam.entrySet().stream()
            .map(
                e ->
                    new Result(
                        e.getKey(),
                        teamName.apply(e.getKey()),
                        e.getValue().stream().mapToDouble(this::score).average().orElse(0),
                        tieBreak(e.getValue()),
                        detail(e.getValue())))
            .sorted(byResult.thenComparing(Result::team))
            .toList();
    List<Standing> ranked = new ArrayList<>();
    int rank = 0;
    for (int i = 0; i < results.size(); i++) {
      Result r = results.get(i);
      if (i == 0 || byResult.compare(results.get(i - 1), r) != 0) rank = i + 1;
      ranked.add(new Standing(rank, r.teamId(), r.team(), r.score(), r.detail()));
    }
    return ranked;
  }

  static CompetitionRules forCompetition(Competition competition) {
    if (!competition.scored())
      throw new IllegalArgumentException("Match competitions have no scores to rank.");
    return switch (competition.type()) {
      case PROJECT -> new ProjectRules();
      case PROGRAMMING -> new ProgrammingRules();
      case QUIZ -> new QuizRules(competition.quizMaxPoints());
      case MATCH -> throw new IllegalArgumentException("Match competitions have no scores to rank.");
    };
  }

  /** Legacy adapter: all new application code selects by competition. */
  static CompetitionRules forFormat(Format format) {
    return switch (format) {
      case PROJECT -> new ProjectRules();
      case PROGRAMMING -> new ProgrammingRules();
      case KNOCKOUT -> throw new IllegalArgumentException("Match competitions have no scores to rank.");
    };
  }

  static void range(int value, int max, String name) {
    if (value < 0 || value > max)
      throw new IllegalArgumentException(name + " must be between 0 and " + max + ".");
  }
}
