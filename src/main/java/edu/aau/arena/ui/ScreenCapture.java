package edu.aau.arena.ui;

import edu.aau.arena.service.ArenaService;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.*;
import javax.imageio.ImageIO;
import javax.swing.JDialog;

/** Saves pictures of the real Swing screens for the documents. No desktop capture is needed. */
final class ScreenCapture {
  private final ArenaApp app;
  private final ArenaService service;

  ScreenCapture(ArenaApp app, ArenaService service) {
    this.app = app;
    this.service = service;
  }

  void capture(Path directory) throws IOException {
    Files.createDirectories(directory);
    app.setSize(1440, 1150);
    app.setVisible(true);
    saveScreen(directory.resolve("01-sign-in.png"));
    service.login("organizer1@campus.test", "Campus@2026");
    app.showShell();
    saveScreen(directory.resolve("02-overview.png"));
    app.showPage("Competitions");
    saveScreen(directory.resolve("03-competitions.png"));
    app.showCompetition("hackathon");
    saveScreen(directory.resolve("04-competition.png"));
    app.showCompetition("robotics");
    app.showTab("Bracket");
    saveScreen(directory.resolve("05-bracket.png"));
    app.showPage("Results");
    saveScreen(directory.resolve("06-results.png"));
    app.showPage("My teams");
    saveScreen(directory.resolve("07-teams.png"));
    service.logout();
    service.login("judge3@campus.test", "Campus@2026");
    app.showShell();
    app.showPage("Judging studio");
    saveScreen(directory.resolve("08-judging-studio.png"));
    app.showCompetition("league");
    app.showTab("Fixtures");
    saveScreen(directory.resolve("09-league-fixtures.png"));
    captureDialog(() -> app.dialogs.matchScoreDialog(service.competition("league"), service.matches("league").get(0)),
        directory.resolve("10-match-score-dialog.png"));
    service.logout();
    service.login("judge2@campus.test", "Campus@2026");
    app.showShell(); app.showCompetition("quiz");
    captureDialog(() -> app.dialogs.evaluationDialog(service.competition("quiz")), directory.resolve("11-quiz-score-dialog.png"));
    service.logout(); service.login("organizer1@campus.test", "Campus@2026");
    app.showShell(); app.showCompetition("league");
    app.showTab("Results preview");
    saveScreen(directory.resolve("12-league-table.png"));
    captureDialog(() -> app.dialogs.competitionDialog(null), directory.resolve("13-create-competition.png"));
    app.dispose();
  }

  private void captureDialog(Runnable open, Path output) throws IOException {
    final IOException[] failure = {null};
    javax.swing.Timer timer = new javax.swing.Timer(250, null);
    timer.addActionListener(event -> {
      for (Window window : app.getOwnedWindows()) if (window instanceof JDialog dialog && dialog.isVisible()) {
        timer.stop();
        try { saveComponent(dialog.getContentPane(), output); }
        catch (IOException error) { failure[0] = error; }
        finally { dialog.dispose(); }
        return;
      }
    });
    timer.start();
    try { open.run(); } finally { timer.stop(); }
    if (failure[0] != null) throw failure[0];
  }

  private void saveScreen(Path path) throws IOException {
    app.validate();
    app.getContentPane().doLayout();
    saveComponent(app.getContentPane(), path);
  }

  private static void saveComponent(Container component, Path path) throws IOException {
    BufferedImage image =
        new BufferedImage(
            component.getWidth(), component.getHeight(), BufferedImage.TYPE_INT_RGB);
    Graphics2D graphics = image.createGraphics();
    component.printAll(graphics);
    graphics.dispose();
    ImageIO.write(image, "png", path.toFile());
  }
}
