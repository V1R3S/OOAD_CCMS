package edu.aau.arena.ui;

import static edu.aau.arena.ui.ArenaTheme.*;
import static edu.aau.arena.ui.UiComponents.*;

import edu.aau.arena.service.ArenaService;
import java.awt.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/** The pages before the workspace: first setup, sign-in and choosing a new password. */
final class WelcomePages {
  private final ArenaApp app;
  private final ArenaService service;

  WelcomePages(ArenaApp app, ArenaService service) {
    this.app = app;
    this.service = service;
  }

  /** The page before the workspace: the story on the left and a form on the right. */
  private void showWelcome(JPanel form) {
    JPanel page = panel(new GridLayout(1, 2), PAPER);
    JPanel story = stack(ACCENT);
    story.setBorder(new EmptyBorder(75, 60, 65, 60));
    UiComponents.add(story, label("Arena", 30, WHITE, true));
    gap(story, 70);
    JLabel big = heading("Bring your ideas.", 36);
    big.setForeground(WHITE);
    UiComponents.add(story, big);
    JLabel friendly = heading("Find your moment.", 36);
    friendly.setForeground(WHITE);
    UiComponents.add(story, friendly);
    gap(story, 25);
    JTextArea intro =
        paragraph(
            "One place for campus talent to come together. Organize challenges, build your team,"
                + " and turn great work into your next achievement.",
            ACCENT);
    intro.setForeground(new Color(236, 218, 219));
    intro.setPreferredSize(new Dimension(470, 110));
    intro.setMinimumSize(new Dimension(200, 90));
    intro.setMaximumSize(new Dimension(480, 130));
    UiComponents.add(story, intro);
    story.add(Box.createVerticalGlue());
    UiComponents.add(story, label("PROJECTS   /   CODE   /   QUIZZES   /   MATCHES", 11, GOLD, true));
    gap(story, 18);
    UiComponents.add(
        story,
        label("Al Ain University · Competition workspace", 13, new Color(236, 218, 219), false));
    JPanel center = panel(new GridBagLayout(), PAPER);
    center.add(form);
    page.add(story);
    page.add(center);
    app.setContentPane(page);
    app.revalidate();
    app.repaint();
  }

  private static JPanel welcomeForm(String heading, String text) {
    JPanel form = stack(PAPER);
    form.setPreferredSize(new Dimension(395, 540));
    UiComponents.add(form, label("WELCOME TO ARENA", 12, ACCENT, true));
    gap(form, 12);
    UiComponents.add(form, heading(heading, 30));
    gap(form, 10);
    UiComponents.add(form, label(text, 14, MUTED, false));
    gap(form, 30);
    return form;
  }

  private static <F extends JTextField> F formField(JPanel form, String name, String text, F field) {
    field.setName(name);
    field.getAccessibleContext().setAccessibleName(text);
    styleField(field);
    UiComponents.add(form, label(text, 13, INK, true));
    gap(form, 7);
    UiComponents.add(form, field);
    gap(form, 18);
    return field;
  }

  void showSetup() {
    JPanel form =
        welcomeForm("Set up your Arena.", "Create the first administrator, who adds everybody else.");
    JTextField name = formField(form, "setup-name", "Full name", new JTextField());
    JTextField email = formField(form, "setup-email", "Email address", new JTextField());
    JPasswordField password =
        formField(form, "setup-password", "Password (8+ characters)", new JPasswordField());
    JButton create =
        app.button(
            "Create administrator  →",
            () -> {
              service.createFirstAdministrator(
                  name.getText(), email.getText(), new String(password.getPassword()));
              password.setText("");
              app.showShell();
            },
            true);
    UiComponents.add(form, create);
    app.getRootPane().setDefaultButton(create);
    showWelcome(form);
  }

  void showLogin() {
    JPanel form = welcomeForm("Make your next move.", "Sign in to your competition workspace.");
    JTextField email = formField(form, "login-email", "Email address", new JTextField());
    JPasswordField password =
        formField(form, "login-password", "Password", new JPasswordField());
    JButton sign =
        app.button(
            "Sign in  →",
            () -> {
              String typed = new String(password.getPassword());
              service.login(email.getText(), typed);
              password.setText("");
              if (service.passwordChangeRequired()) showNewPassword(typed);
              else app.showShell();
            },
            true);
    UiComponents.add(form, sign);
    app.getRootPane().setDefaultButton(sign);
    if (service.demoData()) {
      gap(form, 24);
      JTextArea demo =
          paragraph(
              "Demo account: organizer1@campus.test\n"
                  + "Password: Campus@2026\n"
                  + "Other roles and student accounts are listed in README.md.",
              PAPER);
      demo.setMaximumSize(new Dimension(400, 90));
      UiComponents.add(form, demo);
    }
    showWelcome(form);
  }

  private void showNewPassword(String temporary) {
    JPanel form =
        welcomeForm("Choose a new password.", "Your administrator gave you a temporary one.");
    JPasswordField password =
        formField(form, "new-password", "New password (8+ characters)", new JPasswordField());
    JButton save =
        app.button(
            "Save and continue  →",
            () -> {
              service.changePassword(temporary, new String(password.getPassword()));
              password.setText("");
              app.showShell();
            },
            true);
    UiComponents.add(form, save);
    gap(form, 12);
    UiComponents.add(
        form,
        app.button(
            "Back to sign in",
            () -> {
              service.logout();
              showLogin();
            },
            false));
    app.getRootPane().setDefaultButton(save);
    showWelcome(form);
  }
}
