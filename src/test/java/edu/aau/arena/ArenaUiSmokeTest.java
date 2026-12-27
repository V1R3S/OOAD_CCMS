package edu.aau.arena;

import edu.aau.ccms.Model;

import edu.aau.arena.repository.Repository;
import edu.aau.arena.service.ArenaService;
import edu.aau.arena.ui.ArenaApp;
import edu.aau.arena.ui.ArenaTheme;
import java.awt.*;
import java.nio.file.*;
import java.time.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javax.swing.*;

/** Exercises real Swing controls on the event thread, using an isolated repository. */
public final class ArenaUiSmokeTest {
  private static ArenaApp app;
  private static ArenaService service;
  private static int passed, failed;
  /** Added to the real time, so a test can move past a deadline. */
  private static Duration timeTravel = Duration.ZERO;

  private static final Clock CLOCK = new Clock() {
    @Override public ZoneId getZone() { return ZoneId.systemDefault(); }
    @Override public Clock withZone(ZoneId zone) { return this; }
    @Override public Instant instant() { return Instant.now().plus(timeTravel); }
  };
  private static final List<String> results = new ArrayList<>();

  private static void check(boolean condition, String message) {
    if (!condition) throw new AssertionError(message);
  }

  private static List<Component> children(Container parent) {
    List<Component> result = new ArrayList<>();
    for (Component child : parent.getComponents()) {
      result.add(child);
      if (child instanceof Container container) result.addAll(children(container));
    }
    return result;
  }

  private static <T extends Component> T find(
      Container parent, Class<T> type, Predicate<T> predicate) {
    return children(parent).stream()
        .filter(type::isInstance)
        .map(type::cast)
        .filter(predicate)
        .findFirst()
        .orElseThrow(() -> new AssertionError("Control not found: " + type.getSimpleName()));
  }

  private static JButton button(String text) {
    return find(app, JButton.class, b -> b.getText().equals(text));
  }

  private static boolean hasButton(String text) {
    return children(app).stream().anyMatch(c -> c instanceof JButton b && b.getText().equals(text));
  }

  private static void login(String account) {
    find(app, JTextField.class, f -> "login-email".equals(f.getName()))
        .setText(account + "@campus.test");
    find(app, JPasswordField.class, f -> "login-password".equals(f.getName()))
        .setText("Campus@2026");
    button("Sign in  →").doClick();
    app.validate();
  }

  private static void as(String account) { service.login(account + "@campus.test", "Campus@2026"); }

  /** Signs in through the form and opens a competition from the list. */
  private static void visit(String account, String cid) {
    button("Sign out").doClick(); login(account); button("Competitions").doClick(); openCompetition(cid);
  }

  /** Shows a tab of the open competition and returns its table. */
  private static JTable tableIn(String tab) {
    JTabbedPane tabs = find(app, JTabbedPane.class, t -> true); tabs.setSelectedIndex(tabs.indexOfTab(tab));
    return find((Container) tabs.getSelectedComponent(), JTable.class, t -> true);
  }

  /** A started project event with alpha and warriors, due in one day. */
  private static String startedProject(String title) {
    as("organizer1");
    String cid = service.createCompetition(title, "Prepared for a UI test.", Model.Format.PROJECT, 8, 4,
        LocalDateTime.now(CLOCK).plusDays(1), java.util.Set.of("judge1")).id();
    service.advance(cid);
    as("student1"); service.register(cid, "alpha");
    as("student3"); service.register(cid, "warriors");
    as("organizer1"); service.advance(cid);
    return cid;
  }

  private static JButton named(String name) { return find(app, JButton.class, b -> name.equals(b.getName())); }

  private static boolean hasLabel(String text) {
    return children(app).stream().anyMatch(c -> c instanceof JLabel l && l.getText() != null && l.getText().contains(text));
  }

  private static void openPage(String account, String page) {
    button("Sign out").doClick(); login(account); button(page).doClick();
  }

  private static void answer(JDialog dialog, String key) {
    find(dialog, JButton.class, b -> b.getText().equals(UIManager.getString("OptionPane." + key + "ButtonText"))).doClick();
  }

  private static boolean hasText(String text) {
    return children(app).stream().anyMatch(c -> c instanceof JTextArea a && a.getText().contains(text));
  }

  private static JTextField input(String name) { return find(app, JTextField.class, f -> name.equals(f.getName())); }

  private static long cards() {
    return children(app).stream()
        .filter(
            c ->
                c instanceof JButton
                    && c.getName() != null
                    && c.getName().startsWith("open-competition-"))
        .count();
  }

  private static void openCompetition(String id) {
    find(app, JButton.class, b -> ("open-competition-" + id).equals(b.getName())).doClick();
  }

