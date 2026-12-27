package edu.aau.arena.service;

import static edu.aau.ccms.Model.*;

import edu.aau.arena.model.UserSummary;
import edu.aau.arena.repository.Storage;
import java.io.IOException;
import java.time.*;
import java.util.*;

/** The one entry point for the screens. Each call goes to the service that owns the subject. */
public final class ArenaService {
  private final Workspace data;
  private final AccountService accounts;
  private final TeamService teams;
  private final CompetitionService competitions;
  private final JudgingService judging;
  private final ResultsService results;

  public ArenaService(Storage storage, boolean demo) throws IOException {
    this(storage, demo, Clock.systemDefaultZone());
  }

  public ArenaService(Storage storage, boolean demo, Clock clock) throws IOException {
    data = new Workspace(storage, demo, clock);
    accounts = new AccountService(data);
    teams = new TeamService(data, accounts);
    competitions = new CompetitionService(data, teams);
    judging = new JudgingService(data, teams, competitions);
    results = new ResultsService(data, teams, competitions);
  }

  /** The time every rule uses. The screens ask for it too, so both always agree. */
  public LocalDateTime now() { return data.now(); }
  public List<Audit> audit() { return data.audit(); }

  // Accounts
  public UserSummary login(String email, String password) { return accounts.login(email, password); }
  public void logout() { accounts.logout(); }
  public boolean passwordChangeRequired() { return accounts.passwordChangeRequired(); }
  public UserSummary currentUser() { return accounts.currentUser(); }
  public List<UserSummary> users() { return accounts.users(); }
  public List<UserSummary> judges() { return accounts.judges(); }
  public String userName(String uid) { return accounts.userName(uid); }
  public boolean needsFirstAdministrator() { return accounts.needsFirstAdministrator(); }
  public boolean demoData() { return accounts.demoData(); }
  public UserSummary createFirstAdministrator(String name, String email, String password) {
    return accounts.createFirstAdministrator(name, email, password);
  }
  public UserSummary createUser(String name, String email, Role userRole, String password) {
    return accounts.createUser(name, email, userRole, password);
  }
  public void setTemporaryPassword(String uid, String password) {
    accounts.setTemporaryPassword(uid, password);
  }
  public void changePassword(String oldPassword, String newPassword) {
    accounts.changePassword(oldPassword, newPassword);
  }

  // Teams
  public List<Team> teams() { return teams.teams(); }
  public Team team(String tid) { return teams.team(tid); }
  public Team createTeam(String name) { return teams.createTeam(name); }
  public List<JoinRequest> joinRequests() { return teams.joinRequests(); }
  public void requestToJoin(String tid) { teams.requestToJoin(tid); }
  public void acceptJoinRequest(String requestId) { teams.acceptJoinRequest(requestId); }
  public void declineJoinRequest(String requestId) { teams.declineJoinRequest(requestId); }
  public void transferCaptaincy(String tid, String uid) { teams.transferCaptaincy(tid, uid); }
  public void deleteTeam(String tid) { teams.deleteTeam(tid); }
  public void leaveTeam(String tid) { teams.leaveTeam(tid); }

  // Competitions
  public List<Competition> competitions() { return competitions.competitions(); }
  public List<Registration> registrations(String cid) { return competitions.registrations(cid); }
  public List<Submission> submissions(String cid) { return competitions.submissions(cid); }
  public List<Match> matches(String cid) { return competitions.matches(cid); }
  public Competition competition(String cid) { return competitions.competition(cid); }
  public boolean manages(Competition c) { return competitions.manages(c); }
  public static boolean requiresSubmission(Competition c) { return CompetitionService.requiresSubmission(c); }
  public static String rulesExplanation(Competition c) { return CompetitionService.rulesExplanation(c); }
  public Competition createCompetition(
      String title, String description, Format format, int capacity, int teamSize,
      LocalDateTime deadline, Set<String> judges) {
    return competitions.createCompetition(title, description, format, capacity, teamSize, deadline, judges);
  }
  public Competition createCompetition(
      String title, String description, CompetitionType type, TournamentFormat tournamentFormat,
      int capacity, int teamSize, LocalDateTime deadline, Set<String> judges, int quizMaxPoints) {
    return competitions.createCompetition(title, description, type, tournamentFormat, capacity,
        teamSize, deadline, judges, quizMaxPoints);
  }
  public void editCompetition(
      String cid, String title, String description, Format format, int capacity, int teamSize,
      LocalDateTime deadline, Set<String> judges) {
    competitions.editCompetition(cid, title, description, format, capacity, teamSize, deadline, judges);
  }
  public void editCompetition(
      String cid, String title, String description, CompetitionType type,
      TournamentFormat tournamentFormat, int capacity, int teamSize, LocalDateTime deadline,
      Set<String> judges, int quizMaxPoints) {
    competitions.editCompetition(cid, title, description, type, tournamentFormat, capacity, teamSize,
        deadline, judges, quizMaxPoints);
  }
  public void cancel(String cid) { competitions.cancel(cid); }
  public void extendDeadline(String cid, LocalDateTime deadline) {
    competitions.extendDeadline(cid, deadline);
  }
  public void register(String cid, String tid) { competitions.register(cid, tid); }
  public void withdraw(String cid, String tid) { competitions.withdraw(cid, tid); }
  public void submit(String cid, String tid, String title, String description, String url) {
    competitions.submit(cid, tid, title, description, url);
  }
  public void advance(String cid) { competitions.advance(cid); }

  // Judging
  public List<Evaluation> evaluations(String cid) { return judging.evaluations(cid); }
  public void evaluate(String cid, String tid, int a, int b, int pointsC, String feedback) {
    judging.evaluate(cid, tid, a, b, pointsC, feedback);
  }
  public void recordWinner(String matchId, String winnerId) { judging.recordWinner(matchId, winnerId); }
  public void recordMatchScore(String matchId, int leftScore, int rightScore) {
    judging.recordMatchScore(matchId, leftScore, rightScore);
  }

  // Results
  public List<Standing> standings(String cid) { return results.standings(cid); }
  public String standingsCsv(String cid) { return results.standingsCsv(cid); }
  public byte[] standingsFile(String cid) { return results.standingsFile(cid); }
  public List<LeagueStanding> leagueStandings(String cid) { return results.leagueStandings(cid); }
}
