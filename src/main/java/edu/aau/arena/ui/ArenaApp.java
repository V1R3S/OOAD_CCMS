package edu.aau.arena.ui;

import static edu.aau.ccms.Model.*;
import static edu.aau.arena.ui.ArenaTheme.*;
import static edu.aau.arena.ui.UiComponents.*;

import edu.aau.arena.model.UserSummary;
import edu.aau.arena.rules.CompetitionRules;
import edu.aau.arena.service.ArenaService;
import java.awt.*;
import java.awt.event.*;
import java.nio.file.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.function.*;
import javax.swing.*;
import javax.swing.border.*;
import javax.swing.table.*;

/** Swing boundary layer. Business rules remain in ArenaService. */
public final class ArenaApp extends JFrame {
  private final ArenaService service;
  final AppDialogs dialogs;
  private final CompetitionViews views;
  private final WelcomePages welcome;
  private JPanel body, shell;
  private JTabbedPane competitionTabs;
  private String currentCompetitionId;
  private String activePage = "Overview";
  private final Map<String, JButton> navigation = new LinkedHashMap<>();
  static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd MMM yyyy · HH:mm");

  public ArenaApp(ArenaService service) {
    super("Arena · Competition Management");
    this.service = service;
    this.dialogs = new AppDialogs(this, service);
    this.views = new CompetitionViews(this, service);
    this.welcome = new WelcomePages(this, service);
    setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
    setMinimumSize(new Dimension(1100, 720));
    Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
    setSize(Math.min(1440, screen.width), Math.min(1000, screen.height));
    setLocationRelativeTo(null);
    theme();
    if (service.needsFirstAdministrator()) welcome.showSetup();
    else welcome.showLogin();
  }

  private static void theme() {
    Font font = new Font("Segoe UI", Font.PLAIN, 14);
    for (Object key : Collections.list(UIManager.getDefaults().keys()))
      if (UIManager.get(key) instanceof javax.swing.plaf.FontUIResource) UIManager.put(key, font);
    UIManager.put("Panel.background", PAPER);
    UIManager.put("OptionPane.background", PAPER);
    UIManager.put("TabbedPane.selected", WHITE);
    UIManager.put("TextField.caretForeground", INK);
    UIManager.put("ComboBox.background", WHITE);
  }

  JButton button(String text, Runnable action, boolean primary) {
    JButton button = actionButton(text, primary);
    button.addActionListener(event -> attempt(action));
    return button;
  }

  private void attempt(Runnable action) {
    try {
      action.run();
    } catch (Exception e) {
      JOptionPane.showMessageDialog(
          this, e.getMessage(), "Please check", JOptionPane.WARNING_MESSAGE);
    }
  }

