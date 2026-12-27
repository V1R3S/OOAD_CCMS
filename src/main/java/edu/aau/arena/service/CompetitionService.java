package edu.aau.arena.service;

import static edu.aau.arena.service.Workspace.*;
import static edu.aau.ccms.Model.*;

import edu.aau.arena.rules.CompetitionRules;
import edu.aau.arena.rules.TournamentRules;
import java.net.URI;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/** The life of a competition: draft, registration, submissions, phases and cancelling. */
final class CompetitionService {
  private final Workspace data;
  private final TeamService teams;

  CompetitionService(Workspace data, TeamService teams) {
    this.data = data;
    this.teams = teams;
  }

  public List<Competition> competitions() {
    data.account();
    return List.copyOf(data.state().competitions().values());
  }

  public List<Registration> registrations(String cid) {
    competition(cid);
    return data.state().registrations().values().stream()
        .filter(r -> r.competitionId().equals(cid))
        .toList();
  }

  public List<Submission> submissions(String cid) {
    Competition c = competition(cid);
    User user = data.account();
    require(
        manages(c) || c.judgeIds().contains(user.id()) || user.role() == Role.STUDENT,
        "Only assigned judges and competition staff may view submissions.");
    return data.state().submissions().values().stream()
        .filter(s -> s.competitionId().equals(cid))
        .filter(s -> user.role() != Role.STUDENT || competedIn(cid, s.teamId(), user))
        .toList();
  }

  /** Uses the roster of the registration, so later team changes do not affect who sees old results. */
  boolean competedIn(String cid, String tid, User user) {
    return registrations(cid).stream()
        .anyMatch(r -> r.teamId().equals(tid) && r.members().contains(user.id()));
  }

  public List<Match> matches(String cid) {
    competition(cid);
    return data.state().matches().values().stream().filter(m -> m.competitionId().equals(cid)).toList();
  }

  public Competition competition(String cid) {
    data.account();
    Competition c = data.state().competitions().get(cid);
    require(c != null, "Competition does not exist.");
    return c;
  }

  public boolean manages(Competition c) {
    User u = data.account();
    return u.role() == Role.ADMIN || (u.role() == Role.ORGANIZER && c.organizerId().equals(u.id()));
  }

  public static boolean requiresSubmission(Competition c) {
    return c.scored() && CompetitionRules.forCompetition(c).requiresSubmission();
  }

  public static String rulesExplanation(Competition c) {
    if (c.scored())
      return CompetitionRules.forCompetition(c).explanation() + "\n" + CompetitionRules.RANKING;
    String results =
        c.type() == CompetitionType.QUIZ
            ? "Quiz matches: an assigned judge records both teams' points (0–" + c.quizMaxPoints()
                + "). No submissions or automatic question engine. Knockout ties require an external tie-break before entry."
            : "General matches: judges confirm a knockout winner or enter both teams' scores for league fixtures.";
    return results + "\n"
        + TournamentRules.forFormat(c.tournamentFormat()).explanation();
  }

  private void manager(Competition c) {
    require(
        manages(c), "Only the owning organizer or an administrator can manage this competition.");
  }

  public Competition createCompetition(
      String title,
      String description,
      Format format,
      int capacity,
      int teamSize,
      LocalDateTime deadline,
      Set<String> judges) {
    return createCompetition(title, description, legacyType(format), legacyTournament(format),
        capacity, teamSize, deadline, judges, 0);
  }

  public Competition createCompetition(String title, String description, CompetitionType type,
      TournamentFormat tournamentFormat, int capacity, int teamSize, LocalDateTime deadline,
      Set<String> judges, int quizMaxPoints) {
    User owner = data.role(Role.ADMIN, Role.ORGANIZER);
    Competition c =
        validatedCompetition(
            id(), title, description, type, tournamentFormat, owner.id(), capacity, teamSize,
            deadline, judges, quizMaxPoints);
    return data.change(
        "Created competition: " + c.title(),
        () -> {
          data.state().competitions().put(c.id(), c);
          return c;
        });
  }

  public void editCompetition(
      String cid,
      String title,
      String description,
      Format format,
      int capacity,
      int teamSize,
      LocalDateTime deadline,
      Set<String> judges) {
    editCompetition(cid, title, description, legacyType(format), legacyTournament(format),
        capacity, teamSize, deadline, judges, 0);
  }

  public void editCompetition(String cid, String title, String description, CompetitionType type,
      TournamentFormat tournamentFormat, int capacity, int teamSize, LocalDateTime deadline,
      Set<String> judges, int quizMaxPoints) {
    Competition old = competition(cid);
    manager(old);
    require(
        old.phase() == Phase.DRAFT,
        "Rules can only be edited in draft, before registration opens.");
    Competition c =
        validatedCompetition(
            cid,
            title,
            description,
            type,
            tournamentFormat,
            old.organizerId(),
            capacity,
            teamSize,
            deadline,
            judges,
            quizMaxPoints);
    data.change(
        "Updated draft: " + c.title(),
        () -> {
          data.state().competitions().put(cid, c);
          return null;
        });
  }

