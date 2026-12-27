package edu.aau.arena.service;

import static edu.aau.ccms.Model.*;

import edu.aau.arena.model.UserSummary;
import edu.aau.arena.repository.Repository;
import edu.aau.arena.rules.CompetitionRules;
import edu.aau.arena.rules.TournamentRules;
import edu.aau.arena.rules.RoundRobinRules;
import edu.aau.arena.util.Passwords;
import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.function.Supplier;
import java.util.stream.*;

/** Application facade: authorization, invariants, workflow, and durable transactions. */
public final class ArenaService {
  private State state;
  private final Repository repository;
  private final Clock clock;
  private String session;

  public ArenaService(Repository repository, boolean demo) throws IOException {
    this(repository, demo, Clock.systemDefaultZone());
  }

  public ArenaService(Repository repository, boolean demo, Clock clock) throws IOException {
    this.repository = repository;
    this.clock = clock;
    state = repository.load();
    boolean changed = state == null;
    if (state == null) state = new State();
    if (demo && needsFirstAdministrator()) {
      DemoData.populate(state, now());
      changed = true;
    }
    if (changed) repository.save(state);
  }

  /** The time every rule uses. The screens ask for it too, so both always agree. */
  public LocalDateTime now() {
    return LocalDateTime.now(clock);
  }

  private static String id() {
    return UUID.randomUUID().toString();
  }

  private static String text(String value, String label, int max) {
    if (value == null || value.isBlank() || value.strip().length() > max)
      throw new IllegalArgumentException(label + " is required (maximum " + max + " characters).");
    return value.strip();
  }

  private static void require(boolean condition, String message) {
    if (!condition) throw new IllegalArgumentException(message);
  }

  public UserSummary login(String email, String password) {
    session = null;
    require(email != null && password != null, "Email or password is incorrect.");
    User user =
        state.users().values().stream()
            .filter(u -> u.email().equalsIgnoreCase(email.strip()))
            .findFirst()
            .orElse(null);
    if (user == null || !Passwords.verify(password, user.password()))
      throw new IllegalArgumentException("Email or password is incorrect.");
    session = user.id();
    return summary(user);
  }

  public void logout() {
    session = null;
  }

  private User signedIn() {
    User user = state.users().get(session);
    if (user == null) throw new IllegalArgumentException("Sign in to continue.");
    return user;
  }

  /** Every operation asks for this account, so a temporary password opens nothing. */
  private User currentAccount() {
    User user = signedIn();
    require(!user.temporaryPassword(), "Choose a new password first.");
    return user;
  }

  public boolean passwordChangeRequired() {
    return signedIn().temporaryPassword();
  }

  private User role(Role... roles) {
    User user = currentAccount();
    require(Arrays.asList(roles).contains(user.role()), "Your role cannot perform this action.");
    return user;
  }

  private static UserSummary summary(User u) {
    return new UserSummary(u.id(), u.name(), u.email(), u.role());
  }

  public UserSummary currentUser() {
    return summary(currentAccount());
  }

  public List<UserSummary> users() {
    role(Role.ADMIN);
    return state.users().values().stream().map(ArenaService::summary).toList();
  }

  public List<UserSummary> judges() {
    role(Role.ADMIN, Role.ORGANIZER);
    return state.users().values().stream()
        .filter(u -> u.role() == Role.JUDGE)
        .map(ArenaService::summary)
        .toList();
  }

  public List<Team> teams() {
    currentUser();
    return state.teams().values().stream().filter(t -> !t.closed()).toList();
  }

  public List<Competition> competitions() {
    currentUser();
    return List.copyOf(state.competitions().values());
  }

  public List<Audit> audit() {
    role(Role.ADMIN, Role.ORGANIZER);
    return List.copyOf(state.audit());
  }

  public List<Registration> registrations(String cid) {
    competition(cid);
    return state.registrations().values().stream()
        .filter(r -> r.competitionId().equals(cid))
        .toList();
  }

