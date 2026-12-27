package edu.aau.arena;

import static edu.aau.arena.TestSupport.*;
import static edu.aau.ccms.Model.*;
import static org.junit.jupiter.api.Assertions.*;

import edu.aau.arena.repository.Repository;
import edu.aau.arena.rules.*;
import edu.aau.arena.service.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.stream.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

/** Rules, rollback and old files. Every test starts from its own copy of the demo data. */
class ArenaTournamentTest {
  private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-10T12:00:00Z"), ZoneOffset.UTC);
  private static final LocalDateTime DEADLINE = LocalDateTime.now(CLOCK).plusDays(30);
  private static final String[] TEAMS = {"alpha", "warriors", "innovators", "circuit", "nova"};
  private static final String[] CAPTAINS = {"student1", "student3", "student5", "student7", "student9"};
  private static byte[] seed;
  @TempDir static Path temp;

  @BeforeAll
  static void prepareDemoData() throws Exception {
    State demo = new State();
    DemoData.populate(demo, LocalDateTime.now(CLOCK));
    seed = Repository.encode(demo);
  }

  private static final class Fixture implements AutoCloseable {
    final Path file;
    final Repository repository;
    final ArenaService service;
    Fixture() throws Exception {
      file = Files.createTempDirectory(temp, "arena-regression-").resolve("arena.bin");
      Files.write(file, seed);
      repository = new Repository(file);
      service = new ArenaService(repository, false, CLOCK);
      login("organizer1");
    }
    void login(String user) { as(service, user); }
    Competition create(CompetitionType type, TournamentFormat format) {
      return service.createCompetition("Regression " + type, "An isolated test competition.",
          type, format, 16, 4, DEADLINE, Set.of("judge1", "judge2"), 20);
    }
    String start(CompetitionType type, TournamentFormat format, int teams) {
      login("organizer1");
      Competition c = create(type, format);
      service.advance(c.id());
      for (int i = 0; i < teams; i++) {
        login(CAPTAINS[i]); service.register(c.id(), TEAMS[i]);
      }
      login("organizer1"); service.advance(c.id());
      return c.id();
    }
    /** The same data as seen by the application after the deadline of every test competition. */
    ArenaService afterDeadline() throws Exception {
      return new ArenaService(repository, false,
          Clock.fixed(DEADLINE.plusHours(1).toInstant(ZoneOffset.UTC), ZoneOffset.UTC));
    }
    void submit(String cid, int team) {
      login(CAPTAINS[team]);
      service.submit(cid, TEAMS[team], "Project", "A complete project.", "https://example.com/project");
    }
    /** A finished and archived quiz with all five teams. */
    String archivedQuiz() {
      String cid = start(CompetitionType.QUIZ, TournamentFormat.SCORE_BASED, 5);
      service.advance(cid); login("judge1");
      for (String team : TEAMS) service.evaluate(cid, team, 10, 0, 0, "Official score");
      login("organizer1"); service.advance(cid); service.advance(cid);
      return cid;
    }
    Registration entry(String cid, String team) {
      return service.registrations(cid).stream().filter(r -> r.teamId().equals(team)).findFirst().orElseThrow();
    }
    public void close() throws Exception { repository.close(); }
  }

  @Test
  @DisplayName("AR-01 All seven supported type and tournament combinations save and reload")
  void ar01AllSevenSupportedTypeAndTournamentCombinations() throws Exception {
    try (Fixture f = new Fixture()) {
      int count = 0;
      for (CompetitionType type : CompetitionType.values()) for (TournamentFormat format : TournamentFormat.values()) {
        if (type.supports(format)) {
          Competition c = f.create(type, format);
          Competition loaded = f.repository.load().competitions().get(c.id());
          assertTrue(loaded.type() == type && loaded.tournamentFormat() == format, "Type/format changed"); count++;
        }
      }
      assertTrue(count == 7, "Compatibility matrix changed unexpectedly");
    }
  }

  @Test
  @DisplayName("AR-02 Unsupported combinations reject without adding records or audit entries")
  void ar02UnsupportedCombinationsRejectWithoutAddingRecords() throws Exception {
    try (Fixture f = new Fixture()) {
      int count = f.service.competitions().size(), audit = f.service.audit().size();
      for (CompetitionType type : CompetitionType.values()) for (TournamentFormat format : TournamentFormat.values())
        if (!type.supports(format)) rejects("does not support", () -> f.create(type, format));
      assertTrue(count == f.service.competitions().size() && audit == f.service.audit().size(), "Rejected creation mutated state");
    }
  }

  @Test
  @DisplayName("AR-03 Null type or tournament and invalid quiz maxima reject")
  void ar03NullTypeOrTournamentAndInvalidQuiz() throws Exception {
    try (Fixture f = new Fixture()) {
      rejects("type", () -> f.create(null, TournamentFormat.SCORE_BASED));
      rejects("format", () -> f.create(CompetitionType.QUIZ, null));
      for (int max : new int[] {0, -1, 10001}) rejects("maximum", () -> f.service.createCompetition(
          "Quiz", "Invalid maximum", CompetitionType.QUIZ, TournamentFormat.SCORE_BASED, 8, 4, DEADLINE, Set.of("judge1"), max));
    }
  }

  @Test
  @DisplayName("AR-04 Students cannot create tournaments and other organizers cannot edit them")
  void ar04StudentsCannotCreateTournamentsAndOtherOrganizers() throws Exception {
    try (Fixture f = new Fixture()) {
      Competition c = f.create(CompetitionType.QUIZ, TournamentFormat.KNOCKOUT);
      f.login("student1"); rejects("role", () -> f.create(CompetitionType.QUIZ, TournamentFormat.KNOCKOUT));
      f.login("organizer2"); rejects("owning organizer", () -> f.service.editCompetition(c.id(), "Edited", "Description",
          CompetitionType.QUIZ, TournamentFormat.ROUND_ROBIN, 6, 4, DEADLINE, Set.of("judge1"), 25));
    }
  }

  @Test
  @DisplayName("AR-05 Draft type changes persist and registration freezes the configuration")
  void ar05DraftTypeChangesPersistAndRegistrationFreezes() throws Exception {
    try (Fixture f = new Fixture()) {
      Competition c = f.create(CompetitionType.PROJECT, TournamentFormat.SCORE_BASED);
      f.service.editCompetition(c.id(), "Quiz league", "Round-robin academic quiz", CompetitionType.QUIZ,
          TournamentFormat.ROUND_ROBIN, 5, 3, DEADLINE, Set.of("judge2"), 30);
      assertTrue(f.service.competition(c.id()).quizMaxPoints() == 30, "Settings not edited");
      f.service.advance(c.id());
      rejects("draft", () -> f.service.editCompetition(c.id(), "Quiz", "Updated", CompetitionType.QUIZ,
          TournamentFormat.SCORE_BASED, 8, 4, DEADLINE, Set.of("judge1"), 20));
    }
  }

  @Test
  @DisplayName("AR-06 Quiz ranking enters judging without submissions and rejects submitted work")
  void ar06QuizRankingEntersJudgingWithoutSubmissions() throws Exception {
    try (Fixture f = new Fixture()) {
      String cid = f.start(CompetitionType.QUIZ, TournamentFormat.SCORE_BASED, 3);
      f.login("student1"); rejects("not submissions", () -> f.service.submit(cid, "alpha", "Quiz", "Answers", "https://example.com"));
      f.login("organizer1"); f.service.advance(cid);
      assertTrue(f.service.competition(cid).phase() == Phase.JUDGING && f.service.submissions(cid).isEmpty(), "Incorrect quiz workflow");
    }
  }

