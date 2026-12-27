package edu.aau.arena;

import static org.junit.jupiter.api.Assertions.*;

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
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

/**
 * Uses the real window like a person does. The tests are one long visit, so their order is fixed.
 * They open windows and are therefore off by default: mvn -Pui-tests test
 */
@EnabledIfSystemProperty(named = "arena.uiTests", matches = "true")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ArenaUiSmokeTest {
  private static ArenaApp app;
  private static ArenaService service;
  private static Repository repository;
  @TempDir static Path root;
  /** Added to the real time, so a test can move past a deadline. */
  private static Duration timeTravel = Duration.ZERO;

  private static final Clock CLOCK = new Clock() {
    @Override public ZoneId getZone() { return ZoneId.systemDefault(); }
    @Override public Clock withZone(ZoneId zone) { return this; }
    @Override public Instant instant() { return Instant.now().plus(timeTravel); }
  };

  @BeforeAll
  static void openWindow() throws Exception {
    assertFalse(GraphicsEnvironment.isHeadless(), "UI tests need a graphical Windows, macOS or Linux session.");
    repository = new Repository(root.resolve("campus.bin"));
    service = new ArenaService(repository, true, CLOCK);
    onScreen(() -> {
      app = new ArenaApp(service);
      app.setVisible(true);
    });
  }

  @AfterAll
  static void closeWindows() throws Exception {
    onScreen(() -> {
      for (Window window : Window.getWindows()) window.dispose();
    });
    repository.close();
  }

  /** Swing may only be used on its own event thread. A failure there must still reach JUnit. */
  private static void onScreen(Runnable action) throws Exception {
    try {
      SwingUtilities.invokeAndWait(action);
    } catch (java.lang.reflect.InvocationTargetException e) {
      if (e.getCause() instanceof Error error) throw error;
      throw e;
    }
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

  private static void as(String account) { TestSupport.as(service, account); }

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

  @Test @Order(1)
  @DisplayName("UI-01 Sign-in controls and packaged university artwork are available")
  void ui01SignInControlsAndPackagedUniversityArtwork() throws Exception {
    onScreen(() -> {
      assertTrue(
          ArenaTheme.class.getResource("/aau.png") != null,
          "Logo missing from application classpath");
      assertTrue(
          find(app, JPasswordField.class, f -> "login-password".equals(f.getName()))
                  .getPassword()
                  .length
              == 0,
          "Password not empty");
    });
  }

  @Test @Order(2)
  @DisplayName("UI-02 Organizer signs in through the real form and sees permitted navigation")
  void ui02OrganizerSignsInThroughRealForm() throws Exception {
    onScreen(() -> {
      login("organizer1");
      assertTrue(
          hasButton("Activity") && !hasButton("People"), "Incorrect organizer navigation");
      assertTrue(cards() == 3, "Dashboard should contain three competition cards");
    });
  }

  @Test @Order(3)
  @DisplayName("UI-03 Search handles no results and restores cards when cleared")
  void ui03SearchHandlesNoResultsAndRestoresCards() throws Exception {
    onScreen(() -> {
      button("Competitions").doClick();
      JTextField search =
          find(app, JTextField.class, f -> "competition-search".equals(f.getName()));
      search.setText("does-not-exist");
      assertTrue(cards() == 0, "Search did not filter cards");
      search.setText("");
      assertTrue(cards() == 5, "Clearing search did not restore all five seeded competitions");
    });
  }

  @Test @Order(4)
  @DisplayName("UI-04 Format filter and competition card navigate to the correct event")
  void ui04FormatFilterAndCompetitionCardNavigate() throws Exception {
    onScreen(() -> {
      find(app, JComboBox.class, c -> "competition-format-filter".equals(c.getName()))
          .setSelectedIndex(2);
      assertTrue(cards() == 1, "Knockout filter should show one card");
      openCompetition("robotics");
      assertTrue(
          find(app, JLabel.class, l -> "page-heading".equals(l.getName()))
              .getText()
              .equals("Robotics Challenge"),
          "Wrong competition opened");
    });
  }

  @Test @Order(5)
  @DisplayName("UI-05 Bracket tab displays the seeded round")
  void ui05BracketTabDisplaysSeededRound() throws Exception {
    onScreen(() -> {
      JTabbedPane tabs = find(app, JTabbedPane.class, t -> true);
      tabs.setSelectedIndex(tabs.indexOfTab("Bracket"));
      assertTrue(
          children(app).stream()
              .anyMatch(c -> c instanceof JLabel l && l.getText().equals("SEMIFINALS")),
          "Round missing");
    });
  }

  @Test @Order(6)
  @DisplayName("UI-06 Results page shows published standings")
  void ui06ResultsPageShowsPublishedStandings() throws Exception {
    onScreen(() -> {
      button("Results").doClick();
      assertTrue(
          find(app, JTable.class, t -> true).getRowCount() == 3,
          "Published standings missing");
    });
  }

  @Test @Order(7)
  @DisplayName("UI-07 Sign-out returns to an empty sign-in form")
  void ui07SignOutReturnsToEmptySign() throws Exception {
    onScreen(() -> {
      button("Sign out").doClick();
      assertTrue(
          find(app, JTextField.class, f -> "login-email".equals(f.getName()))
              .getText()
              .isEmpty(),
          "Email retained after sign-out");
      assertTrue(
          find(app, JPasswordField.class, f -> true).getPassword().length == 0,
          "Password retained after sign-out");
    });
  }

  @Test @Order(8)
  @DisplayName("UI-08 Student navigation hides organizer and judge functions")
  void ui08StudentNavigationHidesOrganizerAndJudgeFunctions() throws Exception {
    onScreen(() -> {
      login("student1");
      assertTrue(
          !hasButton("Activity") && !hasButton("People") && !hasButton("Judging studio"),
          "Unauthorized navigation visible");
      button("Competitions").doClick();
      assertTrue(!hasButton("+  Create competition"), "Student sees competition creation");
    });
  }

  @Test @Order(9)
  @DisplayName("UI-09 Create-team dialog saves through the service and refreshes the roster")
  void ui09CreateTeamDialogSavesThroughService() throws Exception {
    onScreen(() -> {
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
      assertTrue(service.teams().size() == before + 1, "Team was not created");
      assertTrue(
          children(app).stream()
              .anyMatch(c -> c instanceof JLabel l && l.getText().equals("UI Smoke Team")),
          "New team not rendered");
    });
  }

  @Test @Order(10)
  @DisplayName("UI-10 Judging studio lists only the current judge's assignments")
  void ui10JudgingStudioListsOnlyCurrentJudgesAssignments() throws Exception {
    onScreen(() -> {
      button("Sign out").doClick();
      login("judge3");
      button("Judging studio").doClick();
      assertTrue(cards() == 2, "Judge 3 should see robotics and the league only");
      openCompetition("robotics");
      JTabbedPane tabs = find(app, JTabbedPane.class, t -> true);
      tabs.setSelectedIndex(tabs.indexOfTab("Bracket"));
      assertTrue(hasButton("Record winner"), "Active bracket judging action missing");
    });
  }

  @Test @Order(11)
  @DisplayName("UI-11 Match-winner dialog persists the selected team")
  void ui11MatchWinnerDialogPersistsSelectedTeam() throws Exception {
    onScreen(() -> {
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
      assertTrue(
          service.matches("robotics").stream().anyMatch(m -> m.winnerId() != null),
          "Winner was not recorded");
    });
  }

  @Test @Order(12)
  @DisplayName("UI-12 Administrator opens the account directory")
  void ui12AdministratorOpensAccountDirectory() throws Exception {
    onScreen(() -> {
      button("Sign out").doClick();
      login("admin");
      button("People").doClick();
      assertTrue(
          find(app, JTable.class, t -> true).getRowCount() == 16,
          "Account directory incomplete");
    });
  }

  @Test @Order(13)
  @DisplayName("UI-13 Canceling account creation leaves stored users unchanged")
  void ui13CancelingAccountCreationLeavesStoredUsersUnchanged() throws Exception {
    onScreen(() -> {
      int before = service.users().size();
      modal(
          () -> button("+  Add account").doClick(),
          dialog ->
              find(dialog, JButton.class, b -> b.getText().equals("Cancel")).doClick());
      assertTrue(service.users().size() == before, "Cancel changed users");
    });
  }

  @Test @Order(14)
  @DisplayName("UI-14 Competition cards remain within the viewport at minimum window size")
  void ui14CompetitionCardsRemainWithinViewportAtMinimum() throws Exception {
    onScreen(() -> {
      app.setSize(1280, 800);
      button("Competitions").doClick();
      app.validate();
      JScrollPane scroll =
          find(app, JScrollPane.class, s -> s.getViewport().getView() instanceof JPanel);
      assertTrue(
          scroll.getViewport().getView().getWidth() <= scroll.getViewport().getWidth(),
          "Horizontal layout overflow");
      assertTrue(cards() == 5, "Cards missing at minimum size");
    });
  }

  @Test @Order(15)
  @DisplayName("UI-15 Project scoring dialog calculates a live total and saves the review")
  void ui15ProjectScoringDialogCalculatesLiveTotal() throws Exception {
    onScreen(() -> {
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
            assertTrue(
                find(dialog, JLabel.class, l -> "evaluation-total".equals(l.getName()))
                    .getText()
                    .equals("81.50 / 100"),
                "Incorrect live weighted total");
            find(dialog, JTextArea.class, a -> a.isEditable())
                .setText(
                    "Clear concept, strong execution, and a well-structured presentation.");
            find(dialog, JButton.class, b -> b.getText().equals("Save")).doClick();
          });
      assertTrue(service.evaluations("hackathon").size() == 1, "Review was not saved");
    });
  }

  @Test @Order(16)
  @DisplayName("UI-16 User-supplied markup remains literal in names and table cells")
  void ui16UserSuppliedMarkupRemainsLiteralInNames() throws Exception {
    onScreen(() -> {
      String literal = "<html><b>Literal name</b></html>";
      button("Sign out").doClick();
      login("admin");
      service.createUser(literal, "literal@campus.test", Model.Role.STUDENT, "Campus@2026");
      button("People").doClick();
      JTable table = find(app, JTable.class, t -> true);
      int row = 0;
      while (row < table.getRowCount() && !literal.equals(table.getValueAt(row, 0))) row++;
      assertTrue(row < table.getRowCount(), "Literal account missing from directory");
      JLabel cell = (JLabel) table.prepareRenderer(table.getCellRenderer(row, 0), row, 0);
      assertTrue(literal.equals(cell.getText()), "Account name was changed");
      assertTrue(cell.getClientProperty("html") == null, "Table interpreted user HTML");
      assertTrue(
          cell.getToolTipText().contains("&lt;html&gt;"),
          "Tooltip failed to escape markup");
      button("Sign out").doClick();
      login("student1");
      service.createTeam(literal);
      button("My teams").doClick();
      JLabel name = find(app, JLabel.class, l -> literal.equals(l.getText()));
      assertTrue(name.getClientProperty("html") == null, "Team label interpreted user HTML");
    });
  }

  @Test @Order(17)
  @DisplayName("UI-17 Arena branding appears in window login and sidebar")
  void ui17ArenaBrandingAppearsInWindowLogin() throws Exception {
    onScreen(() -> {
      assertTrue(app.getTitle().startsWith("Arena"), "Old window title");
      button("Sign out").doClick();
      assertTrue(children(app).stream().anyMatch(c -> c instanceof JLabel l && l.getText().equals("WELCOME TO ARENA")), "Login branding missing");
      login("organizer1");
      assertTrue(children(app).stream().anyMatch(c -> c instanceof JLabel l && l.getText().equals("Arena")), "Sidebar branding missing");
    });
  }

  @Test @Order(18)
  @DisplayName("UI-18 Creation form filters compatible formats and reveals quiz settings")
  void ui18CreationFormFiltersCompatibleFormatsAndReveals() throws Exception {
    onScreen(() -> {
      button("Competitions").doClick();
      int before = service.competitions().size();
      modal(() -> button("+  Create competition").doClick(), dialog -> {
        JComboBox types = find(dialog, JComboBox.class, c -> "competition-type".equals(c.getName()));
        JComboBox formats = find(dialog, JComboBox.class, c -> "tournament-format".equals(c.getName()));
        JSpinner quiz = find(dialog, JSpinner.class, s -> "quiz-maximum".equals(s.getName()));
        assertTrue(formats.getItemCount() == 1 && !quiz.isVisible(), "Project exposed irrelevant controls");
        types.setSelectedItem(Model.CompetitionType.QUIZ);
        assertTrue(formats.getItemCount() == 3 && quiz.isVisible(), "Quiz controls missing");
        formats.setSelectedItem(Model.TournamentFormat.ROUND_ROBIN);
        String explanation = find(dialog, JTextArea.class, a -> "competition-rules-explanation".equals(a.getName())).getText();
        assertTrue(explanation.contains("Win 3") && explanation.contains("points"), "League explanation missing");
        types.setSelectedItem(Model.CompetitionType.MATCH);
        assertTrue(formats.getItemCount() == 2 && !quiz.isVisible(), "General-match controls incorrect");
        find(dialog, JButton.class, b -> b.getText().equals("Cancel")).doClick();
      });
      assertTrue(service.competitions().size() == before, "Cancelled draft saved");
    });
  }

  @Test @Order(19)
  @DisplayName("UI-19 Creation form saves a quiz league with selected settings")
  void ui19CreationFormSavesQuizLeagueWithSelected() throws Exception {
    onScreen(() -> {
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
      assertTrue(c.type() == Model.CompetitionType.QUIZ && c.tournamentFormat() == Model.TournamentFormat.ROUND_ROBIN && c.quizMaxPoints() == 30, "Incorrect saved settings");
    });
  }

  @Test @Order(20)
  @DisplayName("UI-20 Quiz scoring presents one points control and saves without submissions")
  void ui20QuizScoringPresentsOnePointsControl() throws Exception {
    onScreen(() -> {
      button("Sign out").doClick(); login("judge2"); button("Judging studio").doClick(); openCompetition("quiz");
      JTabbedPane tabs = find(app, JTabbedPane.class, t -> true);
      assertTrue(tabs.indexOfTab("Submissions") == -1, "Quiz exposed submissions");
      modal(() -> button("Record quiz points").doClick(), dialog -> {
        assertTrue(children(dialog).stream().filter(JSpinner.class::isInstance).count() == 1, "Irrelevant scoring fields visible");
        find(dialog, JSpinner.class, s -> true).setValue(18);
        find(dialog, JTextArea.class, a -> a.isEditable()).setText("18 correct answers verified by the judge.");
        assertTrue(find(dialog, JLabel.class, l -> "evaluation-total".equals(l.getName())).getText().equals("18 / 20 points"), "Points preview incorrect");
        find(dialog, JButton.class, b -> b.getText().equals("Save")).doClick();
      });
      assertTrue(service.evaluations("quiz").get(0).a() == 18, "Quiz result missing");
    });
  }

  @Test @Order(21)
  @DisplayName("UI-21 League fixture dialog saves a draw and refreshes the results")
  void ui21LeagueFixtureDialogSavesDrawAndRefreshes() throws Exception {
    onScreen(() -> {
      button("Sign out").doClick(); login("judge3"); button("Judging studio").doClick(); openCompetition("league");
      JTabbedPane tabs = find(app, JTabbedPane.class, t -> true); tabs.setSelectedIndex(tabs.indexOfTab("Fixtures"));
      JTable fixtures = find((Container) tabs.getSelectedComponent(), JTable.class, t -> true);
      assertTrue(fixtures.getRowCount() == 3, "Missing odd-team fixtures"); fixtures.setRowSelectionInterval(0, 0);
      modal(() -> button("Record selected match score").doClick(), dialog -> {
        find(dialog, JSpinner.class, s -> "match-left-score".equals(s.getName())).setValue(2);
        find(dialog, JSpinner.class, s -> "match-right-score".equals(s.getName())).setValue(2);
        find(dialog, JButton.class, b -> b.getText().equals("Save")).doClick();
      });
      assertTrue(service.matches("league").stream().anyMatch(Model.Match::drawn), "Draw not saved");
      JTabbedPane refreshed = find(app, JTabbedPane.class, t -> true);
      assertTrue(refreshed.getTitleAt(refreshed.getSelectedIndex()).equals("Fixtures"), "Saving a result lost the fixture tab");
      button("Sign out").doClick(); login("organizer1"); button("Competitions").doClick(); openCompetition("league");
      tabs = find(app, JTabbedPane.class, t -> true); tabs.setSelectedIndex(tabs.indexOfTab("Results preview"));
      JTable table = find((Container) tabs.getSelectedComponent(), JTable.class, t -> true);
      assertTrue(table.getColumnCount() == 10 && table.getRowCount() == 3, "Full league table missing");
    });
  }

  @Test @Order(22)
  @DisplayName("UI-22 Workspace remains within the viewport at 1100 by 720")
  void ui22WorkspaceRemainsWithinViewportAt1100() throws Exception {
    onScreen(() -> {
      app.setSize(1100, 720); button("Competitions").doClick(); app.validate();
      JScrollPane scroll = find(app, JScrollPane.class, s -> s.getViewport().getView() instanceof JPanel);
      assertTrue(scroll.getViewport().getView().getWidth() <= scroll.getViewport().getWidth(), "Workspace wider than viewport");
      assertTrue(cards() == 6, "Seeded competitions or new quiz league missing");
    });
  }

  @Test @Order(23)
  @DisplayName("UI-23 A team that missed the deadline is not offered for scoring and is listed last")
  void ui23TeamThatMissedDeadlineIsNotOffered() throws Exception {
    onScreen(() -> {
      String cid = startedProject("UI Missed Deadline");
      as("student1"); service.submit(cid, "alpha", "Project", "A complete project.", "https://example.com");
      timeTravel = timeTravel.plusDays(2);
      as("organizer1"); service.advance(cid);
      visit("judge1", cid);
      modal(() -> button("Evaluate a submission").doClick(), dialog -> {
        assertTrue(find(dialog, JComboBox.class, c -> true).getItemCount() == 1, "Team without a submission offered");
        find(dialog, JTextArea.class, a -> a.isEditable()).setText("Reviewed.");
        find(dialog, JButton.class, b -> b.getText().equals("Save")).doClick();
      });
      as("organizer1"); service.advance(cid);
      visit("student3", cid);
      JTable board = tableIn("Leaderboard");
      assertTrue(board.getRowCount() == 2 && board.getValueAt(1, 1).equals("Code Warriors"), "Missing team not last");
      assertTrue(board.getValueAt(1, 0).equals("—") && board.getValueAt(1, 2).equals("—")
          && board.getValueAt(1, 3).equals("No submission"), "Missing team shown with a rank or score");
    });
  }

  @Test @Order(24)
  @DisplayName("UI-24 The organizer extends a passed deadline from the competition page")
  void ui24OrganizerExtendsPassedDeadlineFromCompetitionPage() throws Exception {
    onScreen(() -> {
      String cid = startedProject("UI Extended Deadline");
      timeTravel = timeTravel.plusDays(2);
      LocalDateTime later = LocalDateTime.now(CLOCK).plusDays(3).withSecond(0).withNano(0);
      visit("organizer1", cid);
      modal(() -> button("Extend deadline").doClick(), dialog -> {
        find(dialog, JSpinner.class, s -> "new-deadline".equals(s.getName()))
            .setValue(java.util.Date.from(later.atZone(ZoneId.systemDefault()).toInstant()));
        find(dialog, JButton.class, b -> b.getText().equals("Save")).doClick();
      });
      assertTrue(service.competition(cid).deadline().equals(later), "Deadline is " + service.competition(cid).deadline());
      visit("student1", cid); assertTrue(!hasButton("Extend deadline"), "Student can extend the deadline");
    });
  }

  @Test @Order(25)
  @DisplayName("UI-25 Cancelling asks first and then shows the event as cancelled without results")
  void ui25CancellingAsksFirstAndThenShowsEvent() throws Exception {
    onScreen(() -> {
      String cid = startedProject("UI Cancelled Event");
      visit("organizer1", cid);
      modal(() -> button("Cancel competition").doClick(), dialog ->
          find(dialog, JButton.class, b -> b.getText().equals(UIManager.getString("OptionPane.noButtonText"))).doClick());
      assertTrue(service.competition(cid).phase() == Model.Phase.ACTIVE, "Answering No cancelled the event");
      assertTrue(children(app).stream().noneMatch(c -> c instanceof JLabel l && l.getText().equals("Cancelled")), "Running event shows a cancelled step");
      modal(() -> button("Cancel competition").doClick(), dialog ->
          find(dialog, JButton.class, b -> b.getText().equals(UIManager.getString("OptionPane.yesButtonText"))).doClick());
      assertTrue(service.competition(cid).phase() == Model.Phase.CANCELLED, "Answering Yes did not cancel the event");
      assertTrue(children(app).stream().anyMatch(c -> c instanceof JLabel l && l.getText().equals("Cancelled")), "Cancelled label missing");
      assertTrue(!hasButton("Cancel competition") && !hasButton("Extend deadline") && !hasButton("Begin judging  →"), "Cancelled event still offers actions");
      JTabbedPane tabs = find(app, JTabbedPane.class, t -> true);
      assertTrue(tabs.indexOfTab("Results preview") == -1, "Cancelled event previews results");
      button("Results").doClick();
      assertTrue(children(app).stream().noneMatch(c -> c instanceof JLabel l && l.getText().equals("UI Cancelled Event")), "Cancelled event on the results page");
    });
  }

  @Test @Order(26)
  @DisplayName("UI-26 An archived event keeps showing the team size it was played with")
  void ui26ArchivedEventKeepsShowingTeamSizeIt() throws Exception {
    onScreen(() -> {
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
      assertTrue(teams.getValueAt(0, 0).equals("UI Old Roster") && teams.getValueAt(0, 2).toString().equals("2"),
          "Archived event shows " + teams.getValueAt(0, 2) + " members");
    });
  }

  @Test @Order(27)
  @DisplayName("UI-27 A student asks to join and the captain accepts on the team page")
  void ui27StudentAsksToJoinAndCaptainAccepts() throws Exception {
    onScreen(() -> {
      openPage("student3", "My teams");
      named("join-nova").doClick();
      assertTrue(hasLabel("REQUEST SENT") && !service.team("nova").members().contains("student3"), "Request not shown or joined at once");
      assertTrue(!hasButton("Accept"), "Student can accept the own request");
      openPage("student9", "My teams");
      assertTrue(hasLabel("Noor Ali wants to join"), "Captain does not see who asks");
      button("Accept").doClick();
      assertTrue(service.team("nova").members().contains("student3") && !hasButton("Accept"), "Request not accepted");
    });
  }

  @Test @Order(28)
  @DisplayName("UI-28 A captain deletes one team and hands over another on the team page")
  void ui28CaptainDeletesOneTeamAndHandsOver() throws Exception {
    onScreen(() -> {
      openPage("student10", "My teams");
      modal(() -> button("Delete team").doClick(), dialog -> answer(dialog, "no"));
      assertTrue(hasLabel("UI Old Roster"), "Answering No deleted the team");
      modal(() -> button("Delete team").doClick(), dialog -> answer(dialog, "yes"));
      assertTrue(!hasLabel("UI Old Roster"), "Deleted team still listed");
      visit("organizer1", service.competitions().stream().filter(c -> c.title().equals("UI Archived Quiz")).findFirst().orElseThrow().id());
      assertTrue(tableIn("Teams").getValueAt(0, 0).equals("UI Old Roster"), "Archived event lost the deleted team");
      openPage("student9", "My teams");
      modal(() -> button("Change captain").doClick(), dialog -> answer(dialog, "ok"));
      assertTrue(service.team("nova").captainId().equals("student10") && !hasButton("Change captain"), "Captaincy not transferred");
    });
  }

  @Test @Order(29)
  @DisplayName("UI-29 A completely tied league names all joint champions")
  void ui29CompletelyTiedLeagueNamesAllJointChampions() throws Exception {
    onScreen(() -> {
      as("organizer1");
      String cid = service.createCompetition("UI Tied League", "Prepared for a UI test.", Model.CompetitionType.MATCH,
          Model.TournamentFormat.ROUND_ROBIN, 8, 4, LocalDateTime.now(CLOCK).plusDays(1), java.util.Set.of("judge1"), 0).id();
      service.advance(cid);
      as("student1"); service.register(cid, "alpha"); as("student3"); service.register(cid, "warriors");
      as("organizer1"); service.advance(cid);
      as("judge1"); service.recordMatchScore(service.matches(cid).get(0).id(), 1, 1);
      visit("organizer1", cid); tableIn("Results preview");
      assertTrue(hasLabel("Joint champions: Code Warriors, Team Alpha"), "Joint champions not named");
    });
  }

  @Test @Order(30)
  @DisplayName("UI-30 An empty Arena asks for the first administrator and never shows a demo password")
  void ui30EmptyArenaAsksForFirstAdministrator() throws Exception {
    onScreen(() -> {
      button("Sign out").doClick(); assertTrue(hasText("Campus@2026"), "Demo hint missing for demo data");
      ArenaApp demoApp = app; ArenaService demoService = service;
      try (Repository empty = new Repository(Files.createTempDirectory(root, "ui-setup-").resolve("arena.bin"))) {
        service = new ArenaService(empty, false, CLOCK); app = new ArenaApp(service); app.setVisible(true);
        assertTrue(!hasButton("Sign in  →") && !hasText("Campus@2026"), "Sign-in shown before setup");
        input("setup-name").setText("Real Admin"); input("setup-email").setText("real@campus.test");
        input("setup-password").setText("Campus@2026");
        button("Create administrator  →").doClick();
        assertTrue(hasButton("People") && service.users().size() == 1, "Administrator not signed in after setup");
        button("Sign out").doClick();
        assertTrue(hasButton("Sign in  →") && !hasText("Campus@2026"), "Demo password shown for real data");
        app.dispose();
      } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e);
      } finally { app = demoApp; service = demoService; }
      login("organizer1");
    });
  }

  @Test @Order(31)
  @DisplayName("UI-31 A temporary password from the administrator leads to choosing a new one")
  void ui31TemporaryPasswordFromAdministratorLeadsToChoosing() throws Exception {
    onScreen(() -> {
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
      assertTrue(!hasButton("Overview"), "Workspace opened with a temporary password");
      input("new-password").setText("My-own-password"); button("Save and continue  →").doClick();
      assertTrue(hasButton("Overview") && service.currentUser().id().equals("student8"), "Not signed in with the new password");
      button("Sign out").doClick(); login("organizer1");
    });
  }

  @Test @Order(32)
  @DisplayName("UI-32 The greeting follows the local time")
  void ui32GreetingFollowsLocalTime() throws Exception {
    onScreen(() -> {
      String[] expected = {"Good evening", "Good morning", "Good afternoon", "Good evening"};
      int[] hours = {2, 8, 14, 20};
      for (int i = 0; i < hours.length; i++) {
        LocalDateTime now = LocalDateTime.now(CLOCK);
        timeTravel = timeTravel.plus(Duration.between(now, now.toLocalDate().plusDays(1).atTime(hours[i], 0)));
        button("Overview").doClick();
        String heading = find(app, JLabel.class, l -> "page-heading".equals(l.getName())).getText();
        assertTrue(heading.startsWith(expected[i]), "At " + hours[i] + ":00 the page says " + heading);
      }
    });
  }

  @Test @Order(33)
  @DisplayName("UI-33 The overview does not claim that every competition is from this term")
  void ui33OverviewDoesNotClaimThatEveryCompetition() throws Exception {
    onScreen(() -> {
      button("Overview").doClick();
      assertTrue(hasLabel("All competitions") && !hasLabel("this term"), "Label does not match the number");
    });
  }

  @Test @Order(34)
  @DisplayName("UI-34 The deadline of a new competition is chosen with a date and time control")
  void ui34DeadlineOfNewCompetitionIsChosen() throws Exception {
    onScreen(() -> {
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
      assertTrue(service.competitions().stream().anyMatch(c -> c.title().equals("UI Date Control") && c.deadline().equals(deadline)), "Deadline not saved");
    });
  }

  @Test @Order(35)
  @DisplayName("UI-35 The first launch shows a loading window while the demo accounts are prepared")
  void ui35FirstLaunchShowsLoadingWindowWhileDemo() throws Exception {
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
    onScreen(() -> {
      assertTrue(second != null, "Arena did not open within twenty seconds");
      second.dispose();
      assertTrue(loadingFirst, "No window while loading");
      for (Window window : Window.getWindows())
        assertTrue(!"arena-loading".equals(window.getName()) || !window.isVisible(), "Loading window stayed open");
    });
  }

  @Test @Order(36)
  @DisplayName("UI-36 The overview opens at the top with the greeting visible")
  void ui36OverviewOpensAtTopWithGreetingVisible() throws Exception {
    // Swing scrolls after the event that opened the page, so signing in is a separate event.
    SwingUtilities.invokeAndWait(() -> { button("Sign out").doClick(); login("organizer1"); });
    onScreen(() -> {
      JScrollPane scroll = find(app, JScrollPane.class, s -> s.getViewport().getView() instanceof JPanel);
      assertTrue(scroll.getVerticalScrollBar().getValue() == 0, "Overview opens scrolled to " + scroll.getVerticalScrollBar().getValue());
    });
  }

  @Test @Order(37)
  @DisplayName("UI-37 Reviews name each score instead of showing A / B / C")
  void ui37ReviewsNameEachScoreInsteadOfShowing() throws Exception {
    onScreen(() -> {
      visit("organizer1", "programming");
      JTable reviews = tableIn("Reviews");
      assertTrue(reviews.getColumnName(2).equals("Scores"), "Unclear column " + reviews.getColumnName(2));
      assertTrue(reviews.getValueAt(0, 2).equals("8 solved · 180 min · 2 wrong"), "Unclear scores: " + reviews.getValueAt(0, 2));
    });
  }
}