  public void cancel(String cid) {
    Competition c = competition(cid);
    manager(c);
    require(c.phase() != Phase.CANCELLED, "This competition is already cancelled.");
    require(c.phase().canCancel(), "A competition with published results cannot be cancelled.");
    data.change(
        "Cancelled competition: " + c.title() + " (was " + c.phase() + ")",
        () -> {
          data.state().competitions().put(cid, c.withPhase(Phase.CANCELLED));
          return null;
        });
  }

  /** The only rule that may change after the draft, and only in the teams' favour. */
  public void extendDeadline(String cid, LocalDateTime deadline) {
    Competition c = competition(cid);
    manager(c);
    require(
        c.phase() == Phase.REGISTRATION || c.phase() == Phase.ACTIVE,
        "The deadline can be extended only during registration or while the competition is active.");
    require(deadline != null && deadline.isAfter(data.now()), "The new deadline must be in the future.");
    require(deadline.isAfter(c.deadline()), "The new deadline must be later than the current one.");
    data.change(
        "Extended deadline of " + c.title() + ": " + c.deadline() + " → " + deadline,
        () -> {
          data.state().competitions().put(cid, c.withDeadline(deadline));
          return null;
        });
  }

  private Competition validatedCompetition(
      String cid,
      String title,
      String description,
      CompetitionType type,
      TournamentFormat tournamentFormat,
      String owner,
      int capacity,
      int teamSize,
      LocalDateTime deadline,
      Set<String> judges,
      int quizMaxPoints) {
    require(type != null, "Choose a competition type.");
    require(tournamentFormat != null && type.supports(tournamentFormat),
        "This competition type does not support that tournament format.");
    require(capacity >= 2 && capacity <= 64, "Capacity must be 2–64 teams.");
    require(teamSize >= 1 && teamSize <= 8, "Team size must be 1–8 students.");
    require(
        deadline != null && deadline.isAfter(data.now()), "Submission deadline must be in the future.");
    require(judges != null && !judges.isEmpty(), "Assign at least one judge.");
    for (String uid : judges)
      require(
          data.state().users().containsKey(uid) && data.state().users().get(uid).role() == Role.JUDGE,
          "Assign only judge accounts.");
    if (tournamentFormat != TournamentFormat.SCORE_BASED)
      require(capacity <= 16, "Match tournaments support 2–16 teams; knockout byes are automatic.");
    if (type == CompetitionType.QUIZ)
      require(quizMaxPoints >= 1 && quizMaxPoints <= 10000, "Quiz maximum points must be 1–10,000.");
    return new Competition(
        cid,
        text(title, "Title", 100),
        text(description, "Description", 2000),
        type,
        tournamentFormat,
        Phase.DRAFT,
        owner,
        capacity,
        teamSize,
        deadline,
        judges,
        quizMaxPoints);
  }

  public void register(String cid, String tid) {
    Competition c = competition(cid);
    Team t = teams.team(tid);
    teams.captain(t);
    require(c.phase() == Phase.REGISTRATION, "Registration is not open.");
    require(data.now().isBefore(c.deadline()), "The registration/submission deadline has passed.");
    require(t.members().size() <= c.teamSize(), "This team exceeds the allowed team size.");
    List<Registration> existing = registrations(cid);
    require(existing.size() < c.capacity(), "Competition is full.");
    require(
        existing.stream().noneMatch(r -> r.teamId().equals(tid)), "Team is already registered.");
    require(
        existing.stream()
            .noneMatch(r -> r.members().stream().anyMatch(t.members()::contains)),
        "A member is already registered in another team for this competition.");
    data.change(
        "Registered " + t.name() + " in " + c.title(),
        () -> {
          Registration r = new Registration(id(), cid, tid, t.members(), t.captainId());
          data.state().registrations().put(r.id(), r);
          return null;
        });
  }

  public void withdraw(String cid, String tid) {
    Competition c = competition(cid);
    teams.captain(teams.team(tid));
    require(
        c.phase() == Phase.REGISTRATION, "Withdrawal is allowed only while registration is open.");
    require(registered(cid, tid), "Team is not registered.");
    data.change(
        "Withdrew " + teams.team(tid).name() + " from " + c.title(),
        () -> {
          data.state()
              .registrations()
              .values()
              .removeIf(r -> r.competitionId().equals(cid) && r.teamId().equals(tid));
          return null;
        });
  }

  boolean registered(String cid, String tid) {
    return registrations(cid).stream().anyMatch(r -> r.teamId().equals(tid));
  }

