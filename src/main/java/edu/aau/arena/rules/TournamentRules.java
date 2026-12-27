package edu.aau.arena.rules;

import static edu.aau.ccms.Model.*;
import java.util.*;
import java.util.function.Function;

/** How matches are drawn up and decided. Scored competitions follow CompetitionRules. */
public interface TournamentRules {
  String explanation();
  List<Match> start(String competitionId, List<String> teamIds);
  List<Match> nextRound(String competitionId, List<Match> matches);
  boolean matchesComplete(List<Match> matches);

  List<Standing> standings(List<String> teams, List<Match> matches, Function<String, String> teamName);

  static TournamentRules forFormat(TournamentFormat format) {
    return switch (format) {
      case SCORE_BASED -> throw new IllegalArgumentException("Score-based competitions have no matches.");
      case KNOCKOUT -> new KnockoutTournamentRules();
      case ROUND_ROBIN -> new RoundRobinRules();
    };
  }

  static void validateEntrants(List<String> teams) {
    if (teams.size() < 2 || teams.size() > 16 || teams.stream().anyMatch(Objects::isNull)
        || new HashSet<>(teams).size() != teams.size())
      throw new IllegalArgumentException("Match tournaments need 2–16 distinct teams.");
  }

  static Match match(String cid, int round, String left, String right) {
    return new Match(UUID.randomUUID().toString(), cid, round, left, right, right == null ? left : null);
  }
}