  @Test
  @DisplayName("AR-07 Quiz points enforce lower upper and irrelevant-input boundaries")
  void ar07QuizPointsEnforceLowerUpperAndIrrelevant() throws Exception {
    try (Fixture f = new Fixture()) {
      f.login("judge2");
      for (int score : new int[] {-1, 21}) rejects("0", () -> f.service.evaluate("quiz", "alpha", score, 0, 0, "Official points"));
      rejects("only", () -> f.service.evaluate("quiz", "alpha", 10, 1, 0, "Official points"));
      rejects("only", () -> f.service.evaluate("quiz", "alpha", 10, 0, 1, "Official points"));
      f.service.evaluate("quiz", "alpha", 0, 0, 0, "Zero correct answers");
      f.service.evaluate("quiz", "alpha", 20, 0, 0, "All answers correct");
      assertTrue(f.service.evaluations("quiz").size() == 1 && f.service.evaluations("quiz").get(0).a() == 20, "Review replacement incorrect");
    }
  }

  @Test
  @DisplayName("AR-08 Quiz publication needs all results and equal top scores share first place")
  void ar08QuizPublicationNeedsAllResultsAndEqual() throws Exception {
    try (Fixture f = new Fixture()) {
      rejects("evaluations", () -> f.service.advance("quiz"));
      f.login("judge2");
      f.service.evaluate("quiz", "alpha", 20, 0, 0, "Official score");
      f.service.evaluate("quiz", "warriors", 20, 0, 0, "Official score");
      f.service.evaluate("quiz", "innovators", 0, 0, 0, "Official score");
      f.login("organizer1"); f.service.advance("quiz");
      List<Standing> rows = f.service.standings("quiz");
      assertTrue(rows.stream().map(Standing::rank).toList().equals(List.of(1, 1, 3)), "Quiz tied ranks incorrect");
      f.login("student1"); assertTrue(f.service.standings("quiz").size() == 3, "Published quiz hidden");
    }
  }

  @Test
  @DisplayName("AR-09 Quiz official result belongs to one assigned judge")
  void ar09QuizOfficialResultBelongsToOneAssigned() throws Exception {
    try (Fixture f = new Fixture()) {
      String cid = f.start(CompetitionType.QUIZ, TournamentFormat.SCORE_BASED, 2);
      f.service.advance(cid); f.login("judge1"); f.service.evaluate(cid, "alpha", 15, 0, 0, "Official score");
      f.login("judge2"); rejects("already owns", () -> f.service.evaluate(cid, "alpha", 16, 0, 0, "Overwrite attempt"));
      f.login("judge3"); rejects("not assigned", () -> f.service.evaluate(cid, "warriors", 16, 0, 0, "Unassigned attempt"));
    }
  }

  @Test
  @DisplayName("AR-10 Students cannot see provisional league tables or enter match scores")
  void ar10StudentsCannotSeeProvisionalLeagueTables() throws Exception {
    try (Fixture f = new Fixture()) {
      f.login("student1");
      rejects("released", () -> f.service.leagueStandings("league"));
      rejects("released", () -> f.service.standingsCsv("league"));
      Match m = f.service.matches("league").get(0);
      rejects("role", () -> f.service.recordMatchScore(m.id(), 1, 0));
      f.login("judge1"); rejects("not assigned", () -> f.service.recordMatchScore(m.id(), 1, 0));
    }
  }

  @Test
  @DisplayName("AR-11 All 2 through 16 team knockout brackets finish with exactly n minus one played matches")
  void ar11All2Through16TeamKnockoutBrackets() throws Exception {
    TournamentRules rules = TournamentRules.forFormat(TournamentFormat.KNOCKOUT);
    for (int count = 2; count <= 16; count++) {
      List<String> teams = IntStream.range(0, count).mapToObj(i -> "T" + i).toList();
      List<Match> matches = new ArrayList<>(rules.start("knockout", teams));
      assertTrue(matches.stream().filter(Match::bye).allMatch(Match::decided), "Bye did not advance");
      int safety = 0;
      while (!rules.matchesComplete(matches)) {
        assertTrue(++safety <= 5, "Bracket failed to finish");
        for (int i = 0; i < matches.size(); i++) if (!matches.get(i).decided()) matches.set(i, matches.get(i).winner(matches.get(i).leftTeamId()));
        matches.addAll(rules.nextRound("knockout", matches));
      }
      assertTrue(matches.stream().filter(m -> !m.bye()).count() == count - 1, "Wrong number of played matches for " + count);
      assertTrue(matches.stream().map(Match::id).distinct().count() == matches.size(), "Duplicate ID");
      assertTrue(rules.nextRound("knockout", matches).isEmpty(), "Final generated another round");
      List<Standing> standings = rules.standings(teams, matches, t -> t);
      assertTrue(standings.get(0).rank() == 1 && standings.get(0).detail().equals("Champion")
          && standings.get(1).rank() == 2, "Bye distorted champion ranking");
    }
  }

  @Test
  @DisplayName("AR-12 Tournament entrants reject duplicate null too-small and oversized lists")
  void ar12TournamentEntrantsRejectDuplicateNullTooSmall() throws Exception {
    for (TournamentFormat format : List.of(TournamentFormat.KNOCKOUT, TournamentFormat.ROUND_ROBIN)) {
      TournamentRules rules = TournamentRules.forFormat(format);
      for (List<String> ids : List.of(List.<String>of(), List.of("a"), List.of("a", "a"),
          Arrays.asList("a", null), IntStream.range(0, 17).mapToObj(String::valueOf).toList()))
        rejects("distinct", () -> rules.start("invalid", ids));
    }
  }

  @Test
  @DisplayName("AR-13 Three-team quiz knockout records points advances byes and publishes a champion")
  void ar13ThreeTeamQuizKnockoutRecordsPointsAdvances() throws Exception {
    try (Fixture f = new Fixture()) {
      String cid = f.start(CompetitionType.QUIZ, TournamentFormat.KNOCKOUT, 3);
      assertTrue(f.service.matches(cid).stream().filter(Match::bye).count() == 1, "Missing bye");
      f.login("judge1"); Match first = f.service.matches(cid).stream().filter(m -> !m.bye()).findFirst().orElseThrow();
      rejects("draw", () -> f.service.recordMatchScore(first.id(), 10, 10));
      rejects("scores", () -> f.service.recordWinner(first.id(), first.leftTeamId()));
      rejects("0", () -> f.service.recordMatchScore(first.id(), 21, 0));
      f.service.recordMatchScore(first.id(), 15, 12);
      Match last = f.service.matches(cid).stream().filter(m -> !m.decided()).findFirst().orElseThrow();
      assertTrue(last.round() == 2, "Next round not generated");
      f.service.recordMatchScore(last.id(), 20, 19);
      f.login("organizer1"); f.service.advance(cid); f.service.advance(cid);
      assertTrue(f.service.standings(cid).get(0).teamId().equals("alpha"), "Wrong champion after bye");
    }
  }

