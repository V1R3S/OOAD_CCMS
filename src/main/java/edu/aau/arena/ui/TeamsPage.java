package edu.aau.arena.ui;

import static edu.aau.arena.ui.ArenaTheme.*;
import static edu.aau.arena.ui.UiComponents.*;
import static edu.aau.ccms.Model.*;

import edu.aau.arena.service.ArenaService;
import java.awt.*;
import java.util.List;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/** The team page: create, ask to join, and what a captain decides. */
final class TeamsPage {
  private final ArenaApp app;
  private final ArenaService service;

  TeamsPage(ArenaApp app, ArenaService service) {
    this.app = app;
    this.service = service;
  }

  void show() {
    JPanel p =
        app.page(
            "Team workspace",
            "Your people. Your potential.",
            "Create a team or ask to join one. The captain decides who gets in.");
    if (service.currentUser().role() == Role.STUDENT) {
      UiComponents.add(
          p,
          app.button(
              "+  Create a team",
              () -> {
                String name = JOptionPane.showInputDialog(app, "Team name");
                if (name != null) {
                  service.createTeam(name);
                  show();
                }
              },
              true));
      gap(p, 18);
    }
    String me = service.currentUser().id();
    List<JoinRequest> requests = service.joinRequests();
    for (Team t : service.teams()) {
      JPanel row = rounded(WHITE, 24);
      row.setLayout(new BorderLayout(15, 0));
      row.setBorder(new EmptyBorder(18, 22, 18, 22));
      JPanel text = stack(WHITE);
      UiComponents.add(text, label(t.name(), 18, INK, true));
      gap(text, 6);
      UiComponents.add(
          text,
          label(
              "Captain: "
                  + service.userName(t.captainId())
                  + "  ·  "
                  + t.members().size()
                  + " members",
              12,
              MUTED,
              false));
      gap(text, 6);
      UiComponents.add(
          text,
          label(
              String.join(", ", t.members().stream().map(service::userName).toList()),
              12,
              MUTED,
              false));
      row.add(text);
      if (service.currentUser().role() == Role.STUDENT) {
        boolean asked =
            requests.stream().anyMatch(r -> r.teamId().equals(t.id()) && r.studentId().equals(me));
        if (asked) row.add(label("REQUEST SENT", 11, MUTED, true), BorderLayout.EAST);
        else if (!t.members().contains(me)) {
          JButton ask =
              app.button(
                  "Ask to join",
                  () -> {
                    service.requestToJoin(t.id());
                    show();
                  },
                  false);
          ask.setName("join-" + t.id());
          row.add(ask, BorderLayout.EAST);
        } else if (!t.captainId().equals(me))
          row.add(
              app.button(
                  "Leave team",
                  () -> {
                    service.leaveTeam(t.id());
                    show();
                  },
                  false),
              BorderLayout.EAST);
        else row.add(captainActions(t), BorderLayout.EAST);
      }
      List<JoinRequest> waiting =
          t.captainId().equals(me)
              ? requests.stream().filter(r -> r.teamId().equals(t.id())).toList()
              : List.of();
      if (!waiting.isEmpty()) row.add(joinRequestList(waiting), BorderLayout.SOUTH);
      row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 125 + 55 * waiting.size()));
      UiComponents.add(p, row);
      gap(p, 13);
    }
    app.refresh();
  }

  private JPanel captainActions(Team t) {
    JPanel actions = panel(new FlowLayout(FlowLayout.RIGHT, 8, 12), WHITE);
    actions.add(label("YOU’RE THE CAPTAIN", 11, ACCENT, true));
    if (t.members().size() > 1)
      actions.add(app.button("Change captain", () -> app.dialogs.captainDialog(t), false));
    actions.add(
        app.button(
            "Delete team",
            () -> {
              if (JOptionPane.showConfirmDialog(
                      app,
                      "Delete " + t.name() + "? Results of past competitions stay.",
                      "Delete team",
                      JOptionPane.YES_NO_OPTION,
                      JOptionPane.WARNING_MESSAGE)
                  == JOptionPane.YES_OPTION) {
                service.deleteTeam(t.id());
                show();
              }
            },
            false));
    return actions;
  }

  private JPanel joinRequestList(List<JoinRequest> waiting) {
    JPanel list = stack(WHITE);
    for (JoinRequest r : waiting) {
      JPanel line = panel(new FlowLayout(FlowLayout.LEFT, 8, 6), WHITE);
      line.add(label(service.userName(r.studentId()) + " wants to join", 13, INK, true));
      line.add(
          app.button(
              "Accept",
              () -> {
                service.acceptJoinRequest(r.id());
                show();
              },
              true));
      line.add(
          app.button(
              "Decline",
              () -> {
                service.declineJoinRequest(r.id());
                show();
              },
              false));
      UiComponents.add(list, line);
    }
    return list;
  }
}