  void showShell() {
    getRootPane().setDefaultButton(null);
    navigation.clear();
    shell = panel(new BorderLayout(), PAPER);
    JPanel sidebar = stack(WHITE);
    sidebar.setPreferredSize(new Dimension(244, 800));
    sidebar.setBorder(
        new CompoundBorder(new MatteBorder(0, 0, 0, 1, LINE), new EmptyBorder(30, 22, 24, 22)));
    JPanel brand = panel(new FlowLayout(FlowLayout.LEFT, 10, 0), WHITE);
    brand.setMaximumSize(new Dimension(210, 55));
    JLabel mark = label(" A· ", 30, WHITE, true);
    mark.setOpaque(true);
    mark.setBackground(ACCENT);
    brand.add(mark);
    JPanel brandWords = stack(WHITE);
    UiComponents.add(brandWords, label("Arena", 25, INK, true));
    UiComponents.add(brandWords, label("Competition management", 10, MUTED, false));
    brand.add(brandWords);
    UiComponents.add(sidebar, brand);
    gap(sidebar, 38);
    UiComponents.add(sidebar, label("WORKSPACE", 10, MUTED, true));
    gap(sidebar, 16);
    Role role = service.currentUser().role();
    for (String page :
        List.of(
            "Overview",
            "Competitions",
            "My teams",
            "Judging studio",
            "Results",
            "People",
            "Activity")) {
      if (page.equals("Judging studio") && role != Role.JUDGE) continue;
      if (page.equals("People") && role != Role.ADMIN) continue;
      if (page.equals("Activity") && role != Role.ADMIN && role != Role.ORGANIZER) continue;
      JButton link = button(page, () -> showPage(page), false);
      link.setHorizontalAlignment(SwingConstants.LEFT);
      link.setMaximumSize(new Dimension(200, 44));
      navigation.put(page, link);
      UiComponents.add(sidebar, link);
      gap(sidebar, 7);
    }
    sidebar.add(Box.createVerticalGlue());
    UiComponents.add(sidebar, universityLogo());
    gap(sidebar, 15);
    UiComponents.add(sidebar, label("Built for campus.", 12, MUTED, false));
    UiComponents.add(sidebar, label("Made for possibility.", 12, MUTED, false));
    gap(sidebar, 18);
    UiComponents.add(sidebar, button("Change password", dialogs::passwordDialog, false));
    gap(sidebar, 8);
    UiComponents.add(
        sidebar,
        button(
            "Sign out",
            () -> {
              service.logout();
              welcome.showLogin();
            },
            false));

    JPanel workspace = panel(new BorderLayout(), PAPER);
    JPanel topbar = panel(new BorderLayout(), WHITE);
    topbar.setBorder(
        new CompoundBorder(new MatteBorder(0, 0, 1, 0, LINE), new EmptyBorder(22, 36, 22, 36)));
    topbar.add(
        label("●  Arena workspace  /  Al Ain University", 12, MUTED, false), BorderLayout.WEST);
    topbar.add(
        label(service.currentUser().name() + "   ·   " + title(role), 12, INK, true),
        BorderLayout.EAST);
    body = panel(new BorderLayout(), PAPER);
    workspace.add(topbar, BorderLayout.NORTH);
    workspace.add(body, BorderLayout.CENTER);
    shell.add(sidebar, BorderLayout.WEST);
    shell.add(workspace, BorderLayout.CENTER);
    setContentPane(shell);
    showPage("Overview");
  }

  void showPage(String page) {
    currentCompetitionId = null;
    competitionTabs = null;
    activePage = page;
    navigation.forEach(
        (name, button) -> {
          button.setBackground(name.equals(page) ? new Color(245, 233, 235) : WHITE);
          button.setForeground(name.equals(page) ? ACCENT : MUTED);
        });
    switch (page) {
      case "Overview" -> overview();
      case "Competitions" -> competitionList();
      case "My teams" -> new TeamsPage(this, service).show();
      case "Judging studio" -> judgingPage();
      case "Results" -> resultsPage();
      case "People" -> peoplePage();
      case "Activity" -> activityPage();
      default -> throw new IllegalArgumentException("Unknown page");
    }
  }

  JPanel page(String eyebrow, String heading, String subtitle) {
    body.removeAll();
    JPanel content = new WorkspacePanel();
    content.setBorder(new EmptyBorder(32, 36, 32, 36));
    JPanel topline = panel(new BorderLayout(), PAPER);
    topline.setMaximumSize(new Dimension(Integer.MAX_VALUE, 22));
    topline.add(label(eyebrow.toUpperCase(Locale.ROOT), 11, ACCENT, true), BorderLayout.WEST);
    topline.add(
        label(LocalDate.now().format(DateTimeFormatter.ofPattern("dd MMM yyyy")), 11, MUTED, false),
        BorderLayout.EAST);
    UiComponents.add(content, topline);
    gap(content, 13);
    JLabel title = heading(heading, 36);
    title.setName("page-heading");
    title.setToolTipText("<html>" + escape(heading) + "</html>");
    title.setMaximumSize(new Dimension(Integer.MAX_VALUE, 56));
    UiComponents.add(content, title);
    gap(content, 10);
    UiComponents.add(content, wrappedLabel(subtitle, 13, MUTED, false));
    gap(content, 26);
    JScrollPane scroll = new JScrollPane(content);
    scroll.setBorder(null);
    scroll.getVerticalScrollBar().setUnitIncrement(20);
    body.add(scroll);
    body.revalidate();
    body.repaint();
    return content;
  }