  @Test
  @DisplayName("AR-14 Five-team general knockout preserves winner selection and rejects repeated results")
  void ar14FiveTeamGeneralKnockoutPreservesWinnerSelection() throws Exception {
    try (Fixture f = new Fixture()) {
      String cid = f.start(CompetitionType.MATCH, TournamentFormat.KNOCKOUT, 5);
      rejects("every bracket", () -> f.service.advance(cid));
      f.login("judge1");
      while (f.service.matches(cid).stream().anyMatch(m -> !m.decided())) {
        Match match = f.service.matches(cid).stream().filter(m -> !m.decided()).findFirst().orElseThrow();
        rejects("confirmed winner", () -> f.service.recordMatchScore(match.id(), 1, 0));
        f.service.recordWinner(match.id(), match.leftTeamId());
        int count = f.service.matches(cid).size();
        rejects("already final", () -> f.service.recordWinner(match.id(), match.leftTeamId()));
        assertTrue(count == f.service.matches(cid).size(), "Duplicate round generated");
      }
      f.login("organizer1"); f.service.advance(cid); f.service.advance(cid);
      assertTrue(f.service.standings(cid).get(0).detail().equals("Champion"), "Champion missing");
    }
  }

  @Test
  @DisplayName("AR-15 All 2 through 16 team league schedules contain every pair once with no round collisions")
  void ar15All2Through16TeamLeagueSchedules() throws Exception {
    TournamentRules rules = TournamentRules.forFormat(TournamentFormat.ROUND_ROBIN);
    for (int count = 2; count <= 16; count++) {
      List<String> teams = IntStream.range(0, count).mapToObj(i -> "T" + i).toList();
      List<Match> matches = rules.start("league", teams);
      assertTrue(matches.size() == count * (count - 1) / 2, "Wrong fixture count");
      Set<Set<String>> pairs = new HashSet<>(); Map<Integer, Set<String>> rounds = new HashMap<>();
      for (Match m : matches) {
        assertTrue(!m.bye() && !m.decided(), "Unexpected fixture bye or result");
        assertTrue(pairs.add(Set.of(m.leftTeamId(), m.rightTeamId())), "Repeated pair");
        Set<String> playing = rounds.computeIfAbsent(m.round(), r -> new HashSet<>());
        assertTrue(playing.add(m.leftTeamId()) && playing.add(m.rightTeamId()), "Team scheduled twice in same round");
      }
      for (String team : teams) assertTrue(matches.stream().filter(m -> team.equals(m.leftTeamId()) || team.equals(m.rightTeamId())).count() == count - 1, "Missing opponent");
    }
  }

  @Test
  @DisplayName("AR-16 League win draw loss counters and 3-1-0 points are accurate")
  void ar16LeagueWinDrawLossCountersAnd3() throws Exception {
    List<Match> matches = List.of(new Match("1", "L", 1, "a", "b", null).result(2, 0),
        new Match("2", "L", 2, "a", "c", null).result(1, 1),
        new Match("3", "L", 3, "b", "c", null).result(3, 2));
    List<LeagueStanding> table = new RoundRobinRules().table(List.of("a", "b", "c"), matches, t -> t);
    LeagueStanding top = table.get(0);
    assertTrue(top.teamId().equals("a") && top.points() == 4 && top.won() == 1 && top.drawn() == 1 && top.lost() == 0 && top.played() == 2, "Top counters wrong");
    assertTrue(top.scored() == 3 && top.conceded() == 1 && top.difference() == 2, "Scores wrong");
    assertTrue(table.get(1).points() == 3 && table.get(2).points() == 1, "3-1-0 wrong");
  }

  @Test
  @DisplayName("AR-17 League tied points use wins then score difference and scores for")
  void ar17LeagueTiedPointsUseWinsThenScore() throws Exception {
    RoundRobinRules rules = new RoundRobinRules();
    List<Match> cycle = List.of(new Match("1", "L", 1, "a", "b", null).result(3, 0),
        new Match("2", "L", 2, "b", "c", null).result(2, 0), new Match("3", "L", 3, "c", "a", null).result(1, 0));
    assertTrue(rules.table(List.of("a", "b", "c"), cycle, t -> t).get(0).teamId().equals("a"), "Difference tie-break failed");
    List<Match> even = List.of(new Match("1", "L", 1, "a", "b", null).result(2, 1),
        new Match("2", "L", 2, "b", "c", null).result(4, 3), new Match("3", "L", 3, "c", "a", null).result(6, 5));
    assertTrue(rules.table(List.of("a", "b", "c"), even, t -> t).get(0).teamId().equals("c"), "Scores-for tie-break failed");
    List<Match> wins = List.of(new Match("1", "L", 1, "a", "x", null).result(1, 0),
        new Match("2", "L", 2, "b", "x", null).result(9, 9), new Match("3", "L", 3, "b", "y", null).result(8, 8),
        new Match("4", "L", 4, "b", "z", null).result(7, 7));
    assertTrue(rules.table(List.of("a", "b", "x", "y", "z"), wins, t -> t).get(0).teamId().equals("a"), "Wins tie-break failed");
  }

  @Test
  @DisplayName("AR-18 Completely tied league teams share the rank and are listed by name then stable ID")
  void ar18CompletelyTiedLeagueTeamsShareRank() throws Exception {
    List<Match> draw = List.of(new Match("1", "L", 1, "a", "b", null).result(0, 0));
    RoundRobinRules rules = new RoundRobinRules();
    assertTrue(rules.table(List.of("b", "a"), draw, t -> t.equals("a") ? "Zebra" : "alpha").get(0).teamId().equals("b"), "Name tie-break failed");
    assertTrue(rules.table(List.of("b", "a"), draw, t -> "Same").get(0).teamId().equals("a"), "ID tie-break failed");
    assertTrue(rules.table(List.of("b", "a"), draw, t -> t).stream().allMatch(s -> s.rank() == 1), "Tied teams do not share the rank");
  }

  @Test
  @DisplayName("AR-19 League cannot certify early and completed fixtures publish and export full statistics")
  void ar19LeagueCannotCertifyEarlyAndCompletedFixtures() throws Exception {
    try (Fixture f = new Fixture()) {
      rejects("every league", () -> f.service.advance("league"));
      f.login("judge3");
      for (Match m : f.service.matches("league")) f.service.recordMatchScore(m.id(), 2, 1);
      Match decided = f.service.matches("league").get(0);
      rejects("already final", () -> f.service.recordMatchScore(decided.id(), 0, 0));
      assertTrue(f.service.matches("league").size() == 3, "League created duplicate fixtures");
      f.login("organizer1"); f.service.advance("league"); f.service.advance("league");
      f.login("student1"); assertTrue(f.service.leagueStandings("league").size() == 3, "Published table missing");
      String csv = f.service.standingsCsv("league");
      assertTrue(csv.startsWith("Rank,Team,Played,Wins,Draws,Losses,Scored,Conceded,Difference,Points") && csv.lines().count() == 4, "Incomplete league CSV");
    }
  }

  @Test
  @DisplayName("AR-20 Quiz leagues accept draws within configured points and reject out-of-range scores")
  void ar20QuizLeaguesAcceptDrawsWithinConfiguredPoints() throws Exception {
    try (Fixture f = new Fixture()) {
      String cid = f.start(CompetitionType.QUIZ, TournamentFormat.ROUND_ROBIN, 2);
      f.login("judge1"); Match m = f.service.matches(cid).get(0);
      rejects("0", () -> f.service.recordMatchScore(m.id(), -1, 0));
      rejects("0", () -> f.service.recordMatchScore(m.id(), 0, 21));
      f.service.recordMatchScore(m.id(), 20, 20);
      assertTrue(f.service.matches(cid).get(0).drawn(), "Draw not stored");
      f.login("organizer1"); f.service.advance(cid); f.service.advance(cid);
      assertTrue(f.service.leagueStandings(cid).stream().allMatch(s -> s.points() == 1), "Draw points incorrect");
    }
  }