  private static void modal(Runnable open, Consumer<JDialog> interaction) {
    AtomicReference<Throwable> error = new AtomicReference<>();
    Timer timer = new Timer(80, null);
    Timer timeout =
        new Timer(
            8000,
            event -> {
              error.compareAndSet(
                  null, new AssertionError("Dialog did not complete within eight seconds"));
              for (Window window : Window.getWindows())
                if (window instanceof JDialog) window.dispose();
            });
    timeout.setRepeats(false);
    timer.addActionListener(
        event -> {
          for (Window window : Window.getWindows()) {
            if (window instanceof JDialog dialog && dialog.isVisible()) {
              timer.stop();
              try {
                interaction.accept(dialog);
              } catch (Throwable failure) {
                error.set(failure);
                dialog.dispose();
              }
              break;
            }
          }
        });
    timer.start();
    timeout.start();
    try {
      open.run();
    } finally {
      timer.stop();
      timeout.stop();
    }
    if (error.get() != null) throw new AssertionError("Dialog interaction failed", error.get());
  }

  private static void test(String id, String description, Runnable action) throws Exception {
    AtomicReference<Throwable> failure = new AtomicReference<>();
    SwingUtilities.invokeAndWait(
        () -> {
          try {
            action.run();
          } catch (Throwable error) {
            failure.set(error);
          }
        });
    if (failure.get() == null) {
      passed++;
      results.add(id + ",PASS,\"" + description + "\"");
      System.out.println("PASS " + id + " " + description);
    } else {
      failed++;
      results.add(id + ",FAIL,\"" + description + "\"");
      System.err.println("FAIL " + id + " " + description);
      failure.get().printStackTrace();
    }
  }