  public List<Submission> submissions(String cid) {
    Competition c = competition(cid);
    User user = currentAccount();
    require(
        manages(c) || c.judgeIds().contains(user.id()) || user.role() == Role.STUDENT,
        "Only assigned judges and competition staff may view submissions.");
    return state.submissions().values().stream()
        .filter(s -> s.competitionId().equals(cid))
        .filter(s -> user.role() != Role.STUDENT || competedIn(cid, s.teamId(), user))
        .toList();
  }

  public List<Evaluation> evaluations(String cid) {
    Competition c = competition(cid);
    User user = currentAccount();
    return state.evaluations().values().stream()
        .filter(e -> e.competitionId().equals(cid))
        .filter(
            e ->
                manages(c)
                    || e.judgeId().equals(user.id())
                    || (c.phase().resultsVisible()
                        && competedIn(cid, e.teamId(), user)))
        .toList();
  }

  /** Uses the roster of the registration, so later team changes do not affect who sees old results. */
  private boolean competedIn(String cid, String tid, User user) {
    return registrations(cid).stream()
        .anyMatch(r -> r.teamId().equals(tid) && r.members().contains(user.id()));
  }

  public List<Match> matches(String cid) {
    competition(cid);
    return state.matches().values().stream().filter(m -> m.competitionId().equals(cid)).toList();
  }

  public Competition competition(String cid) {
    currentUser();
    Competition c = state.competitions().get(cid);
    require(c != null, "Competition does not exist.");
    return c;
  }

  public Team team(String tid) {
    currentUser();
    Team t = state.teams().get(tid);
    require(t != null, "Team does not exist.");
    return t;
  }

  public String userName(String uid) {
    currentUser();
    User u = state.users().get(uid);
    return u == null ? "Unknown" : u.name();
  }

  public boolean manages(Competition c) {
    User u = currentAccount();
    return u.role() == Role.ADMIN || (u.role() == Role.ORGANIZER && c.organizerId().equals(u.id()));
  }

  public static boolean requiresSubmission(Competition c) {
    return c.tournamentFormat() == TournamentFormat.SCORE_BASED
        && CompetitionRules.forCompetition(c).requiresSubmission();
  }

  public static String rulesExplanation(Competition c) {
    String scoring = c.tournamentFormat() == TournamentFormat.SCORE_BASED
        ? CompetitionRules.forCompetition(c).explanation()
        : c.type() == CompetitionType.QUIZ
            ? "Quiz matches: an assigned judge records both teams' points (0–" + c.quizMaxPoints()
                + "). No submissions or automatic question engine. Knockout ties require an external tie-break before entry."
            : "General matches: judges confirm a knockout winner or enter both teams' scores for league fixtures.";
    return scoring + "\n"
        + TournamentRules.forFormat(c.tournamentFormat()).explanation();
  }

  private void manager(Competition c) {
    require(
        manages(c), "Only the owning organizer or an administrator can manage this competition.");
  }

  private void captain(Team t) {
    requireOpen(t);
    require(
        t.captainId().equals(currentUser().id()), "Only the team captain can perform this action.");
  }

  private <T> T change(String action, Supplier<T> operation) {
    byte[] backup;
    try {
      backup = Repository.encode(state);
    } catch (IOException e) {
      throw new IllegalStateException("Cannot prepare a safe update.", e);
    }
    try {
      T result = operation.get();
      state.audit().add(new Audit(now(), currentUser().name(), action));
      if (state.audit().size() > 2000) state.audit().remove(0);
      repository.save(state);
      return result;
    } catch (Exception failure) {
      try {
        state = Repository.decode(backup);
      } catch (Exception restore) {
        throw new IllegalStateException("Cannot restore the in-memory transaction.", restore);
      }
      if (failure instanceof RuntimeException runtime) throw runtime;
      throw new IllegalStateException(
          "The update could not be saved; no changes were applied.", failure);
    }
  }

  /** True for an unused data file. Whoever sets Arena up becomes the administrator. */
  public boolean needsFirstAdministrator() {
    return state.users().isEmpty();
  }

  /** True if the file holds the fictional accounts, whose password is public. */
  public boolean demoData() {
    return DemoData.isIn(state);
  }