  @Test
  @DisplayName("AR-21 General league scoring rejects values above the supported limit")
  void ar21GeneralLeagueScoringRejectsValuesAboveSupported() throws Exception {
    try (Fixture f = new Fixture()) {
      f.login("judge3"); Match m = f.service.matches("league").get(0);
      rejects("0", () -> f.service.recordMatchScore(m.id(), 10001, 0));
      rejects("scores", () -> f.service.recordWinner(m.id(), m.leftTeamId()));
      f.service.recordMatchScore(m.id(), 10000, 0);
      assertTrue(f.service.matches("league").get(0).leftScore() == 10000, "Boundary rejected");
    }
  }

  @Test
  @DisplayName("AR-22 Failed match write rolls back the result new round and audit then succeeds on retry")
  void ar22FailedMatchWriteRollsBackResultNew() throws Exception {
    try (Fixture f = new Fixture()) {
      String cid = f.start(CompetitionType.QUIZ, TournamentFormat.KNOCKOUT, 3);
      int audit = f.service.audit().size(); f.login("judge1");
      Match m = f.service.matches(cid).stream().filter(x -> !x.decided()).findFirst().orElseThrow();
      byte[] original = Files.readAllBytes(f.file); Path blocker = Path.of(f.file + ".tmp");
      Files.createDirectory(blocker); Files.writeString(blocker.resolve("block"), "Prevent file replacement");
      rejects("no changes", () -> f.service.recordMatchScore(m.id(), 20, 19));
      assertTrue(Arrays.equals(original, Files.readAllBytes(f.file)), "Failed save changed disk");
      assertTrue(f.service.matches(cid).size() == 2 && f.service.matches(cid).stream().filter(x -> !x.decided()).count() == 1, "Failed result leaked");
      f.login("organizer1"); assertTrue(f.service.audit().size() == audit, "Failed audit leaked");
      Files.delete(blocker.resolve("block")); Files.delete(blocker); f.login("judge1"); f.service.recordMatchScore(m.id(), 20, 19);
      assertTrue(f.service.matches(cid).size() == 3, "Retry did not generate final");
    }
  }

  @Test
  @DisplayName("AR-23 Failed league write leaves standings and fixture unchanged")
  void ar23FailedLeagueWriteLeavesStandingsAndFixture() throws Exception {
    try (Fixture f = new Fixture()) {
      List<LeagueStanding> before = f.service.leagueStandings("league");
      f.login("judge3"); Match m = f.service.matches("league").get(0); f.repository.close();
      rejects("no changes", () -> f.service.recordMatchScore(m.id(), 1, 0));
      f.login("organizer1"); assertTrue(before.equals(f.service.leagueStandings("league")), "Failed score changed standings");
      try (Repository reopened = new Repository(f.file)) {
        assertTrue(!reopened.load().matches().get(m.id()).decided(), "Failed score persisted");
      }
    }
  }

  @Test
  @DisplayName("AR-24 Quiz and league results survive a complete repository restart")
  void ar24QuizAndLeagueResultsSurviveCompleteRepository() throws Exception {
    Path file;
    try (Fixture f = new Fixture()) {
      file = f.file; f.login("judge2"); f.service.evaluate("quiz", "alpha", 17, 0, 0, "Official score");
      f.login("judge3"); Match m = f.service.matches("league").get(0); f.service.recordMatchScore(m.id(), 2, 2);
    }
    try (Repository repository = new Repository(file)) {
      ArenaService restarted = new ArenaService(repository, false, CLOCK);
      restarted.login("organizer1@campus.test", "Campus@2026");
      assertTrue(restarted.evaluations("quiz").get(0).a() == 17, "Quiz points lost");
      assertTrue(restarted.matches("league").get(0).drawn(), "Draw lost");
      assertTrue(restarted.leagueStandings("league").stream().mapToInt(LeagueStanding::points).sum() == 2, "Draw standings lost");
    }
  }

  @Test
  @DisplayName("AR-25 Legacy bytes migrate without rewriting on read and save as schema two")
  void ar25LegacyBytesMigrateWithoutRewritingOnRead() throws Exception {
    Path source = Path.of("src/test/resources/legacy-campus-v1.bin"); byte[] old = Files.readAllBytes(source);
    Path copy = Files.createTempDirectory(temp, "legacy-arena-").resolve("campus.bin"); Files.write(copy, old);
    try (Repository repository = new Repository(copy)) {
      State migrated = repository.load();
      assertTrue(Arrays.equals(old, Files.readAllBytes(copy)), "Read rewrote legacy data");
      assertTrue(migrated.schema() == 2, "Schema not upgraded");
      for (Competition c : migrated.competitions().values()) {
        assertTrue(c.type() == legacyType(c.format()) && c.tournamentFormat() == legacyTournament(c.format()), "Legacy format misinterpreted");
      }
      repository.save(migrated);
    }
    try (Repository repository = new Repository(copy)) {
      State loaded = repository.load(); assertTrue(loaded.schema() == 2 && !loaded.users().isEmpty(), "Migration lost records");
    }
    assertTrue(Arrays.equals(old, Files.readAllBytes(source)), "Original fixture changed");
  }

  @Test
  @DisplayName("AR-26 Legacy active knockout continues to champion in Arena")
  void ar26LegacyActiveKnockoutContinuesToChampion() throws Exception {
    Path copy = Files.createTempDirectory(temp, "legacy-workflow-").resolve("campus.bin");
    Files.copy(Path.of("src/test/resources/legacy-active-v1.bin"), copy);
    try (Repository repository = new Repository(copy)) {
      ArenaService service = new ArenaService(repository, false, CLOCK);
      service.login("judge3@campus.test", "Campus@2026");
      while (service.matches("robotics").stream().anyMatch(m -> !m.decided())) {
        Match m = service.matches("robotics").stream().filter(x -> !x.decided()).findFirst().orElseThrow();
        service.recordWinner(m.id(), m.leftTeamId());
      }
      service.login("organizer1@campus.test", "Campus@2026");
      service.advance("robotics"); service.advance("robotics");
      assertTrue(service.standings("robotics").get(0).detail().equals("Champion"), "Legacy champion missing");
    }
  }

  @Test
  @DisplayName("AR-27 Failed quiz write restores the prior evaluation")
  void ar27FailedQuizWriteRestoresPriorEvaluation() throws Exception {
    try (Fixture f = new Fixture()) {
      f.login("judge2"); f.service.evaluate("quiz", "alpha", 10, 0, 0, "Original result"); f.repository.close();
      rejects("no changes", () -> f.service.evaluate("quiz", "alpha", 20, 0, 0, "Unsaved change"));
      assertTrue(f.service.evaluations("quiz").get(0).a() == 10, "Failed quiz edit leaked");
    }
  }

