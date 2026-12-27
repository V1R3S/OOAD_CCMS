package edu.aau.arena.service;

import static edu.aau.arena.service.Workspace.*;
import static edu.aau.ccms.Model.*;

import edu.aau.arena.rules.CompetitionRules;
import edu.aau.arena.rules.RoundRobinRules;
import edu.aau.arena.rules.TournamentRules;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Standings and their CSV export. */
final class ResultsService {
  private final Workspace data;
  private final TeamService teams;
  private final CompetitionService competitions;

  ResultsService(Workspace data, TeamService teams, CompetitionService competitions) {
    this.data = data;
    this.teams = teams;
    this.competitions = competitions;
  }

  /** Managers may preview results before publication. A cancelled competition never has any. */
  private void requireResults(Competition c) {
    require(c.phase() != Phase.CANCELLED, "A cancelled competition has no results.");
    require(
        c.phase().resultsVisible() || competitions.manages(c),
        "Results are released when the organizer publishes them.");
  }

  public List<Standing> standings(String cid) {
    Competition c = competitions.competition(cid);
    requireResults(c);
    List<String> entrants = competitions.registrations(cid).stream().map(Registration::teamId).toList();
    if (!c.scored())
      return TournamentRules.forFormat(c.tournamentFormat())
          .standings(entrants, competitions.matches(cid), tid -> teams.team(tid).name());
    Map<String, List<Evaluation>> evaluated = new LinkedHashMap<>();
    for (String tid : entrants) {
      List<Evaluation> scores = competitions.rawEvaluations(cid, tid);
      if (!scores.isEmpty()) evaluated.put(tid, scores);
    }
    List<Standing> ranked =
        new ArrayList<>(
            CompetitionRules.forCompetition(c).standings(evaluated, tid -> teams.team(tid).name()));
    if (c.phase().submissionsClosed())
      entrants.stream()
          .filter(tid -> competitions.missedSubmission(c, tid))
          .map(tid -> Standing.withoutSubmission(tid, teams.team(tid).name()))
          .sorted(Comparator.comparing(Standing::team))
          .forEach(ranked::add);
    return ranked;
  }

  public String standingsCsv(String cid) {
    if (competitions.competition(cid).tournamentFormat() == TournamentFormat.ROUND_ROBIN) {
      StringBuilder csv = new StringBuilder("Rank,Team,Played,Wins,Draws,Losses,Scored,Conceded,Difference,Points\r\n");
      for (LeagueStanding s : leagueStandings(cid))
        csv.append(s.rank()).append(',').append(csv(s.team())).append(',').append(s.played())
            .append(',').append(s.won()).append(',').append(s.drawn()).append(',').append(s.lost())
            .append(',').append(s.scored()).append(',').append(s.conceded()).append(',')
            .append(s.difference()).append(',').append(s.points()).append("\r\n");
      return csv.toString();
    }
    StringBuilder out = new StringBuilder("Rank,Team,Score,Details\r\n");
    for (Standing s : standings(cid))
      out.append(s.ranked() ? s.rank() : "")
          .append(',')
          .append(csv(s.team()))
          .append(',')
          .append(s.ranked() ? String.format(Locale.ROOT, "%.2f", s.score()) : "")
          .append(',')
          .append(csv(s.detail()))
          .append("\r\n");
    return out.toString();
  }

  /** The CSV as a file. Excel needs the leading byte order mark to recognise UTF-8. */
  public byte[] standingsFile(String cid) {
    return ("\uFEFF" + standingsCsv(cid)).getBytes(StandardCharsets.UTF_8);
  }

  public List<LeagueStanding> leagueStandings(String cid) {
    Competition c = competitions.competition(cid);
    require(c.tournamentFormat() == TournamentFormat.ROUND_ROBIN, "This is not a league competition.");
    requireResults(c);
    return new RoundRobinRules().table(competitions.registrations(cid).stream().map(Registration::teamId).toList(),
        competitions.matches(cid), tid -> teams.team(tid).name());
  }

  private static String csv(String value) {
    String safe =
        !value.isEmpty() && "=+@-\t\r".indexOf(value.charAt(0)) >= 0 ? "'" + value : value;
    return '"' + safe.replace("\"", "\"\"") + '"';
  }
}
