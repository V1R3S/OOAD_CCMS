package edu.aau.arena;

import edu.aau.ccms.Model;

import static edu.aau.arena.TestSupport.*;
import static edu.aau.ccms.Model.*;
import static org.junit.jupiter.api.Assertions.*;

import edu.aau.arena.model.UserSummary;
import edu.aau.arena.repository.Repository;
import edu.aau.arena.rules.CompetitionRules;
import edu.aau.arena.service.ArenaService;
import edu.aau.arena.util.Passwords;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

/** One story from the first sign-in to the archive. The tests share their data, so their order is fixed. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ArenaServiceTest {
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2026-10-29T08:00:00Z"), ZoneOffset.UTC);
  private static final LocalDateTime DEADLINE = LocalDateTime.of(2026, 12, 1, 17, 0);

  @TempDir static Path root;
  private Path data;
  private Repository repository;
  private ArenaService s;
  private Competition project;
  private String cid;
  private Competition timed;
  private Competition prog;
  private Competition small;
  private Team free;

  @BeforeAll
  void open() throws Exception {
    data = root.resolve("campus.bin");
    repository = new Repository(data);
    s = seed(repository);
  }

  @AfterAll
  void close() throws Exception {
    repository.close();
  }

  private static Competition create(ArenaService s, Format format, Set<String> judges) {
    as(s, "organizer1");
    return s.createCompetition(
        "Test " + format,
        "A complete format workflow for acceptance testing.",
        format,
        8,
        4,
        DEADLINE,
        judges);
  }

  private static void enter(ArenaService s, String cid, String account, String team) {
    as(s, account);
    s.register(cid, team);
  }

  private static void submit(ArenaService s, String cid, String account, String team) {
    as(s, account);
    s.submit(
        cid,
        team,
        "Project title",
        "A complete description of the team project.",
        "https://example.com/project");
  }

  private static ArenaService seed(Repository r) throws Exception {
    return new ArenaService(r, true, CLOCK);
  }

  @Test @Order(1)
  @DisplayName("TC-01 FR-01: valid authentication")
  void tc01ValidAuthentication() throws Exception {
    as(s, "organizer1");
    assertTrue(s.currentUser().role() == Role.ORGANIZER);
  }

  @Test @Order(2)
  @DisplayName("TC-02 FR-01: wrong password clears session")
  void tc02WrongPasswordClearsSession() throws Exception {
    rejects("incorrect", () -> s.login("organizer1@campus.test", "wrong"));
    rejects("Sign in", s::currentUser);
  }

  @Test @Order(3)
  @DisplayName("TC-03 FR-01: unknown account rejected")
  void tc03UnknownAccountRejected() throws Exception {
    rejects("incorrect", () -> s.login("nobody@campus.test", PASSWORD));
  }

  @Test @Order(4)
  @DisplayName("TC-04 FR-02: student cannot create accounts")
  void tc04StudentCannotCreateAccounts() throws Exception {
    as(s, "student1");
    rejects("role", () -> s.createUser("Test", "test@campus.test", Role.ADMIN, PASSWORD));
  }

  @Test @Order(5)
  @DisplayName("TC-05 FR-02: administrator creates an account")
  void tc05AdministratorCreatesAccount() throws Exception {
    as(s, "admin");
    s.createUser("Test Student", "new@campus.test", Role.STUDENT, PASSWORD);
    assertTrue(s.users().size() == 17);
  }

  @Test @Order(6)
  @DisplayName("TC-06 FR-02: duplicate email is case insensitive")
  void tc06DuplicateEmailIsCaseInsensitive() throws Exception {
    rejects(
    "already",
    () -> s.createUser("Duplicate", "NEW@campus.test", Role.STUDENT, PASSWORD));
  }

  @Test @Order(7)
  @DisplayName("TC-07 FR-02: short passwords rejected")
  void tc07ShortPasswordsRejected() throws Exception {
    rejects(
    "8 characters",
    () -> s.createUser("Weak", "weak@campus.test", Role.STUDENT, "short"));
  }

  @Test @Order(8)
  @DisplayName("TC-08 FR-03: student cannot create competitions")
  void tc08StudentCannotCreateCompetitions() throws Exception {
    as(s, "student1");
    rejects(
        "role",
        () ->
            s.createCompetition(
                "Title", "Description", Format.PROJECT, 8, 4, DEADLINE, Set.of("judge1")));
  }

  @Test @Order(9)
  @DisplayName("TC-09 FR-03: new competition is a draft")
  void tc09NewCompetitionIsDraft() throws Exception {
    project = create(s, Format.PROJECT, Set.of("judge1", "judge2"));
    cid = project.id();
    assertTrue(s.competition(cid).phase() == Phase.DRAFT);
  }

  @Test @Order(10)
  @DisplayName("TC-10 FR-03: only owning organizer manages competition")
  void tc10OnlyOwningOrganizerManagesCompetition() throws Exception {
    as(s, "organizer2");
    rejects("owning organizer", () -> s.advance(cid));
  }

  @Test @Order(11)
  @DisplayName("TC-11 FR-04: draft registration rejected")
  void tc11DraftRegistrationRejected() throws Exception {
    as(s, "student1");
    rejects("not open", () -> s.register(cid, "alpha"));
  }

  @Test @Order(12)
  @DisplayName("TC-12 FR-03: rule edits blocked after opening")
  void tc12RuleEditsBlockedAfterOpening() throws Exception {
    as(s, "organizer1");
    s.advance(cid);
    rejects(
    "draft",
    () ->
        s.editCompetition(
            cid,
            "Edit",
            "Description",
            Format.PROJECT,
            8,
            4,
            DEADLINE,
            Set.of("judge1")));
  }

  @Test @Order(13)
  @DisplayName("TC-13 FR-04: at least two entries required")
  void tc13AtLeastTwoEntriesRequired() throws Exception {
    rejects("two teams", () -> s.advance(cid));
  }

  @Test @Order(14)
  @DisplayName("TC-14 FR-04: captain registers team")
  void tc14CaptainRegistersTeam() throws Exception {
    enter(s, cid, "student1", "alpha");
    assertTrue(s.registrations(cid).size() == 1);
  }

  @Test @Order(15)
  @DisplayName("TC-15 FR-04: duplicate registration rejected")
  void tc15DuplicateRegistrationRejected() throws Exception {
    rejects("already registered", () -> s.register(cid, "alpha"));
  }

  @Test @Order(16)
  @DisplayName("TC-16 FR-04: noncaptain registration rejected")
  void tc16NoncaptainRegistrationRejected() throws Exception {
    as(s, "student2");
    rejects("captain", () -> s.register(cid, "alpha"));
  }

  @Test @Order(17)
  @DisplayName("TC-17 FR-05: registered roster is locked")
  void tc17RegisteredRosterIsLocked() throws Exception {
    as(s, "student9");
    rejects("roster is locked", () -> s.requestToJoin("alpha"));
  }

  @Test @Order(18)
  @DisplayName("TC-18 FR-04: same student cannot enter twice")
  void tc18SameStudentCannotEnterTwice() throws Exception {
    as(s, "student1");
    Team t = s.createTeam("Overlap");
    rejects("already registered", () -> s.register(cid, t.id()));
  }

  @Test @Order(19)
  @DisplayName("TC-19 FR-04: withdrawal during registration")
  void tc19WithdrawalDuringRegistration() throws Exception {
    enter(s, cid, "student3", "warriors");
    s.withdraw(cid, "warriors");
    assertTrue(s.registrations(cid).size() == 1);
    s.register(cid, "warriors");
  }

  @Test @Order(20)
  @DisplayName("TC-20 FR-06: missing submissions block judging")
  void tc20MissingSubmissionsBlockJudging() throws Exception {
    as(s, "organizer1");
    s.advance(cid);
    rejects("Every registered team", () -> s.advance(cid));
  }

  @Test @Order(21)
  @DisplayName("TC-21 FR-06: non-HTTP submission URL rejected")
  void tc21NonHTTPSubmissionURLRejected() throws Exception {
    as(s, "student1");
    rejects(
        "HTTP",
        () -> s.submit(cid, "alpha", "Title", "Description", "javascript:alert(1)"));
  }

  @Test @Order(22)
  @DisplayName("TC-22 FR-06: submission may be replaced before judging")
  void tc22SubmissionMayBeReplacedBeforeJudging() throws Exception {
    submit(s, cid, "student1", "alpha");
    s.submit(
        cid,
        "alpha",
        "Revised title",
        "Revised description",
        "https://example.com/revised");
    assertTrue(
        s.submissions(cid).size() == 1
            && s.submissions(cid).get(0).title().equals("Revised title"));
  }

  @Test @Order(23)
  @DisplayName("TC-23 FR-06: student sees only own team's submissions")
  void tc23StudentSeesOnlyOwnTeamsSubmissions() throws Exception {
    submit(s, cid, "student3", "warriors");
    as(s, "student1");
    assertTrue(s.submissions(cid).size() == 1);
  }

  @Test @Order(24)
  @DisplayName("TC-24 FR-07: scores rejected outside judging")
  void tc24ScoresRejectedOutsideJudging() throws Exception {
    as(s, "judge1");
    rejects("only during judging", () -> s.evaluate(cid, "alpha", 90, 80, 70, "Feedback"));
  }

  @Test @Order(25)
  @DisplayName("TC-25 FR-07: unassigned judge rejected")
  void tc25UnassignedJudgeRejected() throws Exception {
    as(s, "organizer1");
    s.advance(cid);
    as(s, "judge3");
    rejects("not assigned", () -> s.evaluate(cid, "alpha", 90, 80, 70, "Feedback"));
  }

  @Test @Order(26)
  @DisplayName("TC-26 FR-07: scores outside rubric rejected")
  void tc26ScoresOutsideRubricRejected() throws Exception {
    as(s, "judge1");
    rejects("between 0 and 100", () -> s.evaluate(cid, "alpha", 101, 80, 70, "Feedback"));
  }

  @Test @Order(27)
  @DisplayName("TC-27 FR-07: replacing judge score does not duplicate it")
  void tc27ReplacingJudgeScoreDoesNotDuplicateIt() throws Exception {
    s.evaluate(cid, "alpha", 90, 80, 70, "Initial review");
    s.evaluate(cid, "alpha", 80, 80, 80, "Updated review");
    assertTrue(s.evaluations(cid).size() == 1);
  }

  @Test @Order(28)
  @DisplayName("TC-28 FR-08: unfinished reviews block publication")
  void tc28UnfinishedReviewsBlockPublication() throws Exception {
    as(s, "organizer1");
    rejects("all required evaluations", () -> s.advance(cid));
  }

  @Test @Order(29)
  @DisplayName("TC-29 FR-08: student cannot read unpublished leaderboard")
  void tc29StudentCannotReadUnpublishedLeaderboard() throws Exception {
    as(s, "student1");
    rejects("released", () -> s.standings(cid));
  }

  @Test @Order(30)
  @DisplayName("TC-30 FR-08: equal project averages share rank")
  void tc30EqualProjectAveragesShareRank() throws Exception {
    as(s, "judge1");
    s.evaluate(cid, "warriors", 80, 80, 80, "Consistent result");
    as(s, "judge2");
    s.evaluate(cid, "alpha", 80, 80, 80, "Second review");
    s.evaluate(cid, "warriors", 80, 80, 80, "Second review");
    as(s, "organizer1");
    s.advance(cid);
    as(s, "student1");
    List<Standing> list = s.standings(cid);
    assertTrue(
        list.size() == 2
            && list.get(0).rank() == 1
            && list.get(1).rank() == 1
            && list.get(0).score() == 80);
  }

  @Test @Order(31)
  @DisplayName("TC-31 FR-07: published scores cannot be modified")
  void tc31PublishedScoresCannotBeModified() throws Exception {
    as(s, "judge1");
    rejects(
        "only during judging", () -> s.evaluate(cid, "alpha", 90, 90, 90, "Late review"));
  }

  @Test @Order(32)
  @DisplayName("TC-32 FR-08: standings export has header and rows")
  void tc32StandingsExportHasHeaderAndRows() throws Exception {
    String csv = s.standingsCsv(cid);
    assertTrue(csv.startsWith("Rank,Team,Score,Details\r\n") && csv.contains("Team Alpha"));
  }

  @Test @Order(33)
  @DisplayName("TC-33 FR-03: archive is terminal")
  void tc33ArchiveIsTerminal() throws Exception {
    as(s, "organizer1");
    s.advance(cid);
    rejects("already archived", () -> s.advance(cid));
  }

  @Test @Order(34)
  @DisplayName("TC-34 FR-09: programming ranks solved then penalty")
  void tc34ProgrammingRanksSolvedThenPenalty() throws Exception {
    List<Standing> list = s.standings("programming");
    assertTrue(
        list.get(0).teamId().equals("warriors")
            && list.get(1).teamId().equals("alpha")
            && list.get(2).teamId().equals("innovators"));
  }

  @Test @Order(35)
  @DisplayName("TC-35 FR-07: weighted project formula")
  void tc35WeightedProjectFormula() throws Exception {
    Evaluation e = new Evaluation("x", "x", "x", "x", 90, 80, 70, "");
    assertTrue(Math.abs(CompetitionRules.forFormat(Format.PROJECT).score(e) - 81.5) < 0.00001);
  }

  @Test @Order(36)
  @DisplayName("TC-36 FR-10: only assigned judge records bracket results")
  void tc36OnlyAssignedJudgeRecordsBracketResults() throws Exception {
    as(s, "judge1");
    rejects("not assigned", () -> s.recordWinner("semi1", "alpha"));
  }

  @Test @Order(37)
  @DisplayName("TC-37 FR-10: winner must play in the selected match")
  void tc37WinnerMustPlayInSelectedMatch() throws Exception {
    as(s, "judge3");
    rejects("one of the two teams", () -> s.recordWinner("semi1", "nova"));
  }

  @Test @Order(38)
  @DisplayName("TC-38 FR-10: semifinals create exactly one final")
  void tc38SemifinalsCreateExactlyOneFinal() throws Exception {
    s.recordWinner("semi1", "alpha");
    s.recordWinner("semi2", "innovators");
    assertTrue(s.matches("robotics").size() == 3);
  }

  @Test @Order(39)
  @DisplayName("TC-39 FR-10: finalized match cannot be overwritten")
  void tc39FinalizedMatchCannotBeOverwritten() throws Exception {
    rejects("already final", () -> s.recordWinner("semi1", "warriors"));
  }

  @Test @Order(40)
  @DisplayName("TC-40 FR-10: unfinished bracket blocks certification")
  void tc40UnfinishedBracketBlocksCertification() throws Exception {
    as(s, "organizer1");
    rejects("Complete every bracket round", () -> s.advance("robotics"));
  }

  @Test @Order(41)
  @DisplayName("TC-41 FR-10: champion is published after final")
  void tc41ChampionIsPublishedAfterFinal() throws Exception {
    as(s, "judge3");
    Match last =
        s.matches("robotics").stream()
            .filter(m -> m.round() == 2)
            .findFirst()
            .orElseThrow();
    s.recordWinner(last.id(), "alpha");
    as(s, "organizer1");
    s.advance("robotics");
    s.advance("robotics");
    assertTrue(
        s.standings("robotics").get(0).teamId().equals("alpha")
            && s.standings("robotics").get(0).score() == 2);
  }

  @Test @Order(42)
  @DisplayName("TC-42 NFR-02: password changes invalidate old password")
  void tc42PasswordChangesInvalidateOldPassword() throws Exception {
    as(s, "student10");
    s.changePassword(PASSWORD, "NewPass@2026");
    s.logout();
    rejects("incorrect", () -> s.login("student10@campus.test", PASSWORD));
    s.login("student10@campus.test", "NewPass@2026");
  }

  @Test @Order(43)
  @DisplayName("TC-43 NFR-02: salted hashes differ for equal passwords")
  void tc43SaltedHashesDifferForEqualPasswords() throws Exception {
    String a = Passwords.hash(PASSWORD), b = Passwords.hash(PASSWORD);
    assertTrue(!a.equals(b) && Passwords.verify(PASSWORD, a));
  }

  @Test @Order(44)
  @DisplayName("TC-44 NFR-04: concurrent data access is locked")
  void tc44ConcurrentDataAccessIsLocked() throws Exception {
    try (Repository ignored = new Repository(data)) {
      throw new AssertionError("Second repository opened");
    } catch (java.io.IOException expected) {
      assertTrue(expected.getMessage().contains("locked"));
    }
  }

  @Test @Order(45)
  @DisplayName("TC-45 FR-11: successful changes are audited")
  void tc45SuccessfulChangesAreAudited() throws Exception {
    as(s, "admin");
    assertTrue(s.audit().size() > 20);
  }

  @Test @Order(46)
  @DisplayName("TC-46 FR-11: students cannot read administrative audit")
  void tc46StudentsCannotReadAdministrativeAudit() throws Exception {
    as(s, "student1");
    rejects("role", s::audit);
  }

  @Test @Order(47)
  @DisplayName("TC-47 FR-06: submission at deadline is rejected")
  void tc47SubmissionAtDeadlineIsRejected() throws Exception {
    timed = create(s, Format.PROJECT, Set.of("judge1"));
    s.advance(timed.id());
    enter(s, timed.id(), "student1", "alpha");
    enter(s, timed.id(), "student3", "warriors");
    as(s, "organizer1");
    s.advance(timed.id());
    ArenaService later =
        new ArenaService(
            repository,
            true,
            Clock.fixed(DEADLINE.toInstant(ZoneOffset.UTC), ZoneOffset.UTC));
    as(later, "student1");
    rejects(
        "deadline has passed",
        () ->
            later.submit(
                timed.id(), "alpha", "Late", "Description", "https://example.com"));
  }

  @Test @Order(48)
  @DisplayName("TC-48 NFR-04: failed disk write rolls back domain changes")
  void tc48FailedDiskWriteRollsBackDomainChanges() throws Exception {
    as(s, "student9");
    int before = s.teams().size();
    Path blocked = Path.of(data + ".tmp");
    Files.createDirectory(blocked);
    Files.writeString(blocked.resolve("block"), "Prevent file replacement");
    rejects("could not be saved", () -> s.createTeam("Must roll back"));
    assertTrue(s.teams().size() == before);
    Files.delete(blocked.resolve("block"));
    Files.delete(blocked);
  }

  @Test @Order(49)
  @DisplayName("TC-49 FR-03: knockout capacity cannot exceed the supported bracket limit")
  void tc49KnockoutCapacityCannotExceedSupportedBracketLimit() throws Exception {
    as(s, "organizer1");
    rejects(
        "2–16",
        () ->
            s.createCompetition(
                "Invalid bracket",
                "Description",
                Format.KNOCKOUT,
                17,
                4,
                DEADLINE,
                Set.of("judge1")));
  }

  @Test @Order(50)
  @DisplayName("TC-50 FR-03: past deadlines rejected")
  void tc50PastDeadlinesRejected() throws Exception {
    rejects(
    "future",
    () ->
        s.createCompetition(
            "Past",
            "Description",
            Format.PROJECT,
            8,
            4,
            LocalDateTime.of(2020, 1, 1, 12, 0),
            Set.of("judge1")));
  }

  @Test @Order(51)
  @DisplayName("TC-51 FR-03: nonjudge cannot be assigned as judge")
  void tc51NonjudgeCannotBeAssignedAsJudge() throws Exception {
    rejects(
    "only judge",
    () ->
        s.createCompetition(
            "Bad judge",
            "Description",
            Format.PROJECT,
            8,
            4,
            DEADLINE,
            Set.of("student1")));
  }

  @Test @Order(52)
  @DisplayName("TC-52 FR-09: one official programming result per team")
  void tc52OneOfficialProgrammingResultPerTeam() throws Exception {
    prog = create(s, Format.PROGRAMMING, Set.of("judge1", "judge2"));
    s.advance(prog.id());
    enter(s, prog.id(), "student1", "alpha");
    enter(s, prog.id(), "student3", "warriors");
    as(s, "organizer1");
    s.advance(prog.id());
    submit(s, prog.id(), "student1", "alpha");
    submit(s, prog.id(), "student3", "warriors");
    as(s, "organizer1");
    s.advance(prog.id());
    as(s, "judge1");
    s.evaluate(prog.id(), "alpha", 8, 180, 2, "Official result");
    as(s, "judge2");
    rejects(
        "already owns",
        () -> s.evaluate(prog.id(), "alpha", 9, 150, 1, "Conflicting result"));
  }

  @Test @Order(53)
  @DisplayName("TC-53 FR-09: programming results complete publication workflow")
  void tc53ProgrammingResultsCompletePublicationWorkflow() throws Exception {
    as(s, "judge2");
    s.evaluate(prog.id(), "warriors", 8, 180, 2, "Equal official result");
    as(s, "organizer1");
    s.advance(prog.id());
    assertTrue(s.standings(prog.id()).stream().allMatch(r -> r.rank() == 1));
  }

  @Test @Order(54)
  @DisplayName("TC-54 FR-04: oversized teams rejected")
  void tc54OversizedTeamsRejected() throws Exception {
    small =
        s.createCompetition(
            "Small teams",
            "Only solo entrants",
            Format.PROJECT,
            2,
            1,
            DEADLINE,
            Set.of("judge1"));
    s.advance(small.id());
    as(s, "student1");
    rejects("team size", () -> s.register(small.id(), "alpha"));
  }

  @Test @Order(55)
  @DisplayName("TC-55 FR-05: student can create an unlocked team")
  void tc55StudentCanCreateUnlockedTeam() throws Exception {
    as(s, "student9");
    Team t = s.createTeam("Free agents");
    assertTrue(t.captainId().equals("student9"));
  }

  @Test @Order(56)
  @DisplayName("TC-56 FR-05: unlocked membership changes persist")
  void tc56UnlockedMembershipChangesPersist() throws Exception {
    // The password changed in TC-42: explicitly authenticate using the new value.
    s.login("student10@campus.test", "NewPass@2026");
    free =
        s.teams().stream().filter(t -> t.name().equals("Free agents")).findFirst().orElseThrow();
    s.requestToJoin(free.id());
    as(s, "student9");
    s.acceptJoinRequest(s.joinRequests().get(0).id());
    assertTrue(s.team(free.id()).members().size() == 2);
    s.login("student10@campus.test", "NewPass@2026");
    s.leaveTeam(free.id());
    assertTrue(s.team(free.id()).members().size() == 1);
  }

  @Test @Order(57)
  @DisplayName("TC-57 FR-08: CSV formula injection escaped")
  void tc57CSVFormulaInjectionEscaped() throws Exception {
    as(s, "student9");
    Team formula = s.createTeam("=SUM(1+1)");
    as(s, "organizer1");
    Competition special =
        s.createCompetition(
            "CSV test", "Safe export", Format.PROJECT, 2, 4, DEADLINE, Set.of("judge1"));
    s.advance(special.id());
    enter(s, special.id(), "student9", formula.id());
    enter(s, special.id(), "student3", "warriors");
    as(s, "organizer1");
    s.advance(special.id());
    submit(s, special.id(), "student9", formula.id());
    submit(s, special.id(), "student3", "warriors");
    as(s, "organizer1");
    s.advance(special.id());
    as(s, "judge1");
    s.evaluate(special.id(), formula.id(), 1, 1, 1, "Review");
    s.evaluate(special.id(), "warriors", 2, 2, 2, "Review");
    as(s, "organizer1");
    s.advance(special.id());
    assertTrue(s.standingsCsv(special.id()).contains("\"'=SUM(1+1)\""));
  }

  @Test @Order(58)
  @DisplayName("TC-58 NFR-04: restart preserves accounts and published champion")
  void tc58RestartPreservesAccountsAndPublishedChampion() throws Exception {
    // A restart: the running application closes its file first.
    repository.close();
    try (Repository repo = new Repository(data)) {
      ArenaService s = seed(repo);
      s.login("new@campus.test", PASSWORD);
      assertTrue(s.standings("robotics").get(0).teamId().equals("alpha"));
    }
  }

  @Test @Order(59)
  @DisplayName("TC-59 NFR-04: corrupt data is not silently reset")
  void tc59CorruptDataIsNotSilentlyReset() throws Exception {
    Path corrupt = root.resolve("corrupt.bin");
    Files.writeString(corrupt, "not a valid database");
    try (Repository repo = new Repository(corrupt)) {
      try {
        seed(repo);
        throw new AssertionError("Corrupt file accepted");
      } catch (java.io.IOException expected) {
        assertTrue(Files.readString(corrupt).equals("not a valid database"));
      }
    }
  }

  @Test @Order(60)
  @DisplayName("TC-60 SEC: account APIs return credential-free summaries")
  void tc60SECAccountAPIsReturnCredentialFreeSummaries() throws Exception {
    try (Repository r = new Repository(root.resolve("summaries.bin"))) {
      ArenaService s = seed(r);
      UserSummary session = s.login("admin@campus.test", PASSWORD);
      assertTrue(session.getClass().getRecordComponents().length == 4);
      assertTrue(s.currentUser() instanceof UserSummary);
      assertTrue(s.users().stream().allMatch(u -> u.getClass().getRecordComponents().length == 4));
      assertTrue(
          s.createUser("Safe account", "safe@campus.test", Role.STUDENT, PASSWORD)
              instanceof UserSummary);
    }
  }

  @Test @Order(61)
  @DisplayName("TC-61 SEC: account directory is administrator-only")
  void tc61SECAccountDirectoryIsAdministratorOnly() throws Exception {
    try (Repository r = new Repository(root.resolve("directory.bin"))) {
      ArenaService s = seed(r);
      rejects("Sign in", s::users);
      for (String account : List.of("student1", "organizer1", "judge1")) {
        as(s, account);
        rejects("role", s::users);
      }
      as(s, "organizer1");
      assertTrue(
          s.judges().size() == 3
              && s.judges().stream().allMatch(u -> u.role() == Role.JUDGE));
      as(s, "student1");
      rejects("role", s::judges);
    }
  }

  @Test @Order(62)
  @DisplayName("TC-62 SEC: null credentials reject and clear the session")
  void tc62SECNullCredentialsRejectAndClearSession() throws Exception {
    try (Repository r = new Repository(root.resolve("null-login.bin"))) {
      ArenaService s = seed(r);
      as(s, "admin");
      rejects("incorrect", () -> s.login(null, PASSWORD));
      rejects("Sign in", s::currentUser);
      rejects("incorrect", () -> s.login("admin@campus.test", null));
    }
  }

  @Test @Order(63)
  @DisplayName("TC-63 FR-02: missing account role leaves accounts unchanged")
  void tc63MissingAccountRoleLeavesAccountsUnchanged() throws Exception {
    try (Repository r = new Repository(root.resolve("null-role.bin"))) {
      ArenaService s = seed(r);
      as(s, "admin");
      int before = s.users().size();
      rejects("role", () -> s.createUser("Bad role", "role@campus.test", null, PASSWORD));
      assertTrue(s.users().size() == before);
    }
  }

  @Test @Order(64)
  @DisplayName("TC-64 FR-06: relative URL rejects without a null-pointer error")
  void tc64RelativeURLRejectsWithoutNullPointerError() throws Exception {
    try (Repository r = new Repository(root.resolve("relative-url.bin"))) {
      ArenaService s = seed(r);
      as(s, "organizer1");
      s.advance("hackathon");
      as(s, "student1");
      rejects(
          "HTTP",
          () -> s.submit("hackathon", "alpha", "Title", "Description", "/relative/path"));
      assertTrue(s.submissions("hackathon").isEmpty());
      s.submit("hackathon", "alpha", "Title", "Description", "HTTPS://example.com/project");
      assertTrue(s.submissions("hackathon").size() == 1);
    }
  }

  @Test @Order(65)
  @DisplayName("TC-65 SEC: malformed and excessive password derivation parameters reject")
  void tc65SECMalformedAndExcessivePasswordDerivationParameters() throws Exception {
    assertTrue(!Passwords.verify(PASSWORD, "2147483647:AAAA:AAAA"));
    assertTrue(!Passwords.verify(null, Passwords.hash(PASSWORD)));
    rejects("maximum", () -> Passwords.hash("a".repeat(1025)));
  }

  @Test @Order(66)
  @DisplayName("TC-66 FR-08: multiline formula cells are escaped in exported CSV")
  void tc66MultilineFormulaCellsAreEscapedInExported() throws Exception {
    Path file = root.resolve("multiline-csv.bin");
    try (Repository r = new Repository(file)) {
      seed(r);
      State fixture = r.load();
      Team t = fixture.teams().get("alpha");
      fixture
          .teams()
          .put(
              "alpha",
              new Team(t.id(), "=SUM(1+1)\nquoted \"text\"", t.captainId(), t.members()));
      r.save(fixture);
      ArenaService s = seed(r);
      as(s, "student1");
      String csv = s.standingsCsv("programming");
      assertTrue(csv.contains("\"'=SUM(1+1)\nquoted \"\"text\"\"\""));
    }
  }

  @Test @Order(67)
  @DisplayName("TC-67 NFR-04: oversized snapshot preserves the last readable file")
  void tc67OversizedSnapshotPreservesLastReadableFile() throws Exception {
    Path file = root.resolve("oversize.bin");
    try (Repository r = new Repository(file)) {
      seed(r);
      byte[] before = Files.readAllBytes(file);
      State fixture = r.load();
      fixture.audit().add(new Audit(LocalDateTime.now(), "Test", "x".repeat(20_000_001)));
      try {
        r.save(fixture);
        throw new AssertionError("Oversized data accepted");
      } catch (java.io.IOException expected) {
        assertTrue(expected.getMessage().contains("limit"));
      }
      assertTrue(Arrays.equals(before, Files.readAllBytes(file)));
      assertTrue(r.load() != null);
    }
  }

  @Test @Order(68)
  @DisplayName("TC-68 NFR-04: closed repository rejects writes and permits repeated close")
  void tc68ClosedRepositoryRejectsWritesAndPermitsRepeated() throws Exception {
    Path file = root.resolve("closed.bin");
    Repository r = new Repository(file);
    seed(r);
    State fixture = r.load();
    r.close();
    r.close();
    try {
      r.save(fixture);
      throw new AssertionError("Closed save accepted");
    } catch (java.io.IOException expected) {
      assertTrue(expected.getMessage().contains("closed"));
    }
  }

  @Test @Order(69)
  @DisplayName("TC-69 NFR-04: pre-refactor version-one database remains readable")
  void tc69PreRefactorVersionOneDatabaseRemainsReadable() throws Exception {
    Path file = root.resolve("legacy.bin");
    Files.copy(Path.of("src/test/resources/legacy-campus-v1.bin"), file);
    try (Repository r = new Repository(file)) {
      ArenaService s = seed(r);
      as(s, "admin");
      assertTrue(s.users().size() == 17);
      assertTrue(s.standings("robotics").get(0).teamId().equals("alpha"));
    }
  }

  @Test @Order(70)
  @DisplayName("TC-70 FR-10: a null winner rejects without changing the bracket")
  void tc70NullWinnerRejectsWithoutChangingBracket() throws Exception {
    try (Repository r = new Repository(root.resolve("null-winner.bin"))) {
      ArenaService s = seed(r);
      as(s, "judge3");
      rejects("one of the two", () -> s.recordWinner("semi1", null));
      assertTrue(s.matches("robotics").stream().allMatch(m -> m.winnerId() == null));
    }
  }
}