  @Test
  @DisplayName("AR-28 Match scores cannot change after publication and archived events cannot advance")
  void ar28MatchScoresCannotChangeAfterPublication() throws Exception {
    try (Fixture f = new Fixture()) {
      String cid = f.start(CompetitionType.QUIZ, TournamentFormat.ROUND_ROBIN, 2);
      f.login("judge1"); Match m = f.service.matches(cid).get(0); f.service.recordMatchScore(m.id(), 2, 1);
      f.login("organizer1"); f.service.advance(cid); f.service.advance(cid); f.service.advance(cid);
      rejects("archived", () -> f.service.advance(cid));
      f.login("judge1"); rejects("active", () -> f.service.recordMatchScore(m.id(), 0, 0));
    }
  }

  @Test
  @DisplayName("AR-29 Leftover temporary file from a crash does not block later saves")
  void ar29LeftoverTemporaryFileFromCrash() throws Exception {
    try (Fixture f = new Fixture()) {
      Path leftover = Path.of(f.file + ".tmp"); Files.writeString(leftover, "half-written");
      f.login("student9"); f.service.createTeam("After the crash");
      assertTrue(Files.notExists(leftover), "Temporary file left behind");
      assertTrue(f.repository.load().teams().values().stream().anyMatch(t -> t.name().equals("After the crash")), "Team not on disk");
    }
  }

  @Test
  @DisplayName("AR-30 Closed repository never removes another process's temporary file")
  void ar30ClosedRepositoryNeverRemovesAnotherProcesssTemporary() throws Exception {
    try (Fixture f = new Fixture()) {
      Path other = Path.of(f.file + ".tmp"); Files.writeString(other, "being written");
      f.login("student9"); f.repository.close();
      rejects("no changes", () -> f.service.createTeam("Without the lock"));
      assertTrue(Files.readString(other).equals("being written"), "Temporary file touched without the lock");
    }
  }

  @Test
  @DisplayName("AR-31 Judging starts after the deadline and a team without a submission is listed last")
  void ar31JudgingStartsAfterDeadlineAndTeam() throws Exception {
    for (CompetitionType type : List.of(CompetitionType.PROJECT, CompetitionType.PROGRAMMING)) try (Fixture f = new Fixture()) {
      String cid = f.start(type, TournamentFormat.SCORE_BASED, 3);
      f.submit(cid, 0); f.submit(cid, 2);
      f.login("organizer1"); rejects("every registered team", () -> f.service.advance(cid));
      ArenaService late = f.afterDeadline();
      as(late, "organizer1"); late.advance(cid);
      rejects("evaluations", () -> late.advance(cid));
      for (String judge : type == CompetitionType.PROJECT ? List.of("judge1", "judge2") : List.of("judge1")) {
        as(late, judge); late.evaluate(cid, "alpha", 5, 5, 5, "Reviewed"); late.evaluate(cid, "innovators", 9, 5, 5, "Reviewed");
        rejects("submission is required", () -> late.evaluate(cid, "warriors", 5, 5, 5, "Nothing to review"));
      }
      as(late, "organizer1"); late.advance(cid);
      as(late, "student3"); List<Standing> rows = late.standings(cid);
      assertTrue(rows.stream().map(Standing::teamId).toList().equals(List.of("innovators", "alpha", "warriors")), "Wrong order: " + rows);
      assertTrue(rows.stream().map(Standing::ranked).toList().equals(List.of(true, true, false)), "Missing team was ranked");
      assertTrue(rows.get(2).detail().equals("No submission"), "Missing team not explained");
      assertTrue(late.standingsCsv(cid).endsWith("\r\n,\"Code Warriors\",,\"No submission\"\r\n"), "CSV disagrees: " + late.standingsCsv(cid));
    }
  }

  @Test
  @DisplayName("AR-32 Judging cannot start after the deadline when nobody submitted")
  void ar32JudgingCannotStartAfterDeadlineWhenNobody() throws Exception {
    try (Fixture f = new Fixture()) {
      String cid = f.start(CompetitionType.PROJECT, TournamentFormat.SCORE_BASED, 2);
      ArenaService late = f.afterDeadline(); as(late, "organizer1");
      rejects("no team submitted", () -> late.advance(cid));
      assertTrue(late.competition(cid).phase() == Phase.ACTIVE, "Phase changed");
      assertTrue(late.standings(cid).isEmpty(), "Teams listed before judging started");
    }
  }

  @Test
  @DisplayName("AR-33 Extending the deadline reopens a registration that ran out of time")
  void ar33ExtendingDeadlineReopensRegistrationThatRanOut() throws Exception {
    try (Fixture f = new Fixture()) {
      String cid = f.create(CompetitionType.PROJECT, TournamentFormat.SCORE_BASED).id();
      rejects("registration", () -> f.service.extendDeadline(cid, DEADLINE.plusDays(1)));
      f.service.advance(cid); f.login("student1"); f.service.register(cid, "alpha");
      f.login("organizer1");
      rejects("later", () -> f.service.extendDeadline(cid, DEADLINE));
      rejects("later", () -> f.service.extendDeadline(cid, DEADLINE.minusMinutes(1)));
      ArenaService late = f.afterDeadline();
      as(late, "student3"); rejects("deadline has passed", () -> late.register(cid, "warriors"));
      rejects("owning organizer", () -> late.extendDeadline(cid, DEADLINE.plusDays(1)));
      as(late, "organizer2"); rejects("owning organizer", () -> late.extendDeadline(cid, DEADLINE.plusDays(1)));
      as(late, "organizer1");
      rejects("future", () -> late.extendDeadline(cid, null));
      rejects("future", () -> late.extendDeadline(cid, DEADLINE.plusMinutes(30)));
      late.extendDeadline(cid, DEADLINE.plusDays(1));
      assertTrue(late.audit().get(late.audit().size() - 1).action().startsWith("Extended deadline"), "Not in the audit log");
      as(late, "student3"); late.register(cid, "warriors");
      as(late, "organizer1"); late.advance(cid);
      assertTrue(late.competition(cid).phase() == Phase.ACTIVE, "Competition did not start");
      assertTrue(f.repository.load().competitions().get(cid).deadline().equals(DEADLINE.plusDays(1)), "Deadline not on disk");
    }
  }

  @Test
  @DisplayName("AR-34 An administrator can extend an active competition so a late team can submit")
  void ar34AdministratorCanExtendActiveCompetitionSoLate() throws Exception {
    try (Fixture f = new Fixture()) {
      String cid = f.start(CompetitionType.PROGRAMMING, TournamentFormat.SCORE_BASED, 2);
      ArenaService late = f.afterDeadline(); as(late, "admin"); late.extendDeadline(cid, DEADLINE.plusDays(1));
      for (int i = 0; i < 2; i++) { as(late, CAPTAINS[i]); late.submit(cid, TEAMS[i], "Project", "Done", "https://example.com"); }
      as(late, "admin"); late.advance(cid);
      rejects("registration", () -> late.extendDeadline(cid, DEADLINE.plusDays(2)));
    }
  }