  void refresh() {
    body.revalidate();
    body.repaint();
  }

  private static String greeting(int hour) {
    if (hour >= 5 && hour < 12) return "Good morning";
    return hour >= 12 && hour < 18 ? "Good afternoon" : "Good evening";
  }

  private void overview() {
    JPanel page =
        page(
            "Your campus, in motion",
            greeting(service.now().getHour()) + ", " + service.currentUser().name().split(" ")[0] + ".",
            "A place to challenge yourself. A community to do it with.");
    JPanel hero = rounded(HERO, 26);
    hero.setLayout(new BorderLayout(20, 0));
    hero.setBorder(new EmptyBorder(25, 30, 25, 30));
    JPanel words = stack(HERO);
    UiComponents.add(words, label("THE NEXT GREAT IDEA STARTS HERE", 11, GREEN, true));
    gap(words, 13);
    UiComponents.add(words, heading("Bring your ideas.", 32));
    UiComponents.add(words, heading("Find your moment.", 32));
    gap(words, 13);
    UiComponents.add(
        words, label("From your first prototype to the final round,", 12, MUTED, false));
    UiComponents.add(words, label("there’s a challenge with your name on it.", 12, MUTED, false));
    gap(words, 17);
    JButton explore = button("Explore competitions  →", () -> showPage("Competitions"), true);
    explore.setBackground(GREEN);
    UiComponents.add(words, explore);
    hero.add(words, BorderLayout.CENTER);
    hero.add(heroArtwork(), BorderLayout.EAST);
    hero.setMaximumSize(new Dimension(Integer.MAX_VALUE, 292));
    UiComponents.add(page, hero);
    gap(page, 22);

    JPanel metrics = panel(new GridLayout(1, 3, 17, 0), PAPER);
    metrics.add(
        metric(
            "All competitions",
            String.format("%02d", service.competitions().size()),
            "Find your way to compete"));
    metrics.add(
        metric(
            "Open for registration",
            String.format(
                "%02d",
                service.competitions().stream()
                    .filter(c -> c.phase() == Phase.REGISTRATION)
                    .count()),
            "Your next challenge awaits"));
    metrics.add(
        metric(
            "Campus teams", String.format("%02d", service.teams().size()), "Ready to collaborate"));
    metrics.setMaximumSize(new Dimension(Integer.MAX_VALUE, 122));
    UiComponents.add(page, metrics);
    gap(page, 26);
    UiComponents.add(page, label("Find your next challenge", 20, INK, true));
    gap(page, 16);
    UiComponents.add(
        page, views.competitionCards(service.competitions().stream().limit(3).toList()));
    gap(page, 22);
    UiComponents.add(
        page, label("Changes are saved automatically on this computer.", 11, MUTED, false));
    refresh();
  }

  private JPanel metric(String heading, String number, String footer) {
    JPanel panel = card();
    panel.setBorder(new EmptyBorder(17, 22, 17, 22));
    UiComponents.add(panel, label(heading, 11, MUTED, false));
    gap(panel, 7);
    UiComponents.add(panel, label(number, 29, INK, false));
    gap(panel, 5);
    UiComponents.add(panel, label(footer, 11, MUTED, false));
    return panel;
  }

