package edu.aau.arena.ui;

import static edu.aau.arena.ui.ArenaTheme.*;
import static edu.aau.arena.ui.UiComponents.*;

import edu.aau.arena.repository.Repository;
import edu.aau.arena.service.ArenaService;
import java.awt.event.*;
import java.io.IOException;
import java.nio.file.Path;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/** Opens the data file behind a loading window and then shows Arena. */
final class Launcher {
  private Launcher() {}

  private record Opened(Repository repository, ArenaService service) {}

  /** Hashing the demo passwords takes seconds, so it runs in the background behind a loading window. */
  static void start(Path data, boolean demo, Path screenshots) {
    JFrame loading = loadingWindow();
    loading.setVisible(true);
    new SwingWorker<Opened, Void>() {
      @Override
      protected Opened doInBackground() throws IOException {
        return open(data, demo);
      }

      @Override
      protected void done() {
        try {
          showWindow(get(), screenshots);
        } catch (Exception e) {
          fail(e.getCause() == null ? e : e.getCause());
        } finally {
          loading.dispose();
        }
      }
    }.execute();
  }

  private static Opened open(Path data, boolean demo) throws IOException {
    Repository repository = new Repository(data);
    try {
      return new Opened(repository, new ArenaService(repository, demo));
    } catch (IOException | RuntimeException e) {
      repository.close();
      throw e;
    }
  }

  private static void showWindow(Opened opened, Path screenshots) throws IOException {
    ArenaApp app = new ArenaApp(opened.service());
    app.addWindowListener(
        new WindowAdapter() {
          @Override
          public void windowClosed(WindowEvent e) {
            try {
              opened.repository().close();
            } catch (IOException ignored) {
            }
          }
        });
    if (screenshots == null) app.setVisible(true);
    else new ScreenCapture(app, opened.service()).capture(screenshots);
  }

  private static JFrame loadingWindow() {
    JFrame window = new JFrame("Arena");
    window.setName("arena-loading");
    window.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
    JPanel content = stack(PAPER);
    content.setBorder(new EmptyBorder(30, 36, 30, 36));
    UiComponents.add(content, heading("Arena", 30));
    gap(content, 8);
    UiComponents.add(content, label("Opening your workspace…", 14, MUTED, false));
    gap(content, 18);
    JProgressBar progress = new JProgressBar();
    progress.setIndeterminate(true);
    UiComponents.add(content, progress);
    window.setContentPane(content);
    window.setSize(420, 210);
    window.setLocationRelativeTo(null);
    return window;
  }

  private static void fail(Throwable problem) {
    System.err.println("Arena could not start: " + problem.getMessage());
    JOptionPane.showMessageDialog(
        null, problem.getMessage(), "Arena could not start", JOptionPane.ERROR_MESSAGE);
    System.exit(1);
  }
}