  @Test
  @DisplayName("AR-35 A competition can be cancelled in every phase before publication and then stays closed")
  void ar35CompetitionCanBeCancelledInEveryPhase() throws Exception {
    try (Fixture f = new Fixture()) {
      String draft = f.create(CompetitionType.PROJECT, TournamentFormat.SCORE_BASED).id();
      for (String cid : List.of(draft, "hackathon", "league", "quiz")) {
        f.login("organizer1"); f.service.cancel(cid);
        assertTrue(f.service.competition(cid).phase() == Phase.CANCELLED, "Not cancelled: " + cid);
        assertTrue(f.service.audit().get(f.service.audit().size() - 1).action().startsWith("Cancelled competition"), "Not in the audit log");
        rejects("cancelled", () -> f.service.advance(cid));
        rejects("cancelled", () -> f.service.cancel(cid));
        rejects("extended only", () -> f.service.extendDeadline(cid, DEADLINE.plusDays(1)));
        rejects("no results", () -> f.service.standings(cid));
        rejects("no results", () -> f.service.standingsCsv(cid));
        f.login("student1"); rejects("no results", () -> f.service.standings(cid));
      }
      rejects("no results", () -> f.service.leagueStandings("league"));
      f.login("judge3"); Match m = f.service.matches("league").get(0);
      rejects("active", () -> f.service.recordMatchScore(m.id(), 1, 0));
      f.login("student9"); rejects("not open", () -> f.service.register("hackathon", "nova"));
      assertTrue(f.repository.load().competitions().get("league").phase() == Phase.CANCELLED, "Cancellation not on disk");
    }
  }

  @Test
  @DisplayName("AR-36 Published events cannot be cancelled and only the owner or an admin may cancel")
  void ar36PublishedEventsCannotBeCancelledAndOnly() throws Exception {
    try (Fixture f = new Fixture()) {
      rejects("published", () -> f.service.cancel("programming"));
      f.service.advance("programming"); rejects("published", () -> f.service.cancel("programming"));
      for (String user : List.of("organizer2", "judge1", "student1")) {
        f.login(user); rejects("owning organizer", () -> f.service.cancel("hackathon"));
      }
      f.login("admin"); f.service.cancel("hackathon");
      assertTrue(f.service.competition("hackathon").phase() == Phase.CANCELLED, "Admin could not cancel");
    }
  }

  @Test
  @DisplayName("AR-37 Archiving unlocks the roster and old results keep the original members")
  void ar37ArchivingUnlocksRosterAndOldResultsKeep() throws Exception {
    try (Fixture f = new Fixture()) {
      String cid = f.start(CompetitionType.QUIZ, TournamentFormat.SCORE_BASED, 5);
      f.login("student10"); rejects("locked", () -> f.service.leaveTeam("nova"));
      f.login("student8"); rejects("locked", () -> f.service.requestToJoin("nova"));
      f.login("organizer1"); f.service.advance(cid); f.login("judge1");
      for (String team : TEAMS) f.service.evaluate(cid, team, 10, 0, 0, "Official score");
      f.login("organizer1"); f.service.advance(cid);
      f.login("student10"); rejects("locked", () -> f.service.leaveTeam("nova"));
      f.login("organizer1"); f.service.advance(cid);
      f.login("student10"); f.service.leaveTeam("nova");
      assertTrue(f.service.evaluations(cid).stream().map(Evaluation::teamId).toList().equals(List.of("nova")), "Former member lost the feedback");
      f.login("student8"); f.service.requestToJoin("nova");
      f.login("student9"); f.service.acceptJoinRequest(f.service.joinRequests().get(0).id()); f.login("student8");
      assertTrue(f.service.evaluations(cid).stream().map(Evaluation::teamId).toList().equals(List.of("circuit")), "New member sees old feedback");
      assertTrue(f.service.team("nova").members().equals(List.of("student9", "student8")), "Roster did not change");
      Registration stored = f.repository.load().registrations().values().stream()
          .filter(r -> r.competitionId().equals(cid) && r.teamId().equals("nova")).findFirst().orElseThrow();
      assertTrue(List.of("student9", "student10").equals(stored.members()), "Original roster lost: " + stored.members());
    }
  }

  @Test
  @DisplayName("AR-38 Cancelling unlocks the roster and former members still see their submission")
  void ar38CancellingUnlocksRosterAndFormerMembers() throws Exception {
    try (Fixture f = new Fixture()) {
      String cid = f.start(CompetitionType.PROJECT, TournamentFormat.SCORE_BASED, 5);
      f.submit(cid, 4); f.login("organizer1"); f.service.cancel(cid);
      f.login("student10"); f.service.leaveTeam("nova");
      assertTrue(f.service.submissions(cid).size() == 1, "Former member lost the submission");
      f.login("student2"); rejects("locked", () -> f.service.leaveTeam("alpha"));
    }
  }

  @Test
  @DisplayName("AR-39 Old files without stored rosters use the members the team has when loaded")
  void ar39OldFilesWithoutStoredRostersUseMembers() throws Exception {
    for (String name : List.of("legacy-campus-v1.bin", "legacy-active-v1.bin")) {
      Path copy = Files.createTempDirectory(temp, "legacy-roster-").resolve("campus.bin");
      Files.copy(Path.of("src/test/resources").resolve(name), copy);
      try (Repository repository = new Repository(copy)) {
        State old = repository.load();
        assertTrue(!old.registrations().isEmpty(), "Fixture has no registrations");
        for (Registration r : old.registrations().values())
          assertTrue(old.teams().get(r.teamId()).members().equals(r.members()), name + ": no roster for " + r.id());
      }
    }
  }

  @Test
  @DisplayName("AR-40 Only the captain decides who joins a team")
  void ar40OnlyCaptainDecidesWhoJoinsTeam() throws Exception {
    try (Fixture f = new Fixture()) {
      rejects("role", () -> f.service.requestToJoin("nova"));
      f.login("student10"); rejects("already belong", () -> f.service.requestToJoin("nova"));
      f.login("student1"); f.service.requestToJoin("nova");
      assertTrue(f.service.team("nova").members().size() == 2, "Student joined without permission");
      rejects("already asked", () -> f.service.requestToJoin("nova"));
      assertTrue(f.service.joinRequests().size() == 1, "Student cannot see the own request");
      String request = f.service.joinRequests().get(0).id();
      rejects("captain", () -> f.service.acceptJoinRequest(request));
      f.login("student10"); assertTrue(f.service.joinRequests().isEmpty(), "Another member sees the request");
      rejects("captain", () -> f.service.declineJoinRequest(request));
      f.login("student9"); f.service.acceptJoinRequest(request);
      assertTrue(f.service.team("nova").members().contains("student1") && f.service.joinRequests().isEmpty(), "Request not accepted");
      rejects("no longer", () -> f.service.acceptJoinRequest(request));
      f.login("student2"); f.service.requestToJoin("nova");
      f.login("student9"); f.service.declineJoinRequest(f.service.joinRequests().get(0).id());
      assertTrue(!f.service.team("nova").members().contains("student2") && f.service.joinRequests().isEmpty(), "Request not declined");
      f.login("student2"); f.service.requestToJoin("nova");
      assertTrue(f.repository.load().joinRequests().size() == 1, "Request not on disk");
    }
  }

  @Test
  @DisplayName("AR-41 A request cannot be accepted while the roster is locked")
  void ar41RequestCannotBeAcceptedWhileRoster() throws Exception {
    try (Fixture f = new Fixture()) {
      f.login("student1"); f.service.requestToJoin("nova");
      f.login("student9"); f.service.register("hackathon", "nova");
      String request = f.service.joinRequests().get(0).id();
      rejects("locked", () -> f.service.acceptJoinRequest(request));
      f.service.withdraw("hackathon", "nova"); f.service.acceptJoinRequest(request);
      assertTrue(f.service.team("nova").members().size() == 3, "Request lost while locked");
    }
  }