  public static void main(String[] args) throws Exception {
    passed = 0;
    failed = 0;
    results.clear();
    Files.createDirectories(Path.of("build"));
    if (GraphicsEnvironment.isHeadless())
      throw new IllegalStateException("UI tests need a graphical Windows/macOS/Linux session.");
    Path root = Files.createTempDirectory(Path.of("build"), "ui-smoke-");
    try (Repository repository = new Repository(root.resolve("campus.bin"))) {
      service = new ArenaService(repository, true, CLOCK);
      SwingUtilities.invokeAndWait(
          () -> {
            app = new ArenaApp(service);
            app.setVisible(true);
          });
      try {
        test(
            "UI-01",
            "Sign-in controls and packaged university artwork are available",
            () -> {
              check(
                  ArenaTheme.class.getResource("/aau.png") != null,
                  "Logo missing from application classpath");
              check(
                  find(app, JPasswordField.class, f -> "login-password".equals(f.getName()))
                          .getPassword()
                          .length
                      == 0,
                  "Password not empty");
            });
        test(
            "UI-02",
            "Organizer signs in through the real form and sees permitted navigation",
            () -> {
              login("organizer1");
              check(
                  hasButton("Activity") && !hasButton("People"), "Incorrect organizer navigation");
              check(cards() == 3, "Dashboard should contain three competition cards");
            });
        test(
            "UI-03",
            "Search handles no results and restores cards when cleared",
            () -> {
              button("Competitions").doClick();
              JTextField search =
                  find(app, JTextField.class, f -> "competition-search".equals(f.getName()));
              search.setText("does-not-exist");
              check(cards() == 0, "Search did not filter cards");
              search.setText("");
              check(cards() == 5, "Clearing search did not restore all five seeded competitions");
            });
        test(
            "UI-04",
            "Format filter and competition card navigate to the correct event",
            () -> {
              find(app, JComboBox.class, c -> "competition-format-filter".equals(c.getName()))
                  .setSelectedIndex(2);
              check(cards() == 1, "Knockout filter should show one card");
              openCompetition("robotics");
              check(
                  find(app, JLabel.class, l -> "page-heading".equals(l.getName()))
                      .getText()
                      .equals("Robotics Challenge"),
                  "Wrong competition opened");
            });
        test(
            "UI-05",
            "Bracket tab displays the seeded round",
            () -> {
              JTabbedPane tabs = find(app, JTabbedPane.class, t -> true);
              tabs.setSelectedIndex(tabs.indexOfTab("Bracket"));
              check(
                  children(app).stream()
                      .anyMatch(c -> c instanceof JLabel l && l.getText().equals("SEMIFINALS")),
                  "Round missing");
            });
        test(
            "UI-06",
            "Results page shows published standings",
            () -> {
              button("Results").doClick();
              check(
                  find(app, JTable.class, t -> true).getRowCount() == 3,
                  "Published standings missing");
            });
        test(
            "UI-07",
            "Sign-out returns to an empty sign-in form",
            () -> {
              button("Sign out").doClick();
              check(
                  find(app, JTextField.class, f -> "login-email".equals(f.getName()))
                      .getText()
                      .isEmpty(),
                  "Email retained after sign-out");
              check(
                  find(app, JPasswordField.class, f -> true).getPassword().length == 0,
                  "Password retained after sign-out");
            });
        test(
            "UI-08",
            "Student navigation hides organizer and judge functions",
            () -> {
              login("student1");
              check(
                  !hasButton("Activity") && !hasButton("People") && !hasButton("Judging studio"),
                  "Unauthorized navigation visible");
              button("Competitions").doClick();
              check(!hasButton("+  Create competition"), "Student sees competition creation");
            });
        test(
            "UI-09",
            "Create-team dialog saves through the service and refreshes the roster",
            () -> {
              button("My teams").doClick();
              int before = service.teams().size();
              modal(
                  () -> button("+  Create a team").doClick(),
                  dialog -> {
                    find(dialog, JTextField.class, f -> true).setText("UI Smoke Team");
                    find(
                            dialog,
                            JButton.class,
                            b -> b.getText().equals(UIManager.getString("OptionPane.okButtonText")))
                        .doClick();
                  });
              check(service.teams().size() == before + 1, "Team was not created");
              check(
                  children(app).stream()
                      .anyMatch(c -> c instanceof JLabel l && l.getText().equals("UI Smoke Team")),
                  "New team not rendered");
            });
        test(
            "UI-10",
            "Judging studio lists only the current judge's assignments",
            () -> {
              button("Sign out").doClick();
              login("judge3");
              button("Judging studio").doClick();
              check(cards() == 2, "Judge 3 should see robotics and the league only");
              openCompetition("robotics");
              JTabbedPane tabs = find(app, JTabbedPane.class, t -> true);
              tabs.setSelectedIndex(tabs.indexOfTab("Bracket"));
              check(hasButton("Record winner"), "Active bracket judging action missing");
            });
        test(
            "UI-11",
            "Match-winner dialog persists the selected team",
            () -> {
              modal(
                  () -> button("Record winner").doClick(),
                  dialog ->
                      find(
                              dialog,
                              JButton.class,
                              b ->
                                  b.getText()
                                      .equals(UIManager.getString("OptionPane.okButtonText")))
                          .doClick());
              check(
                  service.matches("robotics").stream().anyMatch(m -> m.winnerId() != null),
                  "Winner was not recorded");
            });
        test(
            "UI-12",
            "Administrator opens the account directory",
            () -> {
              button("Sign out").doClick();
              login("admin");
              button("People").doClick();
              check(
                  find(app, JTable.class, t -> true).getRowCount() == 16,
                  "Account directory incomplete");
            });
        test(
            "UI-13",
            "Canceling account creation leaves stored users unchanged",
            () -> {
              int before = service.users().size();
              modal(
                  () -> button("+  Add account").doClick(),
                  dialog ->
                      find(dialog, JButton.class, b -> b.getText().equals("Cancel")).doClick());
              check(service.users().size() == before, "Cancel changed users");
            });
        test(
            "UI-14",
            "Competition cards remain within the viewport at minimum window size",
            () -> {
              app.setSize(1280, 800);
              button("Competitions").doClick();
              app.validate();
              JScrollPane scroll =
                  find(app, JScrollPane.class, s -> s.getViewport().getView() instanceof JPanel);
              check(
                  scroll.getViewport().getView().getWidth() <= scroll.getViewport().getWidth(),
                  "Horizontal layout overflow");
              check(cards() == 5, "Cards missing at minimum size");
            });
        test(
            "UI-15",
            "Project scoring dialog calculates a live total and saves the review",
            () -> {
              // Prepare a ready-to-judge fixture through the service, then exercise the UI.
              service.login("organizer1@campus.test", "Campus@2026");
              service.advance("hackathon");
              String[] accounts = {"student1", "student3", "student5"};
              String[] teams = {"alpha", "warriors", "innovators"};
              for (int i = 0; i < accounts.length; i++) {
                service.login(accounts[i] + "@campus.test", "Campus@2026");
                service.submit(
                    "hackathon",
                    teams[i],
                    "UI review project",
                    "Project prepared for the scoring dialog test.",
                    "https://example.com/project");
              }
              service.login("organizer1@campus.test", "Campus@2026");
              service.advance("hackathon");
              button("Sign out").doClick();
              login("judge1");
              button("Judging studio").doClick();
              openCompetition("hackathon");
              modal(
                  () -> button("Evaluate a submission").doClick(),
                  dialog -> {
                    find(
                            dialog,
                            JSpinner.class,
                            s ->
                                s.getAccessibleContext()
                                    .getAccessibleName()
                                    .startsWith("Innovation"))
                        .setValue(90);
                    find(
                            dialog,
                            JSpinner.class,
                            s ->
                                s.getAccessibleContext()
                                    .getAccessibleName()
                                    .startsWith("Execution"))
                        .setValue(80);
                    find(
                            dialog,
                            JSpinner.class,
                            s ->
                                s.getAccessibleContext()
                                    .getAccessibleName()
                                    .startsWith("Presentation"))
                        .setValue(70);
                    check(
                        find(dialog, JLabel.class, l -> "evaluation-total".equals(l.getName()))
                            .getText()
                            .equals("81.50 / 100"),
                        "Incorrect live weighted total");
                    find(dialog, JTextArea.class, a -> a.isEditable())
                        .setText(
                            "Clear concept, strong execution, and a well-structured presentation.");
                    find(dialog, JButton.class, b -> b.getText().equals("Save")).doClick();
                  });
              check(service.evaluations("hackathon").size() == 1, "Review was not saved");
            });
        test(
            "UI-16",
            "User-supplied markup remains literal in names and table cells",
            () -> {
              String literal = "<html><b>Literal name</b></html>";
              button("Sign out").doClick();
              login("admin");
              service.createUser(literal, "literal@campus.test", Model.Role.STUDENT, "Campus@2026");
              button("People").doClick();
              JTable table = find(app, JTable.class, t -> true);
              int row = 0;
              while (row < table.getRowCount() && !literal.equals(table.getValueAt(row, 0))) row++;
              check(row < table.getRowCount(), "Literal account missing from directory");
              JLabel cell = (JLabel) table.prepareRenderer(table.getCellRenderer(row, 0), row, 0);
              check(literal.equals(cell.getText()), "Account name was changed");
              check(cell.getClientProperty("html") == null, "Table interpreted user HTML");
              check(
                  cell.getToolTipText().contains("&lt;html&gt;"),
                  "Tooltip failed to escape markup");
              button("Sign out").doClick();
              login("student1");
              service.createTeam(literal);
              button("My teams").doClick();
              JLabel name = find(app, JLabel.class, l -> literal.equals(l.getText()));
              check(name.getClientProperty("html") == null, "Team label interpreted user HTML");
            });
        test("UI-17", "Arena branding appears in window login and sidebar", () -> {
          check(app.getTitle().startsWith("Arena"), "Old window title");
          button("Sign out").doClick();
          check(children(app).stream().anyMatch(c -> c instanceof JLabel l && l.getText().equals("WELCOME TO ARENA")), "Login branding missing");
          login("organizer1");
          check(children(app).stream().anyMatch(c -> c instanceof JLabel l && l.getText().equals("Arena")), "Sidebar branding missing");
        });
        test("UI-18", "Creation form filters compatible formats and reveals quiz settings", () -> {
          button("Competitions").doClick();
          int before = service.competitions().size();
          modal(() -> button("+  Create competition").doClick(), dialog -> {
            JComboBox types = find(dialog, JComboBox.class, c -> "competition-type".equals(c.getName()));
            JComboBox formats = find(dialog, JComboBox.class, c -> "tournament-format".equals(c.getName()));
            JSpinner quiz = find(dialog, JSpinner.class, s -> "quiz-maximum".equals(s.getName()));
            check(formats.getItemCount() == 1 && !quiz.isVisible(), "Project exposed irrelevant controls");
            types.setSelectedItem(Model.CompetitionType.QUIZ);
            check(formats.getItemCount() == 3 && quiz.isVisible(), "Quiz controls missing");
            formats.setSelectedItem(Model.TournamentFormat.ROUND_ROBIN);
            String explanation = find(dialog, JTextArea.class, a -> "competition-rules-explanation".equals(a.getName())).getText();
            check(explanation.contains("Win 3") && explanation.contains("points"), "League explanation missing");
            types.setSelectedItem(Model.CompetitionType.MATCH);
            check(formats.getItemCount() == 2 && !quiz.isVisible(), "General-match controls incorrect");
            find(dialog, JButton.class, b -> b.getText().equals("Cancel")).doClick();
          });
          check(service.competitions().size() == before, "Cancelled draft saved");
        });
        test("UI-19", "Creation form saves a quiz league with selected settings", () -> {
          modal(() -> button("+  Create competition").doClick(), dialog -> {
            find(dialog, JTextField.class, f -> "competition-title".equals(f.getName())).setText("UI Quiz League");
            find(dialog, JTextArea.class, a -> a.isEditable()).setText("A league created through the real Swing form.");
            find(dialog, JComboBox.class, c -> "competition-type".equals(c.getName())).setSelectedItem(Model.CompetitionType.QUIZ);
            find(dialog, JComboBox.class, c -> "tournament-format".equals(c.getName())).setSelectedItem(Model.TournamentFormat.ROUND_ROBIN);
            find(dialog, JSpinner.class, s -> "quiz-maximum".equals(s.getName())).setValue(30);
            find(dialog, JList.class, l -> true).setSelectedIndex(0);
            find(dialog, JButton.class, b -> b.getText().equals("Save")).doClick();
          });
          Model.Competition c = service.competitions().stream().filter(x -> x.title().equals("UI Quiz League")).findFirst().orElseThrow();
          check(c.type() == Model.CompetitionType.QUIZ && c.tournamentFormat() == Model.TournamentFormat.ROUND_ROBIN && c.quizMaxPoints() == 30, "Incorrect saved settings");
        });
        test("UI-20", "Quiz scoring presents one points control and saves without submissions", () -> {
          button("Sign out").doClick(); login("judge2"); button("Judging studio").doClick(); openCompetition("quiz");
          JTabbedPane tabs = find(app, JTabbedPane.class, t -> true);
          check(tabs.indexOfTab("Submissions") == -1, "Quiz exposed submissions");
          modal(() -> button("Record quiz points").doClick(), dialog -> {
            check(children(dialog).stream().filter(JSpinner.class::isInstance).count() == 1, "Irrelevant scoring fields visible");
            find(dialog, JSpinner.class, s -> true).setValue(18);
            find(dialog, JTextArea.class, a -> a.isEditable()).setText("18 correct answers verified by the judge.");
            check(find(dialog, JLabel.class, l -> "evaluation-total".equals(l.getName())).getText().equals("18 / 20 points"), "Points preview incorrect");
            find(dialog, JButton.class, b -> b.getText().equals("Save")).doClick();
          });
          check(service.evaluations("quiz").get(0).a() == 18, "Quiz result missing");
        });
        test("UI-21", "League fixture dialog saves a draw and refreshes the results", () -> {
          button("Sign out").doClick(); login("judge3"); button("Judging studio").doClick(); openCompetition("league");
          JTabbedPane tabs = find(app, JTabbedPane.class, t -> true); tabs.setSelectedIndex(tabs.indexOfTab("Fixtures"));
          JTable fixtures = find((Container) tabs.getSelectedComponent(), JTable.class, t -> true);
          check(fixtures.getRowCount() == 3, "Missing odd-team fixtures"); fixtures.setRowSelectionInterval(0, 0);
          modal(() -> button("Record selected match score").doClick(), dialog -> {
            find(dialog, JSpinner.class, s -> "match-left-score".equals(s.getName())).setValue(2);
            find(dialog, JSpinner.class, s -> "match-right-score".equals(s.getName())).setValue(2);
            find(dialog, JButton.class, b -> b.getText().equals("Save")).doClick();
          });
          check(service.matches("league").stream().anyMatch(Model.Match::drawn), "Draw not saved");
          JTabbedPane refreshed = find(app, JTabbedPane.class, t -> true);
          check(refreshed.getTitleAt(refreshed.getSelectedIndex()).equals("Fixtures"), "Saving a result lost the fixture tab");
          button("Sign out").doClick(); login("organizer1"); button("Competitions").doClick(); openCompetition("league");
          tabs = find(app, JTabbedPane.class, t -> true); tabs.setSelectedIndex(tabs.indexOfTab("Results preview"));
          JTable table = find((Container) tabs.getSelectedComponent(), JTable.class, t -> true);
          check(table.getColumnCount() == 10 && table.getRowCount() == 3, "Full league table missing");
        });
        test("UI-22", "Workspace remains within the viewport at 1100 by 720", () -> {
          app.setSize(1100, 720); button("Competitions").doClick(); app.validate();
          JScrollPane scroll = find(app, JScrollPane.class, s -> s.getViewport().getView() instanceof JPanel);
          check(scroll.getViewport().getView().getWidth() <= scroll.getViewport().getWidth(), "Workspace wider than viewport");
          check(cards() == 6, "Seeded competitions or new quiz league missing");
        });
        test("UI-23", "A team that missed the deadline is not offered for scoring and is listed last", () -> {
          String cid = startedProject("UI Missed Deadline");
          as("student1"); service.submit(cid, "alpha", "Project", "A complete project.", "https://example.com");
          timeTravel = timeTravel.plusDays(2);
          as("organizer1"); service.advance(cid);
          visit("judge1", cid);
          modal(() -> button("Evaluate a submission").doClick(), dialog -> {
            check(find(dialog, JComboBox.class, c -> true).getItemCount() == 1, "Team without a submission offered");
            find(dialog, JTextArea.class, a -> a.isEditable()).setText("Reviewed.");
            find(dialog, JButton.class, b -> b.getText().equals("Save")).doClick();
          });
          as("organizer1"); service.advance(cid);
          visit("student3", cid);
          JTable board = tableIn("Leaderboard");
          check(board.getRowCount() == 2 && board.getValueAt(1, 1).equals("Code Warriors"), "Missing team not last");
          check(board.getValueAt(1, 0).equals("—") && board.getValueAt(1, 2).equals("—")
              && board.getValueAt(1, 3).equals("No submission"), "Missing team shown with a rank or score");
        });
        test("UI-24", "The organizer extends a passed deadline from the competition page", () -> {
          String cid = startedProject("UI Extended Deadline");
          timeTravel = timeTravel.plusDays(2);
          LocalDateTime later = LocalDateTime.now(CLOCK).plusDays(3).withSecond(0).withNano(0);
          visit("organizer1", cid);
          modal(() -> button("Extend deadline").doClick(), dialog -> {
            find(dialog, JSpinner.class, s -> "new-deadline".equals(s.getName()))
                .setValue(java.util.Date.from(later.atZone(ZoneId.systemDefault()).toInstant()));
            find(dialog, JButton.class, b -> b.getText().equals("Save")).doClick();
          });
          check(service.competition(cid).deadline().equals(later), "Deadline is " + service.competition(cid).deadline());
          visit("student1", cid); check(!hasButton("Extend deadline"), "Student can extend the deadline");
        });
        test("UI-25", "Cancelling asks first and then shows the event as cancelled without results", () -> {
          String cid = startedProject("UI Cancelled Event");
          visit("organizer1", cid);
          modal(() -> button("Cancel competition").doClick(), dialog ->
              find(dialog, JButton.class, b -> b.getText().equals(UIManager.getString("OptionPane.noButtonText"))).doClick());
          check(service.competition(cid).phase() == Model.Phase.ACTIVE, "Answering No cancelled the event");
          check(children(app).stream().noneMatch(c -> c instanceof JLabel l && l.getText().equals("Cancelled")), "Running event shows a cancelled step");
          modal(() -> button("Cancel competition").doClick(), dialog ->
              find(dialog, JButton.class, b -> b.getText().equals(UIManager.getString("OptionPane.yesButtonText"))).doClick());
          check(service.competition(cid).phase() == Model.Phase.CANCELLED, "Answering Yes did not cancel the event");
          check(children(app).stream().anyMatch(c -> c instanceof JLabel l && l.getText().equals("Cancelled")), "Cancelled label missing");
          check(!hasButton("Cancel competition") && !hasButton("Extend deadline") && !hasButton("Begin judging  →"), "Cancelled event still offers actions");
          JTabbedPane tabs = find(app, JTabbedPane.class, t -> true);
          check(tabs.indexOfTab("Results preview") == -1, "Cancelled event previews results");
          button("Results").doClick();
          check(children(app).stream().noneMatch(c -> c instanceof JLabel l && l.getText().equals("UI Cancelled Event")), "Cancelled event on the results page");
        });
        test("UI-26", "An archived event keeps showing the team size it was played with", () -> {
          as("student10"); String solo = service.createTeam("UI Old Roster").id();
          as("student9"); service.requestToJoin(solo);
          as("student10"); service.acceptJoinRequest(service.joinRequests().get(0).id());
          as("organizer1");
          String cid = service.createCompetition("UI Archived Quiz", "Prepared for a UI test.", Model.CompetitionType.QUIZ,
              Model.TournamentFormat.SCORE_BASED, 8, 4, LocalDateTime.now(CLOCK).plusDays(1), java.util.Set.of("judge1"), 20).id();
          service.advance(cid);
          as("student10"); service.register(cid, solo); as("student1"); service.register(cid, "alpha");
          as("organizer1"); service.advance(cid); service.advance(cid);
          as("judge1"); service.evaluate(cid, solo, 9, 0, 0, "Good."); service.evaluate(cid, "alpha", 8, 0, 0, "Good.");
          as("organizer1"); service.advance(cid); service.advance(cid);
          as("student9"); service.leaveTeam(solo);
          visit("organizer1", cid);
          JTable teams = tableIn("Teams");
          check(teams.getValueAt(0, 0).equals("UI Old Roster") && teams.getValueAt(0, 2).toString().equals("2"),
              "Archived event shows " + teams.getValueAt(0, 2) + " members");
        });
        test("UI-27", "A student asks to join and the captain accepts on the team page", () -> {
          openPage("student3", "My teams");
          named("join-nova").doClick();
          check(hasLabel("REQUEST SENT") && !service.team("nova").members().contains("student3"), "Request not shown or joined at once");
          check(!hasButton("Accept"), "Student can accept the own request");
          openPage("student9", "My teams");
          check(hasLabel("Noor Ali wants to join"), "Captain does not see who asks");
          button("Accept").doClick();
          check(service.team("nova").members().contains("student3") && !hasButton("Accept"), "Request not accepted");
        });
        test("UI-28", "A captain deletes one team and hands over another on the team page", () -> {
          openPage("student10", "My teams");
          modal(() -> button("Delete team").doClick(), dialog -> answer(dialog, "no"));
          check(hasLabel("UI Old Roster"), "Answering No deleted the team");
          modal(() -> button("Delete team").doClick(), dialog -> answer(dialog, "yes"));
          check(!hasLabel("UI Old Roster"), "Deleted team still listed");
          visit("organizer1", service.competitions().stream().filter(c -> c.title().equals("UI Archived Quiz")).findFirst().orElseThrow().id());
          check(tableIn("Teams").getValueAt(0, 0).equals("UI Old Roster"), "Archived event lost the deleted team");
          openPage("student9", "My teams");
          modal(() -> button("Change captain").doClick(), dialog -> answer(dialog, "ok"));
          check(service.team("nova").captainId().equals("student10") && !hasButton("Change captain"), "Captaincy not transferred");
        });
        test("UI-29", "A completely tied league names all joint champions", () -> {
          as("organizer1");
          String cid = service.createCompetition("UI Tied League", "Prepared for a UI test.", Model.CompetitionType.MATCH,
              Model.TournamentFormat.ROUND_ROBIN, 8, 4, LocalDateTime.now(CLOCK).plusDays(1), java.util.Set.of("judge1"), 0).id();
          service.advance(cid);
          as("student1"); service.register(cid, "alpha"); as("student3"); service.register(cid, "warriors");
          as("organizer1"); service.advance(cid);
          as("judge1"); service.recordMatchScore(service.matches(cid).get(0).id(), 1, 1);
          visit("organizer1", cid); tableIn("Results preview");
          check(hasLabel("Joint champions: Code Warriors, Team Alpha"), "Joint champions not named");
        });
        test("UI-30", "An empty Arena asks for the first administrator and never shows a demo password", () -> {
          button("Sign out").doClick(); check(hasText("Campus@2026"), "Demo hint missing for demo data");
          ArenaApp demoApp = app; ArenaService demoService = service;
          try (Repository empty = new Repository(Files.createTempDirectory(Path.of("build"), "ui-setup-").resolve("arena.bin"))) {
            service = new ArenaService(empty, false, CLOCK); app = new ArenaApp(service); app.setVisible(true);
            check(!hasButton("Sign in  →") && !hasText("Campus@2026"), "Sign-in shown before setup");
            input("setup-name").setText("Real Admin"); input("setup-email").setText("real@campus.test");
            input("setup-password").setText("Campus@2026");
            button("Create administrator  →").doClick();
            check(hasButton("People") && service.users().size() == 1, "Administrator not signed in after setup");
            button("Sign out").doClick();
            check(hasButton("Sign in  →") && !hasText("Campus@2026"), "Demo password shown for real data");
            app.dispose();
          } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e);
          } finally { app = demoApp; service = demoService; }
          login("organizer1");
        });
        test("UI-31", "A temporary password from the administrator leads to choosing a new one", () -> {
          openPage("admin", "People");
          JTable people = find(app, JTable.class, t -> true);
          int row = 0; while (!"student8@campus.test".equals(people.getValueAt(row, 1))) row++;
          people.setRowSelectionInterval(row, row);
          modal(() -> button("Set temporary password").doClick(), dialog -> {
            find(dialog, JPasswordField.class, f -> true).setText("Temporary-1");
            find(dialog, JButton.class, b -> b.getText().equals("Save")).doClick();
          });
          button("Sign out").doClick();
          input("login-email").setText("student8@campus.test"); input("login-password").setText("Temporary-1");
          button("Sign in  →").doClick();
          check(!hasButton("Overview"), "Workspace opened with a temporary password");
          input("new-password").setText("My-own-password"); button("Save and continue  →").doClick();
          check(hasButton("Overview") && service.currentUser().id().equals("student8"), "Not signed in with the new password");
          button("Sign out").doClick(); login("organizer1");
        });
        test("UI-32", "The greeting follows the local time", () -> {
          String[] expected = {"Good evening", "Good morning", "Good afternoon", "Good evening"};
          int[] hours = {2, 8, 14, 20};
          for (int i = 0; i < hours.length; i++) {
            LocalDateTime now = LocalDateTime.now(CLOCK);
            timeTravel = timeTravel.plus(Duration.between(now, now.toLocalDate().plusDays(1).atTime(hours[i], 0)));
            button("Overview").doClick();
            String heading = find(app, JLabel.class, l -> "page-heading".equals(l.getName())).getText();
            check(heading.startsWith(expected[i]), "At " + hours[i] + ":00 the page says " + heading);
          }
        });
        test("UI-33", "The overview does not claim that every competition is from this term", () -> {
          button("Overview").doClick();
          check(hasLabel("All competitions") && !hasLabel("this term"), "Label does not match the number");
        });
        test("UI-34", "The deadline of a new competition is chosen with a date and time control", () -> {
          LocalDateTime deadline = LocalDateTime.now(CLOCK).plusDays(12).withHour(17).withMinute(30).withSecond(0).withNano(0);
          button("Competitions").doClick();
          modal(() -> button("+  Create competition").doClick(), dialog -> {
            find(dialog, JTextField.class, f -> "competition-title".equals(f.getName())).setText("UI Date Control");
            find(dialog, JTextArea.class, a -> a.isEditable()).setText("Created with the date control.");
            find(dialog, JSpinner.class, s -> "competition-deadline".equals(s.getName()))
                .setValue(java.util.Date.from(deadline.atZone(ZoneId.systemDefault()).toInstant()));
            find(dialog, JList.class, l -> true).setSelectedIndex(0);
            find(dialog, JButton.class, b -> b.getText().equals("Save")).doClick();
          });
          check(service.competitions().stream().anyMatch(c -> c.title().equals("UI Date Control") && c.deadline().equals(deadline)), "Deadline not saved");
        });
        // Started like the real application, so this part runs outside the event thread.
        ArenaApp.main(new String[] {"--demo", "--data", root.resolve("startup.bin").toString()});
        ArenaApp started = null;
        boolean loadingShown = false;
        for (int wait = 0; wait < 1000 && started == null; wait++) {
          for (Window window : Window.getWindows()) {
            if (!window.isVisible()) continue;
            if ("arena-loading".equals(window.getName())) loadingShown = true;
            if (window instanceof ArenaApp other && other != app) started = other;
          }
          Thread.sleep(20);
        }
        boolean loadingFirst = loadingShown;
        ArenaApp second = started;
        test("UI-35", "The first launch shows a loading window while the demo accounts are prepared", () -> {
          check(second != null, "Arena did not open within twenty seconds");
          second.dispose();
          check(loadingFirst, "No window while loading");
          for (Window window : Window.getWindows())
            check(!"arena-loading".equals(window.getName()) || !window.isVisible(), "Loading window stayed open");
        });
        // Swing scrolls after the event that opened the page, so signing in is a separate event.
        SwingUtilities.invokeAndWait(() -> { button("Sign out").doClick(); login("organizer1"); });
        test("UI-36", "The overview opens at the top with the greeting visible", () -> {
          JScrollPane scroll = find(app, JScrollPane.class, s -> s.getViewport().getView() instanceof JPanel);
          check(scroll.getVerticalScrollBar().getValue() == 0, "Overview opens scrolled to " + scroll.getVerticalScrollBar().getValue());
        });
        test("UI-37", "Reviews name each score instead of showing A / B / C", () -> {
          visit("organizer1", "programming");
          JTable reviews = tableIn("Reviews");
          check(reviews.getColumnName(2).equals("Scores"), "Unclear column " + reviews.getColumnName(2));
          check(reviews.getValueAt(0, 2).equals("8 solved · 180 min · 2 wrong"), "Unclear scores: " + reviews.getValueAt(0, 2));
        });
      } finally {
        SwingUtilities.invokeAndWait(
            () -> {
              for (Window window : Window.getWindows()) window.dispose();
            });
      }
    }
    Files.writeString(
        Path.of("build/ui-test-results.csv"),
        "Test ID,Status,Description\n" + String.join("\n", results) + "\n");
    String summary =
        "Executed "
            + (passed + failed)
            + " Swing UI checks: "
            + passed
            + " passed, "
            + failed
            + " failed.\nExecuted at: "
            + Instant.now()
            + "\n";
    Files.writeString(Path.of("build/ui-test-summary.txt"), summary);
    System.out.print(summary);
    if (failed > 0) throw new AssertionError(failed + " UI checks failed");
  }
}