  private void competitionList() {
    JPanel page =
        page(
            "Find your challenge",
            "Something for every ambition.",
            "Explore the formats. Bring a team. Make your mark.");
    JPanel toolbar = panel(new BorderLayout(12, 0), PAPER);
    JTextField query = field("");
    query.setName("competition-search");
    query.getAccessibleContext().setAccessibleName("Search competitions");
    query.setToolTipText("Search titles and descriptions");
    JComboBox<String> filter =
        new JComboBox<>(
            new String[] {
              "All formats", "Score-based ranking", "Single-elimination / knockout", "Round-robin / league"
            });
    filter.setName("competition-format-filter");
    filter.getAccessibleContext().setAccessibleName("Filter competition format");
    toolbar.add(query, BorderLayout.CENTER);
    toolbar.add(filter, BorderLayout.EAST);
    toolbar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
    UiComponents.add(page, toolbar);
    gap(page, 18);
    if (service.currentUser().role() == Role.ORGANIZER
        || service.currentUser().role() == Role.ADMIN) {
      UiComponents.add(
          page, button("+  Create competition", () -> dialogs.competitionDialog(null), true));
      gap(page, 20);
    }
    JPanel list = stack(PAPER);
    UiComponents.add(page, list);
    Runnable render =
        () -> {
          list.removeAll();
          String search = query.getText().strip().toLowerCase(Locale.ROOT);
          List<Competition> found =
              service.competitions().stream()
                  .filter(
                      c ->
                          (c.title() + " " + c.description())
                              .toLowerCase(Locale.ROOT)
                              .contains(search))
                  .filter(
                      c ->
                          filter.getSelectedIndex() == 0
                              || c.tournamentFormat().ordinal() == filter.getSelectedIndex() - 1)
                  .toList();
          UiComponents.add(list, views.competitionCards(found));
          refresh();
        };
    query
        .getDocument()
        .addDocumentListener(
            new javax.swing.event.DocumentListener() {
              public void insertUpdate(javax.swing.event.DocumentEvent event) {
                render.run();
              }

              public void removeUpdate(javax.swing.event.DocumentEvent event) {
                render.run();
              }

              public void changedUpdate(javax.swing.event.DocumentEvent event) {
                render.run();
              }
            });
    filter.addActionListener(event -> render.run());
    render.run();
  }

  private void judgingPage() {
    JPanel page =
        page(
            "Fair play, clear decisions",
            "Judging studio",
            "Review your assigned competitions. Apply the right rules to each decision.");
    List<Competition> assigned =
        service.competitions().stream()
            .filter(c -> c.judgeIds().contains(service.currentUser().id()))
            .toList();
    if (assigned.isEmpty())
      UiComponents.add(page, empty("No competitions are assigned to you yet."));
    else UiComponents.add(page, views.competitionCards(assigned));
    gap(page, 22);
    UiComponents.add(
        page,
        wrappedLabel(
            "Projects: weighted rubric · Programming: solved + penalties · Quiz: points · Matches: knockout or league",
            12,
            MUTED,
            false));
    refresh();
  }