  public UserSummary createFirstAdministrator(String name, String email, String password) {
    require(needsFirstAdministrator(), "An administrator already exists.");
    User u = newUser(name, email, Role.ADMIN, password);
    return change(
        "Created the first administrator: " + u.name(),
        () -> {
          state.users().put(u.id(), u);
          session = u.id();
          return summary(u);
        });
  }

  public UserSummary createUser(String name, String email, Role userRole, String password) {
    role(Role.ADMIN);
    User u = newUser(name, email, userRole, password);
    return change(
        "Created " + userRole + " account: " + u.name(),
        () -> {
          state.users().put(u.id(), u);
          return summary(u);
        });
  }

  private User newUser(String name, String email, Role userRole, String password) {
    String n = text(name, "Name", 80), e = text(email, "Email", 120).toLowerCase(Locale.ROOT);
    require(e.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+"), "Enter a valid email address.");
    require(
        state.users().values().stream().noneMatch(u -> u.email().equalsIgnoreCase(e)),
        "Email is already registered.");
    require(userRole != null, "Choose an account role.");
    return new User(id(), n, e, userRole, Passwords.hash(password));
  }

  public void setTemporaryPassword(String uid, String password) {
    User admin = role(Role.ADMIN);
    User u = state.users().get(uid);
    require(u != null, "Account does not exist.");
    require(!u.id().equals(admin.id()), "Use Change password for your own account.");
    String hash = Passwords.hash(password);
    change(
        "Set a temporary password for: " + u.name(),
        () -> state.users().put(uid, u.withPassword(hash, true)));
  }

  public void changePassword(String oldPassword, String newPassword) {
    User u = signedIn();
    require(Passwords.verify(oldPassword, u.password()), "Current password is incorrect.");
    require(
        !u.temporaryPassword() || !oldPassword.equals(newPassword),
        "Choose a password that is different from the temporary one.");
    String hash = Passwords.hash(newPassword);
    change(
        "Changed own password",
        () -> state.users().put(u.id(), u.withPassword(hash, false)));
  }

  public Team createTeam(String name) {
    User u = role(Role.STUDENT);
    String n = text(name, "Team name", 60);
    require(
        teams().stream().noneMatch(t -> t.name().equalsIgnoreCase(n)),
        "That team name is already in use.");
    return change(
        "Created team: " + n,
        () -> {
          Team t = new Team(id(), n, u.id(), List.of(u.id()));
          state.teams().put(t.id(), t);
          return t;
        });
  }

  private static void requireOpen(Team t) {
    require(!t.closed(), "This team was deleted.");
  }

  private boolean finished(Registration r) {
    return state.competitions().get(r.competitionId()).phase().finished();
  }

  private void requireUnlockedRoster(String tid) {
    requireOpen(team(tid));
    require(
        state.registrations().values().stream()
            .filter(r -> r.teamId().equals(tid))
            .allMatch(this::finished),
        "This roster is locked until every competition the team is registered in is archived or cancelled.");
  }

  /** The user's own requests and, for a captain, the requests that wait for a decision. */
  public List<JoinRequest> joinRequests() {
    String uid = currentUser().id();
    return state.joinRequests().values().stream()
        .filter(r -> r.studentId().equals(uid) || team(r.teamId()).captainId().equals(uid))
        .toList();
  }

  public void requestToJoin(String tid) {
    User u = role(Role.STUDENT);
    Team t = team(tid);
    require(!t.members().contains(u.id()), "You already belong to this team.");
    requireUnlockedRoster(tid);
    requireFreePlace(t);
    require(
        state.joinRequests().values().stream()
            .noneMatch(r -> r.teamId().equals(tid) && r.studentId().equals(u.id())),
        "You already asked to join this team.");
    change(
        "Asked to join team: " + t.name(),
        () -> {
          JoinRequest r = new JoinRequest(id(), tid, u.id());
          state.joinRequests().put(r.id(), r);
          return null;
        });
  }

  public void acceptJoinRequest(String requestId) {
    JoinRequest r = joinRequest(requestId);
    Team t = team(r.teamId());
    captain(t);
    requireUnlockedRoster(t.id());
    requireFreePlace(t);
    change(
        "Accepted " + userName(r.studentId()) + " into team: " + t.name(),
        () -> {
          state.joinRequests().remove(requestId);
          state.teams().put(t.id(), t.withMember(r.studentId()));
          return null;
        });
  }

  public void declineJoinRequest(String requestId) {
    JoinRequest r = joinRequest(requestId);
    Team t = team(r.teamId());
    captain(t);
    change(
        "Declined " + userName(r.studentId()) + " for team: " + t.name(),
        () -> state.joinRequests().remove(requestId));
  }

  private JoinRequest joinRequest(String requestId) {
    JoinRequest r = state.joinRequests().get(requestId);
    require(r != null, "This request is no longer open.");
    return r;
  }

  private static void requireFreePlace(Team t) {
    require(t.members().size() < 8, "A team can have at most eight members.");
  }

  /** Allowed during a competition, because the roster stays the same. Finished events keep the old captain. */
  public void transferCaptaincy(String tid, String uid) {
    Team t = team(tid);
    captain(t);
    require(
        t.members().contains(uid) && !uid.equals(t.captainId()),
        "Choose another member of the team as the new captain.");
    change(
        "Made " + userName(uid) + " captain of team: " + t.name(),
        () -> {
          state.teams().put(tid, t.withCaptain(uid));
          state.registrations().replaceAll(
              (id, r) -> r.teamId().equals(tid) && !finished(r) ? r.withCaptain(uid) : r);
          return null;
        });
  }

  public void deleteTeam(String tid) {
    Team t = team(tid);
    captain(t);
    requireUnlockedRoster(tid);
    change(
        "Deleted team: " + t.name(),
        () -> {
          state.teams().put(tid, t.close());
          state.joinRequests().values().removeIf(r -> r.teamId().equals(tid));
          return null;
        });
  }

  public void leaveTeam(String tid) {
    Team t = team(tid);
    String uid = role(Role.STUDENT).id();
    require(t.members().contains(uid), "You are not a member of this team.");
    require(
        !t.captainId().equals(uid),
        "Make another member captain before you leave, or delete the team.");
    requireUnlockedRoster(tid);
    change(
        "Left team: " + t.name(),
        () -> {
          state.teams().put(tid, t.withoutMember(uid));
          return null;
        });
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
    User owner = role(Role.ADMIN, Role.ORGANIZER);
    Competition c =
        validatedCompetition(
            id(), title, description, type, tournamentFormat, owner.id(), capacity, teamSize,
            deadline, judges, quizMaxPoints);
    return change(
        "Created competition: " + c.title(),
        () -> {
          state.competitions().put(c.id(), c);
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
    change(
        "Updated draft: " + c.title(),
        () -> {
          state.competitions().put(cid, c);
          return null;
        });
  }

  public void cancel(String cid) {
    Competition c = competition(cid);
    manager(c);
    require(c.phase() != Phase.CANCELLED, "This competition is already cancelled.");
    require(c.phase().canCancel(), "A competition with published results cannot be cancelled.");
    change(
        "Cancelled competition: " + c.title() + " (was " + c.phase() + ")",
        () -> {
          state.competitions().put(cid, c.withPhase(Phase.CANCELLED));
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
    require(deadline != null && deadline.isAfter(now()), "The new deadline must be in the future.");
    require(deadline.isAfter(c.deadline()), "The new deadline must be later than the current one.");
    change(
        "Extended deadline of " + c.title() + ": " + c.deadline() + " → " + deadline,
        () -> {
          state.competitions().put(cid, c.withDeadline(deadline));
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
        deadline != null && deadline.isAfter(now()), "Submission deadline must be in the future.");
    require(judges != null && !judges.isEmpty(), "Assign at least one judge.");
    for (String uid : judges)
      require(
          state.users().containsKey(uid) && state.users().get(uid).role() == Role.JUDGE,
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
    Team t = team(tid);
    captain(t);
    require(c.phase() == Phase.REGISTRATION, "Registration is not open.");
    require(now().isBefore(c.deadline()), "The registration/submission deadline has passed.");
    require(t.members().size() <= c.teamSize(), "This team exceeds the allowed team size.");
    List<Registration> existing = registrations(cid);
    require(existing.size() < c.capacity(), "Competition is full.");
    require(
        existing.stream().noneMatch(r -> r.teamId().equals(tid)), "Team is already registered.");
    require(
        existing.stream()
            .noneMatch(r -> r.members().stream().anyMatch(t.members()::contains)),
        "A member is already registered in another team for this competition.");
    change(
        "Registered " + t.name() + " in " + c.title(),
        () -> {
          Registration r = new Registration(id(), cid, tid, t.members(), t.captainId());
          state.registrations().put(r.id(), r);
          return null;
        });
  }

  public void withdraw(String cid, String tid) {
    Competition c = competition(cid);
    captain(team(tid));
    require(
        c.phase() == Phase.REGISTRATION, "Withdrawal is allowed only while registration is open.");
    require(registered(cid, tid), "Team is not registered.");
    change(
        "Withdrew " + team(tid).name() + " from " + c.title(),
        () -> {
          state
              .registrations()
              .values()
              .removeIf(r -> r.competitionId().equals(cid) && r.teamId().equals(tid));
          return null;
        });
  }

  private boolean registered(String cid, String tid) {
    return registrations(cid).stream().anyMatch(r -> r.teamId().equals(tid));
  }

  public void submit(String cid, String tid, String title, String description, String url) {
    Competition c = competition(cid);
    Team t = team(tid);
    captain(t);
    require(requiresSubmission(c), "This competition uses scores or matches, not submissions.");
    require(c.phase() == Phase.ACTIVE, "Submissions are accepted only during the active phase.");
    require(now().isBefore(c.deadline()), "The submission deadline has passed.");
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
    change(
        "Submitted work for " + t.name() + " in " + c.title(),
        () -> {
          state
              .submissions()
              .values()
              .removeIf(s -> s.competitionId().equals(cid) && s.teamId().equals(tid));
          Submission s = new Submission(id(), cid, tid, heading, body, link, now());
          state.submissions().put(s.id(), s);
          return null;
        });
  }

  public void evaluate(String cid, String tid, int a, int b, int pointsC, String feedback) {
    Competition c = competition(cid);
    User judge = role(Role.JUDGE);
    require(c.judgeIds().contains(judge.id()), "You are not assigned to this competition.");
    require(c.phase() == Phase.JUDGING, "Scoring is available only during judging.");
    require(c.tournamentFormat() == TournamentFormat.SCORE_BASED,
        "Use match results for this tournament format.");
    require(registered(cid, tid), "Team is not registered.");
    require(
        !missedSubmission(c, tid),
        "A submission is required before scoring.");
    CompetitionRules rules = CompetitionRules.forCompetition(c);
    rules.validate(a, b, pointsC);
    String note = text(feedback, "Feedback", 1000);
    if (!rules.requiresAllJudges())
      require(
          state.evaluations().values().stream()
              .noneMatch(
                  e ->
                      e.competitionId().equals(cid)
                          && e.teamId().equals(tid)
                          && !e.judgeId().equals(judge.id())),
          "Another judge already owns this official result.");
    change(
        "Scored " + team(tid).name() + " in " + c.title(),
        () -> {
          state
              .evaluations()
              .values()
              .removeIf(
                  e ->
                      e.competitionId().equals(cid)
                          && e.teamId().equals(tid)
                          && e.judgeId().equals(judge.id()));
          Evaluation e = new Evaluation(id(), cid, tid, judge.id(), a, b, pointsC, note);
          state.evaluations().put(e.id(), e);
          return null;
        });
  }

  public void advance(String cid) {
    Competition c = competition(cid);
    manager(c);
    require(c.phase() != Phase.ARCHIVED, "This competition is already archived.");
    require(c.phase() != Phase.CANCELLED, "This competition was cancelled.");
    List<Registration> entries = registrations(cid);
    TournamentRules tournament = TournamentRules.forFormat(c.tournamentFormat());
    if (c.phase() == Phase.DRAFT)
      require(
          now().isBefore(c.deadline()),
          "Deadline has passed. Edit the draft before opening registration.");
    if (c.phase() == Phase.REGISTRATION) {
      require(entries.size() >= 2, "At least two teams must register before starting.");
      if (c.tournamentFormat() != TournamentFormat.SCORE_BASED)
        require(entries.size() <= 16, "Match tournaments support 2–16 teams.");
      else if (requiresSubmission(c))
        require(
            now().isBefore(c.deadline()),
            "The submission deadline has passed. Extend it before starting.");
    }
    if (c.phase() == Phase.ACTIVE) {
      if (c.tournamentFormat() != TournamentFormat.SCORE_BASED)
        require(tournament.matchesComplete(matches(cid)), c.tournamentFormat() == TournamentFormat.KNOCKOUT
            ? "Complete every bracket round before certifying results."
            : "Complete every league fixture before certifying results.");
      else if (requiresSubmission(c))
        requireSubmissions(c, entries);
    }
    if (c.phase() == Phase.JUDGING && c.tournamentFormat() == TournamentFormat.SCORE_BASED) {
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
    change(
        c.title() + ": " + c.phase() + " → " + next,
        () -> {
          if (c.phase() == Phase.REGISTRATION) {
            require(matches(cid).isEmpty(), "Fixtures already exist for this competition.");
            tournament.start(cid, entries.stream().map(Registration::teamId).toList())
                .forEach(match -> state.matches().put(match.id(), match));
          }
          state.competitions().put(cid, c.withPhase(next));
          return null;
        });
  }

  /** Before the deadline everybody must submit. After it, one submission is enough to start judging. */
  private void requireSubmissions(Competition c, List<Registration> entries) {
    if (now().isBefore(c.deadline()))
      require(
          entries.stream().noneMatch(r -> missedSubmission(c, r.teamId())),
          "Every registered team must submit before judging begins.");
    else
      require(
          entries.stream().anyMatch(r -> !missedSubmission(c, r.teamId())),
          "No team submitted before the deadline. Extend the deadline or cancel the competition.");
  }

  private boolean missedSubmission(Competition c, String tid) {
    return requiresSubmission(c)
        && state.submissions().values().stream()
            .noneMatch(s -> s.competitionId().equals(c.id()) && s.teamId().equals(tid));
  }

  public void recordWinner(String matchId, String winnerId) {
    Match match = pendingMatch(matchId);
    Competition c = competition(match.competitionId());
    require(c.type() == CompetitionType.MATCH && c.tournamentFormat() == TournamentFormat.KNOCKOUT,
        "Record both teams' scores for quiz or league matches.");
    require(
        winnerId != null
            && (winnerId.equals(match.leftTeamId()) || winnerId.equals(match.rightTeamId())),
        "Winner must be one of the two teams in this match.");
    saveMatchResult(c, match.winner(winnerId), "Recorded bracket winner: " + team(winnerId).name());
  }

  public void recordMatchScore(String matchId, int leftScore, int rightScore) {
    Match match = pendingMatch(matchId);
    Competition c = competition(match.competitionId());
    require(c.tournamentFormat() == TournamentFormat.ROUND_ROBIN || c.type() == CompetitionType.QUIZ,
        "Choose the confirmed winner for this general knockout match.");
    int maximum = c.type() == CompetitionType.QUIZ ? c.quizMaxPoints() : 10000;
    CompetitionRules.range(leftScore, maximum, "Left team score");
    CompetitionRules.range(rightScore, maximum, "Right team score");
    require(c.tournamentFormat() != TournamentFormat.KNOCKOUT || leftScore != rightScore,
        "A knockout match cannot end in a draw. Complete a tie-break outside Arena, then enter the final scores.");
    saveMatchResult(c, match.result(leftScore, rightScore),
        "Recorded match: " + team(match.leftTeamId()).name() + " " + leftScore + "–" + rightScore
            + " " + team(match.rightTeamId()).name());
  }

  private Match pendingMatch(String matchId) {
    Match match = state.matches().get(matchId);
    require(match != null, "Match does not exist.");
    Competition c = competition(match.competitionId());
    User judge = role(Role.JUDGE);
    require(c.judgeIds().contains(judge.id()), "You are not assigned to this competition.");
    require(c.tournamentFormat() != TournamentFormat.SCORE_BASED, "This competition has no fixtures.");
    require(c.phase() == Phase.ACTIVE, "Matches can only be decided while the competition is active.");
    require(!match.decided() && !match.bye(), "This match is already final.");
    return match;
  }

  private void saveMatchResult(Competition c, Match result, String action) {
    change(action, () -> {
      state.matches().put(result.id(), result);
      TournamentRules.forFormat(c.tournamentFormat()).nextRound(c.id(), matches(c.id()))
          .forEach(next -> state.matches().put(next.id(), next));
      return null;
    });
  }

  private List<Evaluation> rawEvaluations(String cid, String tid) {
    return state.evaluations().values().stream()
        .filter(e -> e.competitionId().equals(cid) && e.teamId().equals(tid))
        .toList();
  }

  /** Managers may preview results before publication. A cancelled competition never has any. */
  private void requireResults(Competition c) {
    require(c.phase() != Phase.CANCELLED, "A cancelled competition has no results.");
    require(
        c.phase().resultsVisible() || manages(c),
        "Results are released when the organizer publishes them.");
  }

  public List<Standing> standings(String cid) {
    Competition c = competition(cid);
    requireResults(c);
    if (c.tournamentFormat() != TournamentFormat.SCORE_BASED)
      return TournamentRules.forFormat(c.tournamentFormat()).standings(
          registrations(cid).stream().map(Registration::teamId).toList(), matches(cid), tid -> team(tid).name());
    CompetitionRules rules = CompetitionRules.forCompetition(c);
    List<Standing> values = new ArrayList<>();
    Map<String, Integer> penalties = new HashMap<>();
    for (Registration r : registrations(cid)) {
      List<Evaluation> scores = rawEvaluations(cid, r.teamId());
      double score;
      String detail;
      if (scores.isEmpty()) continue;
      score = scores.stream().mapToDouble(rules::score).average().orElse(0);
      detail = rules.detail(scores);
      if (c.type() == CompetitionType.PROGRAMMING)
        penalties.put(r.teamId(), scores.get(0).b() + 20 * scores.get(0).c());
      values.add(new Standing(0, r.teamId(), team(r.teamId()).name(), score, detail));
    }
    values.sort(
        Comparator.comparingDouble(Standing::score)
            .reversed()
            .thenComparingInt(s -> penalties.getOrDefault(s.teamId(), 0))
            .thenComparing(Standing::team));
    List<Standing> ranked = new ArrayList<>();
    int rank = 0;
    Standing previous = null;
    for (int i = 0; i < values.size(); i++) {
      Standing s = values.get(i);
      if (previous == null
          || Math.abs(previous.score() - s.score()) > 0.000001
          || !Objects.equals(penalties.get(previous.teamId()), penalties.get(s.teamId())))
        rank = i + 1;
      ranked.add(new Standing(rank, s.teamId(), s.team(), s.score(), s.detail()));
      previous = s;
    }
    if (c.phase().submissionsClosed())
      registrations(cid).stream()
          .map(Registration::teamId)
          .filter(tid -> missedSubmission(c, tid))
          .map(tid -> Standing.withoutSubmission(tid, team(tid).name()))
          .sorted(Comparator.comparing(Standing::team))
          .forEach(ranked::add);
    return ranked;
  }

  public String standingsCsv(String cid) {
    if (competition(cid).tournamentFormat() == TournamentFormat.ROUND_ROBIN) {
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
    Competition c = competition(cid);
    require(c.tournamentFormat() == TournamentFormat.ROUND_ROBIN, "This is not a league competition.");
    requireResults(c);
    return new RoundRobinRules().table(registrations(cid).stream().map(Registration::teamId).toList(),
        matches(cid), tid -> team(tid).name());
  }

  private static String csv(String value) {
    String safe =
        !value.isEmpty() && "=+@-\t\r".indexOf(value.charAt(0)) >= 0 ? "'" + value : value;
    return '"' + safe.replace("\"", "\"\"") + '"';
  }
}