  @Test
  @DisplayName("AR-42 Files saved before join requests existed load and accept new requests")
  void ar42FilesSavedBeforeJoinRequestsExistedLoad() throws Exception {
    for (String name : List.of("legacy-campus-v1.bin", "legacy-active-v1.bin")) {
      Path copy = Files.createTempDirectory(temp, "legacy-requests-").resolve("campus.bin");
      Files.copy(Path.of("src/test/resources").resolve(name), copy);
      try (Repository repository = new Repository(copy)) {
        ArenaService service = new ArenaService(repository, false, CLOCK);
        as(service, "student7"); assertTrue(service.joinRequests().isEmpty(), "Old file has requests");
        String team = service.createTeam("Later team").id();
        as(service, "student8"); service.requestToJoin(team);
        assertTrue(repository.load().joinRequests().size() == 1, name + ": request not saved");
      }
    }
  }

  @Test
  @DisplayName("AR-43 A captain hands the team over and may then leave")
  void ar43CaptainHandsTeamOverAndMayThen() throws Exception {
    try (Fixture f = new Fixture()) {
      String old = f.archivedQuiz(), running = f.start(CompetitionType.PROJECT, TournamentFormat.SCORE_BASED, 5);
      f.login("student10"); rejects("captain", () -> f.service.transferCaptaincy("nova", "student10"));
      f.login("student9");
      rejects("another member", () -> f.service.transferCaptaincy("nova", "student1"));
      rejects("another member", () -> f.service.transferCaptaincy("nova", "student9"));
      f.service.transferCaptaincy("nova", "student10");
      rejects("captain", () -> f.service.submit(running, "nova", "Project", "Done", "https://example.com"));
      f.login("student10"); f.service.submit(running, "nova", "Project", "Done", "https://example.com");
      assertTrue(f.entry(old, "nova").captainId().equals("student9"), "Archived event shows the new captain");
      assertTrue(f.entry(running, "nova").captainId().equals("student10"), "Running event shows the old captain");
      f.login("organizer1"); f.service.cancel(running);
      f.login("student9"); f.service.leaveTeam("nova");
      assertTrue(f.repository.load().teams().get("nova").members().equals(List.of("student10")), "Former captain still in the team");
    }
  }

  @Test
  @DisplayName("AR-44 A deleted team disappears but its old results stay")
  void ar44DeletedTeamDisappearsButOldResultsStay() throws Exception {
    try (Fixture f = new Fixture()) {
      String old = f.archivedQuiz();
      f.login("student1"); rejects("locked", () -> f.service.deleteTeam("alpha")); f.service.requestToJoin("nova");
      f.login("student10"); rejects("captain", () -> f.service.deleteTeam("nova"));
      f.login("student9"); f.service.deleteTeam("nova");
      assertTrue(f.service.teams().stream().noneMatch(t -> t.id().equals("nova")), "Deleted team still listed");
      assertTrue(f.service.standings(old).stream().anyMatch(s -> s.team().equals("Nova Labs")), "Old result lost the team");
      assertTrue(f.service.standingsCsv(old).contains("Nova Labs"), "Old CSV lost the team");
      assertTrue(f.service.evaluations(old).size() == 1, "Former member lost the feedback");
      rejects("deleted", () -> f.service.register("hackathon", "nova"));
      rejects("deleted", () -> f.service.deleteTeam("nova"));
      assertTrue(!f.service.createTeam("Nova Labs").id().equals("nova"), "Name cannot be used again");
      f.login("student1"); assertTrue(f.service.joinRequests().isEmpty(), "Request for a deleted team remains");
      rejects("deleted", () -> f.service.requestToJoin("nova"));
      assertTrue(new ArenaService(f.repository, false, CLOCK) != null && f.repository.load().teams().get("nova").closed(), "Deletion not on disk");
    }
  }

  @Test
  @DisplayName("AR-45 A tied league has joint champions and a tie below them shares its rank")
  void ar45TiedLeagueHasJointChampionsAndTie() throws Exception {
    try (Fixture f = new Fixture()) {
      f.login("judge3"); for (Match m : f.service.matches("league")) f.service.recordMatchScore(m.id(), 1, 1);
      f.login("organizer1"); List<Standing> rows = f.service.standings("league");
      assertTrue(rows.stream().allMatch(s -> s.rank() == 1 && s.detail().startsWith("Joint champion · ")), "Not joint champions: " + rows);
      assertTrue(f.service.standingsCsv("league").lines().skip(1).allMatch(l -> l.startsWith("1,")), "CSV ranks differ");
    }
    List<Match> matches = List.of(new Match("1", "L", 1, "a", "b", null).result(2, 0),
        new Match("2", "L", 2, "a", "c", null).result(2, 0), new Match("3", "L", 3, "b", "c", null).result(1, 1));
    List<Standing> rows = new RoundRobinRules().standings(List.of("c", "b", "a"), matches, t -> t);
    assertTrue(rows.stream().map(Standing::rank).toList().equals(List.of(1, 2, 2)), "Wrong ranks: " + rows);
    assertTrue(rows.get(0).detail().startsWith("Champion · ") && !rows.get(1).detail().contains("hampion"), "Wrong champion label");
  }

  @Test
  @DisplayName("AR-46 An empty data file asks for the first administrator and contains no known password")
  void ar46EmptyDataFileAsksForFirstAdministrator() throws Exception {
    Path file = Files.createTempDirectory(temp, "arena-empty-").resolve("arena.bin");
    try (Repository repository = new Repository(file)) {
      ArenaService service = new ArenaService(repository, false, CLOCK);
      assertTrue(service.needsFirstAdministrator() && !service.demoData(), "Empty file not recognised");
      rejects("incorrect", () -> as(service, "admin"));
      rejects("8 characters", () -> service.createFirstAdministrator("Real Admin", "real@campus.test", "short"));
      rejects("valid email", () -> service.createFirstAdministrator("Real Admin", "real", "Campus@2026"));
      Path blocker = Files.createDirectory(Path.of(file + ".tmp")); Files.writeString(blocker.resolve("block"), "x");
      rejects("no changes", () -> service.createFirstAdministrator("Real Admin", "real@campus.test", "Campus@2026"));
      assertTrue(service.needsFirstAdministrator(), "Failed setup left an account"); rejects("sign in", service::currentUser);
      Files.delete(blocker.resolve("block")); Files.delete(blocker);
      service.createFirstAdministrator("Real Admin", "real@campus.test", "Campus@2026");
      assertTrue(service.currentUser().role() == Role.ADMIN && service.users().size() == 1, "Administrator not signed in");
      assertTrue(service.audit().size() == 1 && service.audit().get(0).actor().equals("Real Admin"), "Setup not audited");
      rejects("already exists", () -> service.createFirstAdministrator("Second", "second@campus.test", "Campus@2026"));
      ArenaService restarted = new ArenaService(repository, true, CLOCK);
      assertTrue(!restarted.needsFirstAdministrator() && !restarted.demoData(), "Demo data mixed into real data");
      as(restarted, "real");
    }
  }