  void showCompetition(String cid) {
    String selectedTab = Objects.equals(cid, currentCompetitionId) && competitionTabs != null
        ? competitionTabs.getTitleAt(competitionTabs.getSelectedIndex()) : null;
    currentCompetitionId = cid;
    navigation.forEach(
        (name, b) -> {
          b.setBackground(name.equals("Competitions") ? new Color(245, 233, 235) : WHITE);
          b.setForeground(name.equals("Competitions") ? ACCENT : MUTED);
        });
    Competition c = service.competition(cid);
    JPanel p =
        page(
            c.type() + " · " + c.tournamentFormat(),
            c.title(),
            title(c.phase()) + "   ·   Organized by " + service.userName(c.organizerId()));
    JPanel back = panel(new FlowLayout(FlowLayout.LEFT, 0, 0), PAPER);
    back.setMaximumSize(new Dimension(Integer.MAX_VALUE, 45));
    back.add(button("←  All competitions", () -> showPage("Competitions"), false));
    UiComponents.add(p, back);
    gap(p, 18);
    JPanel summary = card();
    JTextArea desc = paragraph(c.description(), WHITE);
    desc.setMaximumSize(new Dimension(Integer.MAX_VALUE, 62));
    UiComponents.add(summary, desc);
    gap(summary, 14);
    UiComponents.add(
        summary,
        wrappedLabel(
            service.registrations(cid).size()
                + " / "
                + c.capacity()
                + " teams     ·     Up to "
                + c.teamSize()
                + " members     ·     Deadline: "
                + c.deadline().format(DATE),
            13,
            INK,
            true));
    gap(summary, 12);
    JTextArea rules = paragraph(ArenaService.rulesExplanation(c), WHITE);
    rules.setPreferredSize(new Dimension(680, 95));
    rules.setMaximumSize(new Dimension(Integer.MAX_VALUE, 115));
    UiComponents.add(summary, rules);
    gap(summary, 16);
    boolean cancelled = c.phase() == Phase.CANCELLED;
    JPanel stages = panel(new GridLayout(1, 0, 5, 0), WHITE);
    for (Phase phase : Phase.values()) {
      if ((phase == Phase.CANCELLED) != cancelled) continue; // The six steps, or only "Cancelled".
      JLabel stage =
          label(title(phase), 12, phase == c.phase() ? WHITE : MUTED, phase == c.phase());
      stage.setOpaque(true);
      stage.setForeground(phase == c.phase() ? ACCENT : MUTED);
      stage.setBackground(WHITE);
      stage.setHorizontalAlignment(SwingConstants.CENTER);
      stage.setBorder(
          new CompoundBorder(
              new MatteBorder(3, 0, 0, 0, phase == c.phase() ? ACCENT : LINE),
              new EmptyBorder(9, 3, 9, 3)));
      stages.add(stage);
    }
    stages.setMaximumSize(new Dimension(Integer.MAX_VALUE, 48));
    UiComponents.add(summary, stages);
    summary.setMaximumSize(new Dimension(Integer.MAX_VALUE, 330));
    UiComponents.add(p, summary);
    gap(p, 18);
    JPanel actions = panel(new FlowLayout(FlowLayout.LEFT, 8, 0), PAPER);
    actions.setMaximumSize(new Dimension(Integer.MAX_VALUE, 45));
    if (service.manages(c)) {
      if (c.phase() == Phase.DRAFT)
        actions.add(button("Edit rules & judges", () -> dialogs.competitionDialog(c), false));
      if (!c.phase().finished())
        actions.add(
            button(
                nextAction(c),
                () -> {
                  if (JOptionPane.showConfirmDialog(
                          this,
                          "Move to "
                              + title(c.phase().next())
                              + "? This transition is final.",
                          "Advance competition",
                          JOptionPane.OK_CANCEL_OPTION)
                      == JOptionPane.OK_OPTION) {
                    service.advance(cid);
                    showCompetition(cid);
                  }
                },
                true));
      if (c.phase() == Phase.REGISTRATION
          || (c.phase() == Phase.ACTIVE && ArenaService.requiresSubmission(c)))
        actions.add(button("Extend deadline", () -> dialogs.deadlineDialog(c), false));
      if (c.phase().canCancel())
        actions.add(
            button(
                "Cancel competition",
                () -> {
                  if (JOptionPane.showConfirmDialog(
                          this,
                          "Cancel " + c.title() + "? No results will be published. This cannot be undone.",
                          "Cancel competition",
                          JOptionPane.YES_NO_OPTION,
                          JOptionPane.WARNING_MESSAGE)
                      == JOptionPane.YES_OPTION) {
                    service.cancel(cid);
                    showCompetition(cid);
                  }
                },
                false));
    }
    if (service.currentUser().role() == Role.STUDENT) {
      if (c.phase() == Phase.REGISTRATION) {
        actions.add(button("Register my team", () -> dialogs.registrationDialog(c, false), true));
        actions.add(button("Withdraw team", () -> dialogs.registrationDialog(c, true), false));
      }
      if (c.phase() == Phase.ACTIVE && ArenaService.requiresSubmission(c))
        actions.add(button("Submit / update work", () -> dialogs.submissionDialog(c), true));
    }
    if (service.currentUser().role() == Role.JUDGE
        && c.judgeIds().contains(service.currentUser().id())
        && c.phase() == Phase.JUDGING
        && c.scored())
      actions.add(button(c.type() == CompetitionType.QUIZ ? "Record quiz points" : "Evaluate a submission", () -> dialogs.evaluationDialog(c), true));
    UiComponents.add(p, actions);
    gap(p, 20);
    JTabbedPane tabs = new JTabbedPane();
    styleTabs(tabs);
    competitionTabs = tabs;
    tabs.setPreferredSize(new Dimension(800, c.tournamentFormat() == TournamentFormat.KNOCKOUT ? 500 : 310));
    tabs.addTab(
        "Teams",
        table(
            new String[] {"Team", "Captain", "Members"},
            service.registrations(cid).stream()
                .map(
                    r -> {
                      Team t = service.team(r.teamId());
                      return new Object[] {
                        t.name(), service.userName(r.captainId()), r.members().size()
                      };
                    })
                .toList()));
    if (c.tournamentFormat() == TournamentFormat.KNOCKOUT) tabs.addTab("Bracket", views.bracket(c));
    else if (c.tournamentFormat() == TournamentFormat.ROUND_ROBIN) tabs.addTab("Fixtures", views.fixtures(c));
    else if (service.manages(c)
        || c.judgeIds().contains(service.currentUser().id())
        || service.currentUser().role() == Role.STUDENT) {
      List<Submission> submissions = service.submissions(cid);
      JPanel work = panel(new BorderLayout(0, 8), WHITE);
      JTable grid =
          grid(
              new String[] {"Team", "Project", "Submitted"},
              submissions.stream()
                  .map(
                      s ->
                          new Object[] {
                            service.team(s.teamId()).name(), s.title(), s.submittedAt().format(DATE)
                          })
                  .toList());
      work.add(new JScrollPane(grid));
      work.add(
          button(
              "Read selected submission",
              () -> {
                int row = grid.getSelectedRow();
                if (row < 0) throw new IllegalArgumentException("Select a submission first.");
                Submission s = submissions.get(grid.convertRowIndexToModel(row));
                JTextArea details =
                    paragraph(
                        s.title()
                            + "\n\n"
                            + s.description()
                            + "\n\nProject link (copy to your browser):\n"
                            + s.url(),
                        PAPER);
                details.setPreferredSize(new Dimension(550, 250));
                JOptionPane.showMessageDialog(
                    this,
                    new JScrollPane(details),
                    "Submission · " + service.team(s.teamId()).name(),
                    JOptionPane.PLAIN_MESSAGE);
              },
              false),
          BorderLayout.SOUTH);
      if (ArenaService.requiresSubmission(c)) tabs.addTab("Submissions", work);
      tabs.addTab(
          "Reviews",
          table(
              new String[] {"Team", "Judge", "Scores", "Feedback"},
              service.evaluations(cid).stream()
                  .map(
                      e ->
                          new Object[] {
                            service.team(e.teamId()).name(),
                            service.userName(e.judgeId()),
                            CompetitionRules.forCompetition(c).summary(e),
                            e.feedback()
                          })
                  .toList()));
    }
    if (cancelled)
      tabs.addTab("Leaderboard", empty("This competition was cancelled, so it has no results."));
    else if (c.phase().resultsVisible() || service.manages(c))
      tabs.addTab(
          c.phase().resultsVisible() ? "Leaderboard" : "Results preview",
          views.leaderboard(c));
    else
      tabs.addTab(
          "Leaderboard", empty("Results will appear here after the organizer publishes them."));
    UiComponents.add(p, tabs);
    if (selectedTab != null && tabs.indexOfTab(selectedTab) >= 0) tabs.setSelectedIndex(tabs.indexOfTab(selectedTab));
    refresh();
  }