  public void submit(String cid, String tid, String title, String description, String url) {
    Competition c = competition(cid);
    Team t = teams.team(tid);
    teams.captain(t);
    require(requiresSubmission(c), "This competition uses scores or matches, not submissions.");
    require(c.phase() == Phase.ACTIVE, "Submissions are accepted only during the active phase.");
    require(data.now().isBefore(c.deadline()), "The submission deadline has passed.");
    require(registered(cid, tid), "Register the team first.");
    String heading = text(title, "Submission title", 100),
        body = text(description, "Description", 4000),
        link = text(url, "Project URL", 500);
    try {
      URI uri = URI.create(link);
      require(
          Set.of("https", "http").contains(String.valueOf(uri.getScheme()).toLowerCase(Locale.ROOT))
              && uri.getHost() != null
              && uri.getUserInfo() == null,
          "Use a valid HTTP or HTTPS project URL.");
    } catch (IllegalArgumentException e) {
      throw new IllegalArgumentException("Use a valid HTTP or HTTPS project URL.");
    }
    data.change(
        "Submitted work for " + t.name() + " in " + c.title(),
        () -> {
          data.state()
              .submissions()
              .values()
              .removeIf(s -> s.competitionId().equals(cid) && s.teamId().equals(tid));
          Submission s = new Submission(id(), cid, tid, heading, body, link, data.now());
          data.state().submissions().put(s.id(), s);
          return null;
        });
  }

  public void advance(String cid) {
    Competition c = competition(cid);
    manager(c);
    require(c.phase() != Phase.ARCHIVED, "This competition is already archived.");
    require(c.phase() != Phase.CANCELLED, "This competition was cancelled.");
    List<Registration> entries = registrations(cid);
    if (c.phase() == Phase.DRAFT)
      require(
          data.now().isBefore(c.deadline()),
          "Deadline has passed. Edit the draft before opening registration.");
    if (c.phase() == Phase.REGISTRATION) {
      require(entries.size() >= 2, "At least two teams must register before starting.");
      if (!c.scored())
        require(entries.size() <= 16, "Match tournaments support 2–16 teams.");
      else if (requiresSubmission(c))
        require(
            data.now().isBefore(c.deadline()),
            "The submission deadline has passed. Extend it before starting.");
    }
    if (c.phase() == Phase.ACTIVE) {
      if (!c.scored())
        require(TournamentRules.forFormat(c.tournamentFormat()).matchesComplete(matches(cid)), c.tournamentFormat() == TournamentFormat.KNOCKOUT
            ? "Complete every bracket round before certifying results."
            : "Complete every league fixture before certifying results.");
      else if (requiresSubmission(c))
        requireSubmissions(c, entries);
    }
    if (c.phase() == Phase.JUDGING && c.scored()) {
      for (Registration r : entries) {
        if (missedSubmission(c, r.teamId())) continue;
        List<Evaluation> scores = rawEvaluations(cid, r.teamId());
        require(
            !CompetitionRules.forCompetition(c).requiresAllJudges()
                ? scores.size() == 1
                : scores.stream()
                    .map(Evaluation::judgeId)
                    .collect(Collectors.toSet())
                    .containsAll(c.judgeIds()),
            "Complete all required evaluations before publishing results.");
      }
    }
    Phase next = c.phase().next();
    data.change(
        c.title() + ": " + c.phase() + " → " + next,
        () -> {
          if (c.phase() == Phase.REGISTRATION && !c.scored()) {
            require(matches(cid).isEmpty(), "Fixtures already exist for this competition.");
            TournamentRules.forFormat(c.tournamentFormat())
                .start(cid, entries.stream().map(Registration::teamId).toList())
                .forEach(match -> data.state().matches().put(match.id(), match));
          }
          data.state().competitions().put(cid, c.withPhase(next));
          return null;
        });
  }

  /** Before the deadline everybody must submit. After it, one submission is enough to start judging. */
  private void requireSubmissions(Competition c, List<Registration> entries) {
    if (data.now().isBefore(c.deadline()))
      require(
          entries.stream().noneMatch(r -> missedSubmission(c, r.teamId())),
          "Every registered team must submit before judging begins.");
    else
      require(
          entries.stream().anyMatch(r -> !missedSubmission(c, r.teamId())),
          "No team submitted before the deadline. Extend the deadline or cancel the competition.");
  }

  boolean missedSubmission(Competition c, String tid) {
    return requiresSubmission(c)
        && data.state().submissions().values().stream()
            .noneMatch(s -> s.competitionId().equals(c.id()) && s.teamId().equals(tid));
  }

  List<Evaluation> rawEvaluations(String cid, String tid) {
    return data.state().evaluations().values().stream()
        .filter(e -> e.competitionId().equals(cid) && e.teamId().equals(tid))
        .toList();
  }
}
