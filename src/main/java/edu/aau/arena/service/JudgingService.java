package edu.aau.arena.service;

import static edu.aau.arena.service.Workspace.*;
import static edu.aau.ccms.Model.*;

import edu.aau.arena.rules.CompetitionRules;
import edu.aau.arena.rules.TournamentRules;
import java.util.*;

/** Scores and match results, entered by the assigned judges. */
final class JudgingService {
  private final Workspace data;
  private final TeamService teams;
  private final CompetitionService competitions;

  JudgingService(Workspace data, TeamService teams, CompetitionService competitions) {
    this.data = data;
    this.teams = teams;
    this.competitions = competitions;
  }

  public List<Evaluation> evaluations(String cid) {
    Competition c = competitions.competition(cid);
    User user = data.account();
    return data.state().evaluations().values().stream()
        .filter(e -> e.competitionId().equals(cid))
        .filter(
            e ->
                competitions.manages(c)
                    || e.judgeId().equals(user.id())
                    || (c.phase().resultsVisible()
                        && competitions.competedIn(cid, e.teamId(), user)))
        .toList();
  }

  public void evaluate(String cid, String tid, int a, int b, int pointsC, String feedback) {
    Competition c = competitions.competition(cid);
    User judge = data.role(Role.JUDGE);
    require(c.judgeIds().contains(judge.id()), "You are not assigned to this competition.");
    require(c.phase() == Phase.JUDGING, "Scoring is available only during judging.");
    require(c.scored(),
        "Use match results for this tournament format.");
    require(competitions.registered(cid, tid), "Team is not registered.");
    require(
        !competitions.missedSubmission(c, tid),
        "A submission is required before scoring.");
    CompetitionRules rules = CompetitionRules.forCompetition(c);
    rules.validate(a, b, pointsC);
    String note = text(feedback, "Feedback", 1000);
    if (!rules.requiresAllJudges())
      require(
          data.state().evaluations().values().stream()
              .noneMatch(
                  e ->
                      e.competitionId().equals(cid)
                          && e.teamId().equals(tid)
                          && !e.judgeId().equals(judge.id())),
          "Another judge already owns this official result.");
    data.change(
        "Scored " + teams.team(tid).name() + " in " + c.title(),
        () -> {
          data.state()
              .evaluations()
              .values()
              .removeIf(
                  e ->
                      e.competitionId().equals(cid)
                          && e.teamId().equals(tid)
                          && e.judgeId().equals(judge.id()));
          Evaluation e = new Evaluation(id(), cid, tid, judge.id(), a, b, pointsC, note);
          data.state().evaluations().put(e.id(), e);
          return null;
        });
  }

  public void recordWinner(String matchId, String winnerId) {
    Match match = pendingMatch(matchId);
    Competition c = competitions.competition(match.competitionId());
    require(c.type() == CompetitionType.MATCH && c.tournamentFormat() == TournamentFormat.KNOCKOUT,
        "Record both teams' scores for quiz or league matches.");
    require(
        winnerId != null
            && (winnerId.equals(match.leftTeamId()) || winnerId.equals(match.rightTeamId())),
        "Winner must be one of the two teams in this match.");
    saveMatchResult(c, match.winner(winnerId), "Recorded bracket winner: " + teams.team(winnerId).name());
  }

  public void recordMatchScore(String matchId, int leftScore, int rightScore) {
    Match match = pendingMatch(matchId);
    Competition c = competitions.competition(match.competitionId());
    require(c.tournamentFormat() == TournamentFormat.ROUND_ROBIN || c.type() == CompetitionType.QUIZ,
        "Choose the confirmed winner for this general knockout match.");
    int maximum = c.type() == CompetitionType.QUIZ ? c.quizMaxPoints() : 10000;
    CompetitionRules.range(leftScore, maximum, "Left team score");
    CompetitionRules.range(rightScore, maximum, "Right team score");
    require(c.tournamentFormat() != TournamentFormat.KNOCKOUT || leftScore != rightScore,
        "A knockout match cannot end in a draw. Complete a tie-break outside Arena, then enter the final scores.");
    saveMatchResult(c, match.result(leftScore, rightScore),
        "Recorded match: " + teams.team(match.leftTeamId()).name() + " " + leftScore + "–" + rightScore
            + " " + teams.team(match.rightTeamId()).name());
  }

  private Match pendingMatch(String matchId) {
    Match match = data.state().matches().get(matchId);
    require(match != null, "Match does not exist.");
    Competition c = competitions.competition(match.competitionId());
    User judge = data.role(Role.JUDGE);
    require(c.judgeIds().contains(judge.id()), "You are not assigned to this competition.");
    require(!c.scored(), "This competition has no fixtures.");
    require(c.phase() == Phase.ACTIVE, "Matches can only be decided while the competition is active.");
    require(!match.decided() && !match.bye(), "This match is already final.");
    return match;
  }

  private void saveMatchResult(Competition c, Match result, String action) {
    data.change(action, () -> {
      data.state().matches().put(result.id(), result);
      TournamentRules.forFormat(c.tournamentFormat()).nextRound(c.id(), competitions.matches(c.id()))
          .forEach(next -> data.state().matches().put(next.id(), next));
      return null;
    });
  }
}