  void showTab(String title) {
    competitionTabs.setSelectedIndex(competitionTabs.indexOfTab(title));
  }

  private String nextAction(Competition c) {
    return switch (c.phase()) {
      case DRAFT -> "Open registration  →";
      case REGISTRATION -> "Start competition  →";
      case ACTIVE -> c.scored() ? "Begin judging  →" : "Certify completed matches  →";
      case JUDGING -> "Publish results  →";
      case PUBLISHED -> "Archive competition";
      case ARCHIVED -> "Archived";
      case CANCELLED -> "Cancelled";
    };
  }

  private void resultsPage() {
    JPanel p =
        page(
            "The finish line",
            "Celebrate the results.",
            "Official results. Teams with equal results share a place.");
    List<Competition> list =
        service.competitions().stream()
            .filter(c -> c.phase().resultsVisible())
            .toList();
    if (list.isEmpty())
      UiComponents.add(p, empty("No published results yet. Check back after judging."));
    for (Competition c : list) {
      UiComponents.add(p, label(c.title(), 21, INK, true));
      gap(p, 14);
      JPanel board = views.leaderboard(c);
      board.setPreferredSize(new Dimension(800, 240));
      board.setMaximumSize(new Dimension(Integer.MAX_VALUE, 280));
      UiComponents.add(p, board);
      gap(p, 25);
    }
    refresh();
  }

