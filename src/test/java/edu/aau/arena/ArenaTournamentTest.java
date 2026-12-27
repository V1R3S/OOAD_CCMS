package edu.aau.arena;

import static edu.aau.ccms.Model.*;
import edu.aau.arena.repository.Repository;
import edu.aau.arena.rules.*;
import edu.aau.arena.service.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.stream.*;

/** Real service/repository regressions plus exhaustive supported-size tournament checks. */
public final class ArenaTournamentTest {
  private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-10T12:00:00Z"), ZoneOffset.UTC);
  private static final LocalDateTime DEADLINE = LocalDateTime.now(CLOCK).plusDays(30);
  private static byte[] seed;
  private static int passed, failed;
  private static final List<String> results = new ArrayList<>();
  private static final String[] TEAMS = {"alpha", "warriors", "innovators", "circuit", "nova"};
  private static final String[] CAPTAINS = {"student1", "student3", "student5", "student7", "student9"};

  @FunctionalInterface interface Check { void run() throws Exception; }
  private static void check(boolean condition, String message) {
    if (!condition) throw new AssertionError(message);
  }
  private static void rejects(String fragment, Runnable action) {
    try { action.run(); } catch (IllegalArgumentException | IllegalStateException error) {
      check(error.getMessage().toLowerCase(Locale.ROOT).contains(fragment.toLowerCase(Locale.ROOT)),
          "Expected '" + fragment + "', got: " + error);
      return;
    }
    throw new AssertionError("Expected rejection: " + fragment);
  }
  private static void test(String id, String description, Check action) {
    try {
      action.run(); passed++; results.add(id + ",PASS,\"" + description + "\"");
      System.out.println("PASS " + id + " " + description);
    } catch (Throwable error) {
      failed++; results.add(id + ",FAIL,\"" + description + "\"");
      System.err.println("FAIL " + id + " " + description); error.printStackTrace();
    }
  }
  private static final class Fixture implements AutoCloseable {
    final Path file;
    final Repository repository;
    final ArenaService service;
    Fixture() throws Exception {
      file = Files.createTempDirectory(Path.of("build"), "arena-regression-").resolve("arena.bin");
      Files.write(file, seed);
      repository = new Repository(file);
      service = new ArenaService(repository, false, CLOCK);
      login("organizer1");
    }
    void login(String user) { service.login(user + "@campus.test", "Campus@2026"); }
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
  private static void as(ArenaService service, String user) { service.login(user + "@campus.test", "Campus@2026"); }