  @Test
  @DisplayName("AR-47 Demo data is loaded only on request and recognised in old files")
  void ar47DemoDataIsLoadedOnlyOnRequest() throws Exception {
    Path file = Files.createTempDirectory(temp, "arena-demo-").resolve("arena.bin");
    try (Repository repository = new Repository(file)) {
      assertTrue(!new ArenaService(repository, false, CLOCK).demoData(), "Demo data without asking");
      ArenaService filled = new ArenaService(repository, true, CLOCK);
      assertTrue(filled.demoData() && !filled.needsFirstAdministrator(), "Demo missing for an unused file"); as(filled, "admin");
      assertTrue(new ArenaService(repository, false, CLOCK).demoData(), "Demo data not recognised after a restart");
    }
    Path copy = Files.createTempDirectory(temp, "legacy-demo-").resolve("campus.bin");
    Files.copy(Path.of("src/test/resources/legacy-active-v1.bin"), copy);
    try (Repository repository = new Repository(copy)) {
      assertTrue(new ArenaService(repository, false, CLOCK).demoData(), "Old demo file not recognised");
    }
  }

  @Test
  @DisplayName("AR-48 An administrator sets a temporary password that must be changed at the next sign-in")
  void ar48AdministratorSetsTemporaryPasswordThatMustBe() throws Exception {
    try (Fixture f = new Fixture()) {
      rejects("role", () -> f.service.setTemporaryPassword("student1", "Temporary-1"));
      f.login("admin");
      rejects("change password", () -> f.service.setTemporaryPassword("admin", "Temporary-1"));
      rejects("account does not exist", () -> f.service.setTemporaryPassword("nobody", "Temporary-1"));
      rejects("8 characters", () -> f.service.setTemporaryPassword("student1", "short"));
      f.service.setTemporaryPassword("student1", "Temporary-1");
      assertTrue(f.service.audit().get(f.service.audit().size() - 1).action().equals("Set a temporary password for: Maya Hassan"), "Audit entry wrong");
      assertTrue(!new String(Files.readAllBytes(f.file), java.nio.charset.StandardCharsets.ISO_8859_1).contains("Temporary-1"), "Password readable in the file");
      rejects("incorrect", () -> f.login("student1"));
      ArenaService restarted = new ArenaService(f.repository, false, CLOCK);
      restarted.login("student1@campus.test", "Temporary-1");
      assertTrue(restarted.passwordChangeRequired(), "Change not required");
      rejects("new password", restarted::competitions); rejects("new password", () -> restarted.createTeam("Too early"));
      rejects("different", () -> restarted.changePassword("Temporary-1", "Temporary-1"));
      restarted.changePassword("Temporary-1", "My-own-password");
      assertTrue(!restarted.passwordChangeRequired() && !restarted.competitions().isEmpty(), "Still blocked after the change");
      rejects("incorrect", () -> restarted.login("student1@campus.test", "Temporary-1"));
      restarted.login("student1@campus.test", "My-own-password"); assertTrue(!restarted.passwordChangeRequired(), "Asked again");
    }
  }

  @Test
  @DisplayName("AR-49 The exported file marks itself as UTF-8 so Excel shows Arabic team names")
  void ar49ExportedFileMarksItselfAsUTF8() throws Exception {
    try (Fixture f = new Fixture()) {
      f.login("student9"); String team = f.service.createTeam("فريق العين").id();
      f.login("organizer1"); String cid = f.create(CompetitionType.QUIZ, TournamentFormat.SCORE_BASED).id(); f.service.advance(cid);
      f.login("student9"); f.service.register(cid, team); f.login("student1"); f.service.register(cid, "alpha");
      f.login("organizer1"); f.service.advance(cid); f.service.advance(cid);
      f.login("judge1"); f.service.evaluate(cid, team, 20, 0, 0, "Official score"); f.service.evaluate(cid, "alpha", 5, 0, 0, "Official score");
      f.login("organizer1"); byte[] file = f.service.standingsFile(cid);
      assertTrue(file[0] == (byte) 0xEF && file[1] == (byte) 0xBB && file[2] == (byte) 0xBF, "Byte order mark missing");
      String text = new String(file, 3, file.length - 3, java.nio.charset.StandardCharsets.UTF_8);
      assertTrue(text.equals(f.service.standingsCsv(cid)) && text.contains("1,\"فريق العين\",20.00"), "Arabic name damaged: " + text);
    }
  }

  @Test
  @DisplayName("AR-50 Score rules and match rules each keep every promise of their interface")
  void ar50ScoreRulesAndMatchRulesEachKeep() throws Exception {
    try (Fixture f = new Fixture()) {
      for (CompetitionType type : CompetitionType.values()) for (TournamentFormat format : TournamentFormat.values()) {
        if (!type.supports(format)) continue;
        Competition c = f.create(type, format);
        if (c.scored()) {
          CompetitionRules rules = CompetitionRules.forCompetition(c); rules.validate(5, 0, 0);
          List<Evaluation> scores = List.of(new Evaluation("e", c.id(), "a", "judge1", 5, 0, 0, "Fine"));
          assertTrue(rules.standings(Map.of("a", scores), t -> t).get(0).rank() == 1 && !rules.explanation().isBlank(), "Broken: " + type);
          rejects("no matches", () -> TournamentRules.forFormat(format));
        } else {
          TournamentRules rules = TournamentRules.forFormat(format);
          List<Match> matches = rules.start(c.id(), List.of("a", "b"));
          assertTrue(rules.standings(List.of("a", "b"), matches, t -> t).size() == 2 && !rules.matchesComplete(matches), "Broken: " + format);
          rejects("no scores", () -> CompetitionRules.forCompetition(c));
        }
      }
    }
  }

  @Test
  @DisplayName("AR-51 Programming rules rank equal solutions by penalty without help from the service")
  void ar51ProgrammingRulesRankEqualSolutionsByPenalty() throws Exception {
    CompetitionRules rules = CompetitionRules.forFormat(Format.PROGRAMMING);
    Map<String, List<Evaluation>> results = new HashMap<>();
    int[][] values = {{5, 100, 1}, {5, 90, 2}, {5, 120, 0}, {6, 300, 9}};
    for (int i = 0; i < values.length; i++) { String team = "abcd".substring(i, i + 1);
      results.put(team, List.of(new Evaluation(team, "c", team, "j", values[i][0], values[i][1], values[i][2], "Fine"))); }
    List<Standing> rows = rules.standings(results, t -> t);
    assertTrue(rows.stream().map(Standing::teamId).toList().equals(List.of("d", "a", "c", "b")), "Wrong order: " + rows);
    assertTrue(rows.stream().map(Standing::rank).toList().equals(List.of(1, 2, 2, 4)), "Wrong ranks: " + rows);
  }

  @Test
  @DisplayName("AR-52 The service works on any storage and rolls back when it fails")
  void ar52ServiceWorksOnAnyStorageAndRolls() throws Exception {
    InMemoryStorage storage = new InMemoryStorage();
    ArenaService service = new ArenaService(storage, true, CLOCK); as(service, "student9");
    int teams = service.teams().size(); storage.broken = true;
    rejects("no changes", () -> service.createTeam("Never saved"));
    rejects("no changes", () -> service.deleteTeam("nova"));
    assertTrue(service.teams().size() == teams && storage.load().teams().size() == teams, "Failed change left traces");
    storage.broken = false; service.createTeam("Saved in memory");
    ArenaService restarted = new ArenaService(storage, false, CLOCK); as(restarted, "student9");
    assertTrue(restarted.teams().size() == teams + 1, "Change lost after a restart");
  }
}