  private void peoplePage() {
    JPanel p =
        page(
            "Administration",
            "The people behind the possibilities.",
            "Create student, judge, organizer, and administrator accounts for this local"
                + " workspace.");
    List<UserSummary> users = service.users();
    JScrollPane directory =
        table(
            new String[] {"Name", "Email", "Role"},
            users.stream()
                .map(u -> new Object[] {u.name(), u.email(), title(u.role())})
                .toList());
    JTable grid = (JTable) directory.getViewport().getView();
    JPanel actions = panel(new FlowLayout(FlowLayout.LEFT, 8, 0), PAPER);
    actions.setMaximumSize(new Dimension(Integer.MAX_VALUE, 45));
    actions.add(button("+  Add account", dialogs::userDialog, true));
    actions.add(
        button(
            "Set temporary password",
            () -> {
              int row = grid.getSelectedRow();
              if (row < 0) throw new IllegalArgumentException("Select an account first.");
              dialogs.temporaryPasswordDialog(users.get(grid.convertRowIndexToModel(row)));
            },
            false));
    UiComponents.add(p, actions);
    gap(p, 20);
    UiComponents.add(p, directory);
    refresh();
  }

  private void activityPage() {
    JPanel p =
        page(
            "Workspace history",
            "Every step, accounted for.",
            "Recent successful changes, saved with the actor and local time.");
    List<Audit> events = new ArrayList<>(service.audit());
    Collections.reverse(events);
    UiComponents.add(
        p,
        table(
            new String[] {"When", "Who", "Action"},
            events.stream()
                .map(a -> new Object[] {a.time().format(DATE), a.actor(), a.action()})
                .toList()));
    refresh();
  }

  public static void main(String[] args) {
    // Keep both the legacy property and existing file usable after the rebrand.
    String fallback = Files.exists(Path.of("data/campus.bin")) ? "data/campus.bin" : "data/arena.bin";
    Path data = Path.of(System.getProperty("arena.data", System.getProperty("ccms.data", fallback))), capture = null;
    boolean demo = false;
    for (int i = 0; i < args.length; i++) {
      if (args[i].equals("--data") && i + 1 < args.length) data = Path.of(args[++i]);
      else if (args[i].equals("--capture") && i + 1 < args.length) capture = Path.of(args[++i]);
      else if (args[i].equals("--demo")) demo = true;
      else {
        System.err.println("Usage: ArenaApp [--demo] [--data path] [--capture directory]");
        System.exit(2);
      }
    }
    Path file = data, screenshots = capture;
    boolean fictional = demo || capture != null; // The screenshots use demo accounts.
    SwingUtilities.invokeLater(() -> Launcher.start(file, fictional, screenshots));
  }
}