  public static void main(String[] args) throws Exception {
    passed = failed = 0; results.clear();
    Files.createDirectories(Path.of("build"));
    State demo = new State(); DemoData.populate(demo, LocalDateTime.now(CLOCK)); seed = Repository.encode(demo);
    test("AR-01", "All seven supported type and tournament combinations save and reload", () -> {
      try (Fixture f = new Fixture()) {
        int count = 0;
        for (CompetitionType type : CompetitionType.values()) for (TournamentFormat format : TournamentFormat.values()) {
          if (type.supports(format)) {
            Competition c = f.create(type, format);
            Competition loaded = f.repository.load().competitions().get(c.id());
            check(loaded.type() == type && loaded.tournamentFormat() == format, "Type/format changed"); count++;
          }
        }
        check(count == 7, "Compatibility matrix changed unexpectedly");
      }
    });
    test("AR-02", "Unsupported combinations reject without adding records or audit entries", () -> {
      try (Fixture f = new Fixture()) {
        int count = f.service.competitions().size(), audit = f.service.audit().size();
        for (CompetitionType type : CompetitionType.values()) for (TournamentFormat format : TournamentFormat.values())
          if (!type.supports(format)) rejects("does not support", () -> f.create(type, format));
        check(count == f.service.competitions().size() && audit == f.service.audit().size(), "Rejected creation mutated state");
      }
    });
    test("AR-03", "Null type or tournament and invalid quiz maxima reject", () -> {
      try (Fixture f = new Fixture()) {
        rejects("type", () -> f.create(null, TournamentFormat.SCORE_BASED));
        rejects("format", () -> f.create(CompetitionType.QUIZ, null));
        for (int max : new int[] {0, -1, 10001}) rejects("maximum", () -> f.service.createCompetition(
            "Quiz", "Invalid maximum", CompetitionType.QUIZ, TournamentFormat.SCORE_BASED, 8, 4, DEADLINE, Set.of("judge1"), max));
      }
    });
    test("AR-04", "Students cannot create tournaments and other organizers cannot edit them", () -> {
      try (Fixture f = new Fixture()) {
        Competition c = f.create(CompetitionType.QUIZ, TournamentFormat.KNOCKOUT);
        f.login("student1"); rejects("role", () -> f.create(CompetitionType.QUIZ, TournamentFormat.KNOCKOUT));
        f.login("organizer2"); rejects("owning organizer", () -> f.service.editCompetition(c.id(), "Edited", "Description",
            CompetitionType.QUIZ, TournamentFormat.ROUND_ROBIN, 6, 4, DEADLINE, Set.of("judge1"), 25));
      }
    });
    test("AR-05", "Draft type changes persist and registration freezes the configuration", () -> {
      try (Fixture f = new Fixture()) {
        Competition c = f.create(CompetitionType.PROJECT, TournamentFormat.SCORE_BASED);
        f.service.editCompetition(c.id(), "Quiz league", "Round-robin academic quiz", CompetitionType.QUIZ,
            TournamentFormat.ROUND_ROBIN, 5, 3, DEADLINE, Set.of("judge2"), 30);
        check(f.service.competition(c.id()).quizMaxPoints() == 30, "Settings not edited");
        f.service.advance(c.id());
        rejects("draft", () -> f.service.editCompetition(c.id(), "Quiz", "Updated", CompetitionType.QUIZ,
            TournamentFormat.SCORE_BASED, 8, 4, DEADLINE, Set.of("judge1"), 20));
      }
    });
    test("AR-06", "Quiz ranking enters judging without submissions and rejects submitted work", () -> {
      try (Fixture f = new Fixture()) {
        String cid = f.start(CompetitionType.QUIZ, TournamentFormat.SCORE_BASED, 3);
        f.login("student1"); rejects("not submissions", () -> f.service.submit(cid, "alpha", "Quiz", "Answers", "https://example.com"));
        f.login("organizer1"); f.service.advance(cid);
        check(f.service.competition(cid).phase() == Phase.JUDGING && f.service.submissions(cid).isEmpty(), "Incorrect quiz workflow");
      }
    });
    test("AR-07", "Quiz points enforce lower upper and irrelevant-input boundaries", () -> {
      try (Fixture f = new Fixture()) {
        f.login("judge2");
        for (int score : new int[] {-1, 21}) rejects("0", () -> f.service.evaluate("quiz", "alpha", score, 0, 0, "Official points"));
        rejects("only", () -> f.service.evaluate("quiz", "alpha", 10, 1, 0, "Official points"));
        rejects("only", () -> f.service.evaluate("quiz", "alpha", 10, 0, 1, "Official points"));
        f.service.evaluate("quiz", "alpha", 0, 0, 0, "Zero correct answers");
        f.service.evaluate("quiz", "alpha", 20, 0, 0, "All answers correct");
        check(f.service.evaluations("quiz").size() == 1 && f.service.evaluations("quiz").get(0).a() == 20, "Review replacement incorrect");
      }
    });
    test("AR-08", "Quiz publication needs all results and equal top scores share first place", () -> {
      try (Fixture f = new Fixture()) {
        rejects("evaluations", () -> f.service.advance("quiz"));
        f.login("judge2");
        f.service.evaluate("quiz", "alpha", 20, 0, 0, "Official score");
        f.service.evaluate("quiz", "warriors", 20, 0, 0, "Official score");
        f.service.evaluate("quiz", "innovators", 0, 0, 0, "Official score");
        f.login("organizer1"); f.service.advance("quiz");
        List<Standing> rows = f.service.standings("quiz");
        check(rows.stream().map(Standing::rank).toList().equals(List.of(1, 1, 3)), "Quiz tied ranks incorrect");
        f.login("student1"); check(f.service.standings("quiz").size() == 3, "Published quiz hidden");
      }
    });
    test("AR-09", "Quiz official result belongs to one assigned judge", () -> {
      try (Fixture f = new Fixture()) {
        String cid = f.start(CompetitionType.QUIZ, TournamentFormat.SCORE_BASED, 2);
        f.service.advance(cid); f.login("judge1"); f.service.evaluate(cid, "alpha", 15, 0, 0, "Official score");
        f.login("judge2"); rejects("already owns", () -> f.service.evaluate(cid, "alpha", 16, 0, 0, "Overwrite attempt"));
        f.login("judge3"); rejects("not assigned", () -> f.service.evaluate(cid, "warriors", 16, 0, 0, "Unassigned attempt"));
      }
    });
    test("AR-10", "Students cannot see provisional league tables or enter match scores", () -> {
      try (Fixture f = new Fixture()) {
        f.login("student1");
        rejects("released", () -> f.service.leagueStandings("league"));
        rejects("released", () -> f.service.standingsCsv("league"));
        Match m = f.service.matches("league").get(0);
        rejects("role", () -> f.service.recordMatchScore(m.id(), 1, 0));
        f.login("judge1"); rejects("not assigned", () -> f.service.recordMatchScore(m.id(), 1, 0));
      }
    });
    test("AR-11", "All 2 through 16 team knockout brackets finish with exactly n minus one played matches", () -> {
      TournamentRules rules = TournamentRules.forFormat(TournamentFormat.KNOCKOUT);
      for (int count = 2; count <= 16; count++) {
        List<String> teams = IntStream.range(0, count).mapToObj(i -> "T" + i).toList();
        List<Match> matches = new ArrayList<>(rules.start("knockout", teams));
        check(matches.stream().filter(Match::bye).allMatch(Match::decided), "Bye did not advance");
        int safety = 0;
        while (!rules.matchesComplete(matches)) {
          check(++safety <= 5, "Bracket failed to finish");
          for (int i = 0; i < matches.size(); i++) if (!matches.get(i).decided()) matches.set(i, matches.get(i).winner(matches.get(i).leftTeamId()));
          matches.addAll(rules.nextRound("knockout", matches));
        }
        check(matches.stream().filter(m -> !m.bye()).count() == count - 1, "Wrong number of played matches for " + count);
        check(matches.stream().map(Match::id).distinct().count() == matches.size(), "Duplicate ID");
        check(rules.nextRound("knockout", matches).isEmpty(), "Final generated another round");
        List<Standing> standings = rules.standings(teams, matches, t -> t);
        check(standings.get(0).rank() == 1 && standings.get(0).detail().equals("Champion")
            && standings.get(1).rank() == 2, "Bye distorted champion ranking");
      }
    });
    test("AR-12", "Tournament entrants reject duplicate null too-small and oversized lists", () -> {
      for (TournamentFormat format : List.of(TournamentFormat.KNOCKOUT, TournamentFormat.ROUND_ROBIN)) {
        TournamentRules rules = TournamentRules.forFormat(format);
        for (List<String> ids : List.of(List.<String>of(), List.of("a"), List.of("a", "a"),
            Arrays.asList("a", null), IntStream.range(0, 17).mapToObj(String::valueOf).toList()))
          rejects("distinct", () -> rules.start("invalid", ids));
      }
    });
    test("AR-13", "Three-team quiz knockout records points advances byes and publishes a champion", () -> {
      try (Fixture f = new Fixture()) {
        String cid = f.start(CompetitionType.QUIZ, TournamentFormat.KNOCKOUT, 3);
        check(f.service.matches(cid).stream().filter(Match::bye).count() == 1, "Missing bye");
        f.login("judge1"); Match first = f.service.matches(cid).stream().filter(m -> !m.bye()).findFirst().orElseThrow();
        rejects("draw", () -> f.service.recordMatchScore(first.id(), 10, 10));
        rejects("scores", () -> f.service.recordWinner(first.id(), first.leftTeamId()));
        rejects("0", () -> f.service.recordMatchScore(first.id(), 21, 0));
        f.service.recordMatchScore(first.id(), 15, 12);
        Match last = f.service.matches(cid).stream().filter(m -> !m.decided()).findFirst().orElseThrow();
        check(last.round() == 2, "Next round not generated");
        f.service.recordMatchScore(last.id(), 20, 19);
        f.login("organizer1"); f.service.advance(cid); f.service.advance(cid);
        check(f.service.standings(cid).get(0).teamId().equals("alpha"), "Wrong champion after bye");
      }
    });
    test("AR-14", "Five-team general knockout preserves winner selection and rejects repeated results", () -> {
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
          check(count == f.service.matches(cid).size(), "Duplicate round generated");
        }
        f.login("organizer1"); f.service.advance(cid); f.service.advance(cid);
        check(f.service.standings(cid).get(0).detail().equals("Champion"), "Champion missing");
      }
    });
    test("AR-15", "All 2 through 16 team league schedules contain every pair once with no round collisions", () -> {
      TournamentRules rules = TournamentRules.forFormat(TournamentFormat.ROUND_ROBIN);
      for (int count = 2; count <= 16; count++) {
        List<String> teams = IntStream.range(0, count).mapToObj(i -> "T" + i).toList();
        List<Match> matches = rules.start("league", teams);
        check(matches.size() == count * (count - 1) / 2, "Wrong fixture count");
        Set<Set<String>> pairs = new HashSet<>(); Map<Integer, Set<String>> rounds = new HashMap<>();
        for (Match m : matches) {
          check(!m.bye() && !m.decided(), "Unexpected fixture bye or result");
          check(pairs.add(Set.of(m.leftTeamId(), m.rightTeamId())), "Repeated pair");
          Set<String> playing = rounds.computeIfAbsent(m.round(), r -> new HashSet<>());
          check(playing.add(m.leftTeamId()) && playing.add(m.rightTeamId()), "Team scheduled twice in same round");
        }
        for (String team : teams) check(matches.stream().filter(m -> team.equals(m.leftTeamId()) || team.equals(m.rightTeamId())).count() == count - 1, "Missing opponent");
      }
    });
    test("AR-16", "League win draw loss counters and 3-1-0 points are accurate", () -> {
      List<Match> matches = List.of(new Match("1", "L", 1, "a", "b", null).result(2, 0),
          new Match("2", "L", 2, "a", "c", null).result(1, 1),
          new Match("3", "L", 3, "b", "c", null).result(3, 2));
      List<LeagueStanding> table = new RoundRobinRules().table(List.of("a", "b", "c"), matches, t -> t);
      LeagueStanding top = table.get(0);
      check(top.teamId().equals("a") && top.points() == 4 && top.won() == 1 && top.drawn() == 1 && top.lost() == 0 && top.played() == 2, "Top counters wrong");
      check(top.scored() == 3 && top.conceded() == 1 && top.difference() == 2, "Scores wrong");
      check(table.get(1).points() == 3 && table.get(2).points() == 1, "3-1-0 wrong");
    });
    test("AR-17", "League tied points use wins then score difference and scores for", () -> {
      RoundRobinRules rules = new RoundRobinRules();
      List<Match> cycle = List.of(new Match("1", "L", 1, "a", "b", null).result(3, 0),
          new Match("2", "L", 2, "b", "c", null).result(2, 0), new Match("3", "L", 3, "c", "a", null).result(1, 0));
      check(rules.table(List.of("a", "b", "c"), cycle, t -> t).get(0).teamId().equals("a"), "Difference tie-break failed");
      List<Match> even = List.of(new Match("1", "L", 1, "a", "b", null).result(2, 1),
          new Match("2", "L", 2, "b", "c", null).result(4, 3), new Match("3", "L", 3, "c", "a", null).result(6, 5));
      check(rules.table(List.of("a", "b", "c"), even, t -> t).get(0).teamId().equals("c"), "Scores-for tie-break failed");
      List<Match> wins = List.of(new Match("1", "L", 1, "a", "x", null).result(1, 0),
          new Match("2", "L", 2, "b", "x", null).result(9, 9), new Match("3", "L", 3, "b", "y", null).result(8, 8),
          new Match("4", "L", 4, "b", "z", null).result(7, 7));
      check(rules.table(List.of("a", "b", "x", "y", "z"), wins, t -> t).get(0).teamId().equals("a"), "Wins tie-break failed");
    });
    test("AR-18", "Completely tied league teams share the rank and are listed by name then stable ID", () -> {
      List<Match> draw = List.of(new Match("1", "L", 1, "a", "b", null).result(0, 0));
      RoundRobinRules rules = new RoundRobinRules();
      check(rules.table(List.of("b", "a"), draw, t -> t.equals("a") ? "Zebra" : "alpha").get(0).teamId().equals("b"), "Name tie-break failed");
      check(rules.table(List.of("b", "a"), draw, t -> "Same").get(0).teamId().equals("a"), "ID tie-break failed");
      check(rules.table(List.of("b", "a"), draw, t -> t).stream().allMatch(s -> s.rank() == 1), "Tied teams do not share the rank");
    });
    test("AR-19", "League cannot certify early and completed fixtures publish and export full statistics", () -> {
      try (Fixture f = new Fixture()) {
        rejects("every league", () -> f.service.advance("league"));
        f.login("judge3");
        for (Match m : f.service.matches("league")) f.service.recordMatchScore(m.id(), 2, 1);
        Match decided = f.service.matches("league").get(0);
        rejects("already final", () -> f.service.recordMatchScore(decided.id(), 0, 0));
        check(f.service.matches("league").size() == 3, "League created duplicate fixtures");
        f.login("organizer1"); f.service.advance("league"); f.service.advance("league");
        f.login("student1"); check(f.service.leagueStandings("league").size() == 3, "Published table missing");
        String csv = f.service.standingsCsv("league");
        check(csv.startsWith("Rank,Team,Played,Wins,Draws,Losses,Scored,Conceded,Difference,Points") && csv.lines().count() == 4, "Incomplete league CSV");
      }
    });
    test("AR-20", "Quiz leagues accept draws within configured points and reject out-of-range scores", () -> {
      try (Fixture f = new Fixture()) {
        String cid = f.start(CompetitionType.QUIZ, TournamentFormat.ROUND_ROBIN, 2);
        f.login("judge1"); Match m = f.service.matches(cid).get(0);
        rejects("0", () -> f.service.recordMatchScore(m.id(), -1, 0));
        rejects("0", () -> f.service.recordMatchScore(m.id(), 0, 21));
        f.service.recordMatchScore(m.id(), 20, 20);
        check(f.service.matches(cid).get(0).drawn(), "Draw not stored");
        f.login("organizer1"); f.service.advance(cid); f.service.advance(cid);
        check(f.service.leagueStandings(cid).stream().allMatch(s -> s.points() == 1), "Draw points incorrect");
      }
    });
    test("AR-21", "General league scoring rejects values above the supported limit", () -> {
      try (Fixture f = new Fixture()) {
        f.login("judge3"); Match m = f.service.matches("league").get(0);
        rejects("0", () -> f.service.recordMatchScore(m.id(), 10001, 0));
        rejects("scores", () -> f.service.recordWinner(m.id(), m.leftTeamId()));
        f.service.recordMatchScore(m.id(), 10000, 0);
        check(f.service.matches("league").get(0).leftScore() == 10000, "Boundary rejected");
      }
    });
    test("AR-22", "Failed match write rolls back the result new round and audit then succeeds on retry", () -> {
      try (Fixture f = new Fixture()) {
        String cid = f.start(CompetitionType.QUIZ, TournamentFormat.KNOCKOUT, 3);
        int audit = f.service.audit().size(); f.login("judge1");
        Match m = f.service.matches(cid).stream().filter(x -> !x.decided()).findFirst().orElseThrow();
        byte[] original = Files.readAllBytes(f.file); Path blocker = Path.of(f.file + ".tmp");
        Files.createDirectory(blocker); Files.writeString(blocker.resolve("block"), "Prevent file replacement");
        rejects("no changes", () -> f.service.recordMatchScore(m.id(), 20, 19));
        check(Arrays.equals(original, Files.readAllBytes(f.file)), "Failed save changed disk");
        check(f.service.matches(cid).size() == 2 && f.service.matches(cid).stream().filter(x -> !x.decided()).count() == 1, "Failed result leaked");
        f.login("organizer1"); check(f.service.audit().size() == audit, "Failed audit leaked");
        Files.delete(blocker.resolve("block")); Files.delete(blocker); f.login("judge1"); f.service.recordMatchScore(m.id(), 20, 19);
        check(f.service.matches(cid).size() == 3, "Retry did not generate final");
      }
    });
    test("AR-23", "Failed league write leaves standings and fixture unchanged", () -> {
      try (Fixture f = new Fixture()) {
        List<LeagueStanding> before = f.service.leagueStandings("league");
        f.login("judge3"); Match m = f.service.matches("league").get(0); f.repository.close();
        rejects("no changes", () -> f.service.recordMatchScore(m.id(), 1, 0));
        f.login("organizer1"); check(before.equals(f.service.leagueStandings("league")), "Failed score changed standings");
        try (Repository reopened = new Repository(f.file)) {
          check(!reopened.load().matches().get(m.id()).decided(), "Failed score persisted");
        }
      }
    });
    test("AR-24", "Quiz and league results survive a complete repository restart", () -> {
      Path file;
      try (Fixture f = new Fixture()) {
        file = f.file; f.login("judge2"); f.service.evaluate("quiz", "alpha", 17, 0, 0, "Official score");
        f.login("judge3"); Match m = f.service.matches("league").get(0); f.service.recordMatchScore(m.id(), 2, 2);
      }
      try (Repository repository = new Repository(file)) {
        ArenaService restarted = new ArenaService(repository, false, CLOCK);
        restarted.login("organizer1@campus.test", "Campus@2026");
        check(restarted.evaluations("quiz").get(0).a() == 17, "Quiz points lost");
        check(restarted.matches("league").get(0).drawn(), "Draw lost");
        check(restarted.leagueStandings("league").stream().mapToInt(LeagueStanding::points).sum() == 2, "Draw standings lost");
      }
    });
    test("AR-25", "Legacy bytes migrate without rewriting on read and save as schema two", () -> {
      Path source = Path.of("src/test/resources/legacy-campus-v1.bin"); byte[] old = Files.readAllBytes(source);
      Path copy = Files.createTempDirectory(Path.of("build"), "legacy-arena-").resolve("campus.bin"); Files.write(copy, old);
      try (Repository repository = new Repository(copy)) {
        State migrated = repository.load();
        check(Arrays.equals(old, Files.readAllBytes(copy)), "Read rewrote legacy data");
        check(migrated.schema() == 2, "Schema not upgraded");
        for (Competition c : migrated.competitions().values()) {
          check(c.type() == legacyType(c.format()) && c.tournamentFormat() == legacyTournament(c.format()), "Legacy format misinterpreted");
        }
        repository.save(migrated);
      }
      try (Repository repository = new Repository(copy)) {
        State loaded = repository.load(); check(loaded.schema() == 2 && !loaded.users().isEmpty(), "Migration lost records");
      }
      check(Arrays.equals(old, Files.readAllBytes(source)), "Original fixture changed");
    });
    test("AR-26", "Legacy active knockout continues to champion in Arena", () -> {
      Path copy = Files.createTempDirectory(Path.of("build"), "legacy-workflow-").resolve("campus.bin");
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
        check(service.standings("robotics").get(0).detail().equals("Champion"), "Legacy champion missing");
      }
    });
    test("AR-27", "Failed quiz write restores the prior evaluation", () -> {
      try (Fixture f = new Fixture()) {
        f.login("judge2"); f.service.evaluate("quiz", "alpha", 10, 0, 0, "Original result"); f.repository.close();
        rejects("no changes", () -> f.service.evaluate("quiz", "alpha", 20, 0, 0, "Unsaved change"));
        check(f.service.evaluations("quiz").get(0).a() == 10, "Failed quiz edit leaked");
      }
    });
    test("AR-28", "Match scores cannot change after publication and archived events cannot advance", () -> {
      try (Fixture f = new Fixture()) {
        String cid = f.start(CompetitionType.QUIZ, TournamentFormat.ROUND_ROBIN, 2);
        f.login("judge1"); Match m = f.service.matches(cid).get(0); f.service.recordMatchScore(m.id(), 2, 1);
        f.login("organizer1"); f.service.advance(cid); f.service.advance(cid); f.service.advance(cid);
        rejects("archived", () -> f.service.advance(cid));
        f.login("judge1"); rejects("active", () -> f.service.recordMatchScore(m.id(), 0, 0));
      }
    });
    test("AR-29", "Leftover temporary file from a crash does not block later saves", () -> {
      try (Fixture f = new Fixture()) {
        Path leftover = Path.of(f.file + ".tmp"); Files.writeString(leftover, "half-written");
        f.login("student9"); f.service.createTeam("After the crash");
        check(Files.notExists(leftover), "Temporary file left behind");
        check(f.repository.load().teams().values().stream().anyMatch(t -> t.name().equals("After the crash")), "Team not on disk");
      }
    });
    test("AR-30", "Closed repository never removes another process's temporary file", () -> {
      try (Fixture f = new Fixture()) {
        Path other = Path.of(f.file + ".tmp"); Files.writeString(other, "being written");
        f.login("student9"); f.repository.close();
        rejects("no changes", () -> f.service.createTeam("Without the lock"));
        check(Files.readString(other).equals("being written"), "Temporary file touched without the lock");
      }
    });
    test("AR-31", "Judging starts after the deadline and a team without a submission is listed last", () -> {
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
        check(rows.stream().map(Standing::teamId).toList().equals(List.of("innovators", "alpha", "warriors")), "Wrong order: " + rows);
        check(rows.stream().map(Standing::ranked).toList().equals(List.of(true, true, false)), "Missing team was ranked");
        check(rows.get(2).detail().equals("No submission"), "Missing team not explained");
        check(late.standingsCsv(cid).endsWith("\r\n,\"Code Warriors\",,\"No submission\"\r\n"), "CSV disagrees: " + late.standingsCsv(cid));
      }
    });
    test("AR-32", "Judging cannot start after the deadline when nobody submitted", () -> {
      try (Fixture f = new Fixture()) {
        String cid = f.start(CompetitionType.PROJECT, TournamentFormat.SCORE_BASED, 2);
        ArenaService late = f.afterDeadline(); as(late, "organizer1");
        rejects("no team submitted", () -> late.advance(cid));
        check(late.competition(cid).phase() == Phase.ACTIVE, "Phase changed");
        check(late.standings(cid).isEmpty(), "Teams listed before judging started");
      }
    });
    test("AR-33", "Extending the deadline reopens a registration that ran out of time", () -> {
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
        check(late.audit().get(late.audit().size() - 1).action().startsWith("Extended deadline"), "Not in the audit log");
        as(late, "student3"); late.register(cid, "warriors");
        as(late, "organizer1"); late.advance(cid);
        check(late.competition(cid).phase() == Phase.ACTIVE, "Competition did not start");
        check(f.repository.load().competitions().get(cid).deadline().equals(DEADLINE.plusDays(1)), "Deadline not on disk");
      }
    });
    test("AR-34", "An administrator can extend an active competition so a late team can submit", () -> {
      try (Fixture f = new Fixture()) {
        String cid = f.start(CompetitionType.PROGRAMMING, TournamentFormat.SCORE_BASED, 2);
        ArenaService late = f.afterDeadline(); as(late, "admin"); late.extendDeadline(cid, DEADLINE.plusDays(1));
        for (int i = 0; i < 2; i++) { as(late, CAPTAINS[i]); late.submit(cid, TEAMS[i], "Project", "Done", "https://example.com"); }
        as(late, "admin"); late.advance(cid);
        rejects("registration", () -> late.extendDeadline(cid, DEADLINE.plusDays(2)));
      }
    });
    test("AR-35", "A competition can be cancelled in every phase before publication and then stays closed", () -> {
      try (Fixture f = new Fixture()) {
        String draft = f.create(CompetitionType.PROJECT, TournamentFormat.SCORE_BASED).id();
        for (String cid : List.of(draft, "hackathon", "league", "quiz")) {
          f.login("organizer1"); f.service.cancel(cid);
          check(f.service.competition(cid).phase() == Phase.CANCELLED, "Not cancelled: " + cid);
          check(f.service.audit().get(f.service.audit().size() - 1).action().startsWith("Cancelled competition"), "Not in the audit log");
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
        check(f.repository.load().competitions().get("league").phase() == Phase.CANCELLED, "Cancellation not on disk");
      }
    });
    test("AR-36", "Published events cannot be cancelled and only the owner or an admin may cancel", () -> {
      try (Fixture f = new Fixture()) {
        rejects("published", () -> f.service.cancel("programming"));
        f.service.advance("programming"); rejects("published", () -> f.service.cancel("programming"));
        for (String user : List.of("organizer2", "judge1", "student1")) {
          f.login(user); rejects("owning organizer", () -> f.service.cancel("hackathon"));
        }
        f.login("admin"); f.service.cancel("hackathon");
        check(f.service.competition("hackathon").phase() == Phase.CANCELLED, "Admin could not cancel");
      }
    });
    test("AR-37", "Archiving unlocks the roster and old results keep the original members", () -> {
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
        check(f.service.evaluations(cid).stream().map(Evaluation::teamId).toList().equals(List.of("nova")), "Former member lost the feedback");
        f.login("student8"); f.service.requestToJoin("nova");
        f.login("student9"); f.service.acceptJoinRequest(f.service.joinRequests().get(0).id()); f.login("student8");
        check(f.service.evaluations(cid).stream().map(Evaluation::teamId).toList().equals(List.of("circuit")), "New member sees old feedback");
        check(f.service.team("nova").members().equals(List.of("student9", "student8")), "Roster did not change");
        Registration stored = f.repository.load().registrations().values().stream()
            .filter(r -> r.competitionId().equals(cid) && r.teamId().equals("nova")).findFirst().orElseThrow();
        check(List.of("student9", "student10").equals(stored.members()), "Original roster lost: " + stored.members());
      }
    });
    test("AR-38", "Cancelling unlocks the roster and former members still see their submission", () -> {
      try (Fixture f = new Fixture()) {
        String cid = f.start(CompetitionType.PROJECT, TournamentFormat.SCORE_BASED, 5);
        f.submit(cid, 4); f.login("organizer1"); f.service.cancel(cid);
        f.login("student10"); f.service.leaveTeam("nova");
        check(f.service.submissions(cid).size() == 1, "Former member lost the submission");
        f.login("student2"); rejects("locked", () -> f.service.leaveTeam("alpha"));
      }
    });
    test("AR-39", "Old files without stored rosters use the members the team has when loaded", () -> {
      for (String name : List.of("legacy-campus-v1.bin", "legacy-active-v1.bin")) {
        Path copy = Files.createTempDirectory(Path.of("build"), "legacy-roster-").resolve("campus.bin");
        Files.copy(Path.of("src/test/resources").resolve(name), copy);
        try (Repository repository = new Repository(copy)) {
          State old = repository.load();
          check(!old.registrations().isEmpty(), "Fixture has no registrations");
          for (Registration r : old.registrations().values())
            check(old.teams().get(r.teamId()).members().equals(r.members()), name + ": no roster for " + r.id());
        }
      }
    });
    test("AR-40", "Only the captain decides who joins a team", () -> {
      try (Fixture f = new Fixture()) {
        rejects("role", () -> f.service.requestToJoin("nova"));
        f.login("student10"); rejects("already belong", () -> f.service.requestToJoin("nova"));
        f.login("student1"); f.service.requestToJoin("nova");
        check(f.service.team("nova").members().size() == 2, "Student joined without permission");
        rejects("already asked", () -> f.service.requestToJoin("nova"));
        check(f.service.joinRequests().size() == 1, "Student cannot see the own request");
        String request = f.service.joinRequests().get(0).id();
        rejects("captain", () -> f.service.acceptJoinRequest(request));
        f.login("student10"); check(f.service.joinRequests().isEmpty(), "Another member sees the request");
        rejects("captain", () -> f.service.declineJoinRequest(request));
        f.login("student9"); f.service.acceptJoinRequest(request);
        check(f.service.team("nova").members().contains("student1") && f.service.joinRequests().isEmpty(), "Request not accepted");
        rejects("no longer", () -> f.service.acceptJoinRequest(request));
        f.login("student2"); f.service.requestToJoin("nova");
        f.login("student9"); f.service.declineJoinRequest(f.service.joinRequests().get(0).id());
        check(!f.service.team("nova").members().contains("student2") && f.service.joinRequests().isEmpty(), "Request not declined");
        f.login("student2"); f.service.requestToJoin("nova");
        check(f.repository.load().joinRequests().size() == 1, "Request not on disk");
      }
    });
    test("AR-41", "A request cannot be accepted while the roster is locked", () -> {
      try (Fixture f = new Fixture()) {
        f.login("student1"); f.service.requestToJoin("nova");
        f.login("student9"); f.service.register("hackathon", "nova");
        String request = f.service.joinRequests().get(0).id();
        rejects("locked", () -> f.service.acceptJoinRequest(request));
        f.service.withdraw("hackathon", "nova"); f.service.acceptJoinRequest(request);
        check(f.service.team("nova").members().size() == 3, "Request lost while locked");
      }
    });
    test("AR-42", "Files saved before join requests existed load and accept new requests", () -> {
      for (String name : List.of("legacy-campus-v1.bin", "legacy-active-v1.bin")) {
        Path copy = Files.createTempDirectory(Path.of("build"), "legacy-requests-").resolve("campus.bin");
        Files.copy(Path.of("src/test/resources").resolve(name), copy);
        try (Repository repository = new Repository(copy)) {
          ArenaService service = new ArenaService(repository, false, CLOCK);
          as(service, "student7"); check(service.joinRequests().isEmpty(), "Old file has requests");
          String team = service.createTeam("Later team").id();
          as(service, "student8"); service.requestToJoin(team);
          check(repository.load().joinRequests().size() == 1, name + ": request not saved");
        }
      }
    });
    test("AR-43", "A captain hands the team over and may then leave", () -> {
      try (Fixture f = new Fixture()) {
        String old = f.archivedQuiz(), running = f.start(CompetitionType.PROJECT, TournamentFormat.SCORE_BASED, 5);
        f.login("student10"); rejects("captain", () -> f.service.transferCaptaincy("nova", "student10"));
        f.login("student9");
        rejects("another member", () -> f.service.transferCaptaincy("nova", "student1"));
        rejects("another member", () -> f.service.transferCaptaincy("nova", "student9"));
        f.service.transferCaptaincy("nova", "student10");
        rejects("captain", () -> f.service.submit(running, "nova", "Project", "Done", "https://example.com"));
        f.login("student10"); f.service.submit(running, "nova", "Project", "Done", "https://example.com");
        check(f.entry(old, "nova").captainId().equals("student9"), "Archived event shows the new captain");
        check(f.entry(running, "nova").captainId().equals("student10"), "Running event shows the old captain");
        f.login("organizer1"); f.service.cancel(running);
        f.login("student9"); f.service.leaveTeam("nova");
        check(f.repository.load().teams().get("nova").members().equals(List.of("student10")), "Former captain still in the team");
      }
    });
    test("AR-44", "A deleted team disappears but its old results stay", () -> {
      try (Fixture f = new Fixture()) {
        String old = f.archivedQuiz();
        f.login("student1"); rejects("locked", () -> f.service.deleteTeam("alpha")); f.service.requestToJoin("nova");
        f.login("student10"); rejects("captain", () -> f.service.deleteTeam("nova"));
        f.login("student9"); f.service.deleteTeam("nova");
        check(f.service.teams().stream().noneMatch(t -> t.id().equals("nova")), "Deleted team still listed");
        check(f.service.standings(old).stream().anyMatch(s -> s.team().equals("Nova Labs")), "Old result lost the team");
        check(f.service.standingsCsv(old).contains("Nova Labs"), "Old CSV lost the team");
        check(f.service.evaluations(old).size() == 1, "Former member lost the feedback");
        rejects("deleted", () -> f.service.register("hackathon", "nova"));
        rejects("deleted", () -> f.service.deleteTeam("nova"));
        check(!f.service.createTeam("Nova Labs").id().equals("nova"), "Name cannot be used again");
        f.login("student1"); check(f.service.joinRequests().isEmpty(), "Request for a deleted team remains");
        rejects("deleted", () -> f.service.requestToJoin("nova"));
        check(new ArenaService(f.repository, false, CLOCK) != null && f.repository.load().teams().get("nova").closed(), "Deletion not on disk");
      }
    });
    test("AR-45", "A tied league has joint champions and a tie below them shares its rank", () -> {
      try (Fixture f = new Fixture()) {
        f.login("judge3"); for (Match m : f.service.matches("league")) f.service.recordMatchScore(m.id(), 1, 1);
        f.login("organizer1"); List<Standing> rows = f.service.standings("league");
        check(rows.stream().allMatch(s -> s.rank() == 1 && s.detail().startsWith("Joint champion · ")), "Not joint champions: " + rows);
        check(f.service.standingsCsv("league").lines().skip(1).allMatch(l -> l.startsWith("1,")), "CSV ranks differ");
      }
      List<Match> matches = List.of(new Match("1", "L", 1, "a", "b", null).result(2, 0),
          new Match("2", "L", 2, "a", "c", null).result(2, 0), new Match("3", "L", 3, "b", "c", null).result(1, 1));
      List<Standing> rows = new RoundRobinRules().standings(List.of("c", "b", "a"), matches, t -> t);
      check(rows.stream().map(Standing::rank).toList().equals(List.of(1, 2, 2)), "Wrong ranks: " + rows);
      check(rows.get(0).detail().startsWith("Champion · ") && !rows.get(1).detail().contains("hampion"), "Wrong champion label");
    });
    test("AR-46", "An empty data file asks for the first administrator and contains no known password", () -> {
      Path file = Files.createTempDirectory(Path.of("build"), "arena-empty-").resolve("arena.bin");
      try (Repository repository = new Repository(file)) {
        ArenaService service = new ArenaService(repository, false, CLOCK);
        check(service.needsFirstAdministrator() && !service.demoData(), "Empty file not recognised");
        rejects("incorrect", () -> as(service, "admin"));
        rejects("8 characters", () -> service.createFirstAdministrator("Real Admin", "real@campus.test", "short"));
        rejects("valid email", () -> service.createFirstAdministrator("Real Admin", "real", "Campus@2026"));
        Path blocker = Files.createDirectory(Path.of(file + ".tmp")); Files.writeString(blocker.resolve("block"), "x");
        rejects("no changes", () -> service.createFirstAdministrator("Real Admin", "real@campus.test", "Campus@2026"));
        check(service.needsFirstAdministrator(), "Failed setup left an account"); rejects("sign in", service::currentUser);
        Files.delete(blocker.resolve("block")); Files.delete(blocker);
        service.createFirstAdministrator("Real Admin", "real@campus.test", "Campus@2026");
        check(service.currentUser().role() == Role.ADMIN && service.users().size() == 1, "Administrator not signed in");
        check(service.audit().size() == 1 && service.audit().get(0).actor().equals("Real Admin"), "Setup not audited");
        rejects("already exists", () -> service.createFirstAdministrator("Second", "second@campus.test", "Campus@2026"));
        ArenaService restarted = new ArenaService(repository, true, CLOCK);
        check(!restarted.needsFirstAdministrator() && !restarted.demoData(), "Demo data mixed into real data");
        as(restarted, "real");
      }
    });
    test("AR-47", "Demo data is loaded only on request and recognised in old files", () -> {
      Path file = Files.createTempDirectory(Path.of("build"), "arena-demo-").resolve("arena.bin");
      try (Repository repository = new Repository(file)) {
        check(!new ArenaService(repository, false, CLOCK).demoData(), "Demo data without asking");
        ArenaService filled = new ArenaService(repository, true, CLOCK);
        check(filled.demoData() && !filled.needsFirstAdministrator(), "Demo missing for an unused file"); as(filled, "admin");
        check(new ArenaService(repository, false, CLOCK).demoData(), "Demo data not recognised after a restart");
      }
      Path copy = Files.createTempDirectory(Path.of("build"), "legacy-demo-").resolve("campus.bin");
      Files.copy(Path.of("src/test/resources/legacy-active-v1.bin"), copy);
      try (Repository repository = new Repository(copy)) {
        check(new ArenaService(repository, false, CLOCK).demoData(), "Old demo file not recognised");
      }
    });
    test("AR-48", "An administrator sets a temporary password that must be changed at the next sign-in", () -> {
      try (Fixture f = new Fixture()) {
        rejects("role", () -> f.service.setTemporaryPassword("student1", "Temporary-1"));
        f.login("admin");
        rejects("change password", () -> f.service.setTemporaryPassword("admin", "Temporary-1"));
        rejects("account does not exist", () -> f.service.setTemporaryPassword("nobody", "Temporary-1"));
        rejects("8 characters", () -> f.service.setTemporaryPassword("student1", "short"));
        f.service.setTemporaryPassword("student1", "Temporary-1");
        check(f.service.audit().get(f.service.audit().size() - 1).action().equals("Set a temporary password for: Maya Hassan"), "Audit entry wrong");
        check(!new String(Files.readAllBytes(f.file), java.nio.charset.StandardCharsets.ISO_8859_1).contains("Temporary-1"), "Password readable in the file");
        rejects("incorrect", () -> f.login("student1"));
        ArenaService restarted = new ArenaService(f.repository, false, CLOCK);
        restarted.login("student1@campus.test", "Temporary-1");
        check(restarted.passwordChangeRequired(), "Change not required");
        rejects("new password", restarted::competitions); rejects("new password", () -> restarted.createTeam("Too early"));
        rejects("different", () -> restarted.changePassword("Temporary-1", "Temporary-1"));
        restarted.changePassword("Temporary-1", "My-own-password");
        check(!restarted.passwordChangeRequired() && !restarted.competitions().isEmpty(), "Still blocked after the change");
        rejects("incorrect", () -> restarted.login("student1@campus.test", "Temporary-1"));
        restarted.login("student1@campus.test", "My-own-password"); check(!restarted.passwordChangeRequired(), "Asked again");
      }
    });
    test("AR-49", "The exported file marks itself as UTF-8 so Excel shows Arabic team names", () -> {
      try (Fixture f = new Fixture()) {
        f.login("student9"); String team = f.service.createTeam("فريق العين").id();
        f.login("organizer1"); String cid = f.create(CompetitionType.QUIZ, TournamentFormat.SCORE_BASED).id(); f.service.advance(cid);
        f.login("student9"); f.service.register(cid, team); f.login("student1"); f.service.register(cid, "alpha");
        f.login("organizer1"); f.service.advance(cid); f.service.advance(cid);
        f.login("judge1"); f.service.evaluate(cid, team, 20, 0, 0, "Official score"); f.service.evaluate(cid, "alpha", 5, 0, 0, "Official score");
        f.login("organizer1"); byte[] file = f.service.standingsFile(cid);
        check(file[0] == (byte) 0xEF && file[1] == (byte) 0xBB && file[2] == (byte) 0xBF, "Byte order mark missing");
        String text = new String(file, 3, file.length - 3, java.nio.charset.StandardCharsets.UTF_8);
        check(text.equals(f.service.standingsCsv(cid)) && text.contains("1,\"فريق العين\",20.00"), "Arabic name damaged: " + text);
      }
    });
    test("AR-50", "Score rules and match rules each keep every promise of their interface", () -> {
      try (Fixture f = new Fixture()) {
        for (CompetitionType type : CompetitionType.values()) for (TournamentFormat format : TournamentFormat.values()) {
          if (!type.supports(format)) continue;
          Competition c = f.create(type, format);
          if (c.scored()) {
            CompetitionRules rules = CompetitionRules.forCompetition(c); rules.validate(5, 0, 0);
            List<Evaluation> scores = List.of(new Evaluation("e", c.id(), "a", "judge1", 5, 0, 0, "Fine"));
            check(rules.standings(Map.of("a", scores), t -> t).get(0).rank() == 1 && !rules.explanation().isBlank(), "Broken: " + type);
            rejects("no matches", () -> TournamentRules.forFormat(format));
          } else {
            TournamentRules rules = TournamentRules.forFormat(format);
            List<Match> matches = rules.start(c.id(), List.of("a", "b"));
            check(rules.standings(List.of("a", "b"), matches, t -> t).size() == 2 && !rules.matchesComplete(matches), "Broken: " + format);
            rejects("no scores", () -> CompetitionRules.forCompetition(c));
          }
        }
      }
    });
    test("AR-51", "Programming rules rank equal solutions by penalty without help from the service", () -> {
      CompetitionRules rules = CompetitionRules.forFormat(Format.PROGRAMMING);
      Map<String, List<Evaluation>> results = new HashMap<>();
      int[][] values = {{5, 100, 1}, {5, 90, 2}, {5, 120, 0}, {6, 300, 9}};
      for (int i = 0; i < values.length; i++) { String team = "abcd".substring(i, i + 1);
        results.put(team, List.of(new Evaluation(team, "c", team, "j", values[i][0], values[i][1], values[i][2], "Fine"))); }
      List<Standing> rows = rules.standings(results, t -> t);
      check(rows.stream().map(Standing::teamId).toList().equals(List.of("d", "a", "c", "b")), "Wrong order: " + rows);
      check(rows.stream().map(Standing::rank).toList().equals(List.of(1, 2, 2, 4)), "Wrong ranks: " + rows);
    });
    test("AR-52", "The service works on any storage and rolls back when it fails", () -> {
      InMemoryStorage storage = new InMemoryStorage();
      ArenaService service = new ArenaService(storage, true, CLOCK); as(service, "student9");
      int teams = service.teams().size(); storage.broken = true;
      rejects("no changes", () -> service.createTeam("Never saved"));
      rejects("no changes", () -> service.deleteTeam("nova"));
      check(service.teams().size() == teams && storage.load().teams().size() == teams, "Failed change left traces");
      storage.broken = false; service.createTeam("Saved in memory");
      ArenaService restarted = new ArenaService(storage, false, CLOCK); as(restarted, "student9");
      check(restarted.teams().size() == teams + 1, "Change lost after a restart");
    });
    Files.writeString(Path.of("build/arena-test-results.csv"), "Test ID,Status,Description\n" + String.join("\n", results) + "\n");
    String summary = "Executed " + (passed + failed) + " Arena regression checks: " + passed + " passed, " + failed + " failed.\nExecuted at: " + Instant.now() + "\n";
    Files.writeString(Path.of("build/arena-test-summary.txt"), summary); System.out.print(summary);
    if (failed > 0) throw new AssertionError(failed + " Arena checks failed");
  }
}
