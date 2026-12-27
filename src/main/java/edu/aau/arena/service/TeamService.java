package edu.aau.arena.service;

import static edu.aau.arena.service.Workspace.*;
import static edu.aau.ccms.Model.*;

import java.util.*;

/** Teams, their captains and the students who want to join. */
final class TeamService {
  private final Workspace data;
  private final AccountService accounts;

  TeamService(Workspace data, AccountService accounts) {
    this.data = data;
    this.accounts = accounts;
  }

  public List<Team> teams() {
    data.account();
    return data.state().teams().values().stream().filter(t -> !t.closed()).toList();
  }

  public Team team(String tid) {
    data.account();
    Team t = data.state().teams().get(tid);
    require(t != null, "Team does not exist.");
    return t;
  }

  void captain(Team t) {
    requireOpen(t);
    require(
        t.captainId().equals(data.account().id()), "Only the team captain can perform this action.");
  }

  public Team createTeam(String name) {
    User u = data.role(Role.STUDENT);
    String n = text(name, "Team name", 60);
    require(
        teams().stream().noneMatch(t -> t.name().equalsIgnoreCase(n)),
        "That team name is already in use.");
    return data.change(
        "Created team: " + n,
        () -> {
          Team t = new Team(id(), n, u.id(), List.of(u.id()));
          data.state().teams().put(t.id(), t);
          return t;
        });
  }

  private static void requireOpen(Team t) {
    require(!t.closed(), "This team was deleted.");
  }

  private boolean finished(Registration r) {
    return data.state().competitions().get(r.competitionId()).phase().finished();
  }

  private void requireUnlockedRoster(String tid) {
    requireOpen(team(tid));
    require(
        data.state().registrations().values().stream()
            .filter(r -> r.teamId().equals(tid))
            .allMatch(this::finished),
        "This roster is locked until every competition the team is registered in is archived or cancelled.");
  }

  /** The user's own requests and, for a captain, the requests that wait for a decision. */
  public List<JoinRequest> joinRequests() {
    String uid = data.account().id();
    return data.state().joinRequests().values().stream()
        .filter(r -> r.studentId().equals(uid) || team(r.teamId()).captainId().equals(uid))
        .toList();
  }

  public void requestToJoin(String tid) {
    User u = data.role(Role.STUDENT);
    Team t = team(tid);
    require(!t.members().contains(u.id()), "You already belong to this team.");
    requireUnlockedRoster(tid);
    requireFreePlace(t);
    require(
        data.state().joinRequests().values().stream()
            .noneMatch(r -> r.teamId().equals(tid) && r.studentId().equals(u.id())),
        "You already asked to join this team.");
    data.change(
        "Asked to join team: " + t.name(),
        () -> {
          JoinRequest r = new JoinRequest(id(), tid, u.id());
          data.state().joinRequests().put(r.id(), r);
          return null;
        });
  }

  public void acceptJoinRequest(String requestId) {
    JoinRequest r = joinRequest(requestId);
    Team t = team(r.teamId());
    captain(t);
    requireUnlockedRoster(t.id());
    requireFreePlace(t);
    data.change(
        "Accepted " + accounts.userName(r.studentId()) + " into team: " + t.name(),
        () -> {
          data.state().joinRequests().remove(requestId);
          data.state().teams().put(t.id(), t.withMember(r.studentId()));
          return null;
        });
  }

  public void declineJoinRequest(String requestId) {
    JoinRequest r = joinRequest(requestId);
    Team t = team(r.teamId());
    captain(t);
    data.change(
        "Declined " + accounts.userName(r.studentId()) + " for team: " + t.name(),
        () -> data.state().joinRequests().remove(requestId));
  }

  private JoinRequest joinRequest(String requestId) {
    JoinRequest r = data.state().joinRequests().get(requestId);
    require(r != null, "This request is no longer open.");
    return r;
  }

  private static void requireFreePlace(Team t) {
    require(t.members().size() < 8, "A team can have at most eight members.");
  }

  /** Allowed during a competition, because the roster stays the same. Finished events keep the old captain. */
  public void transferCaptaincy(String tid, String uid) {
    Team t = team(tid);
    captain(t);
    require(
        t.members().contains(uid) && !uid.equals(t.captainId()),
        "Choose another member of the team as the new captain.");
    data.change(
        "Made " + accounts.userName(uid) + " captain of team: " + t.name(),
        () -> {
          data.state().teams().put(tid, t.withCaptain(uid));
          data.state().registrations().replaceAll(
              (id, r) -> r.teamId().equals(tid) && !finished(r) ? r.withCaptain(uid) : r);
          return null;
        });
  }

  public void deleteTeam(String tid) {
    Team t = team(tid);
    captain(t);
    requireUnlockedRoster(tid);
    data.change(
        "Deleted team: " + t.name(),
        () -> {
          data.state().teams().put(tid, t.close());
          data.state().joinRequests().values().removeIf(r -> r.teamId().equals(tid));
          return null;
        });
  }

  public void leaveTeam(String tid) {
    Team t = team(tid);
    String uid = data.role(Role.STUDENT).id();
    require(t.members().contains(uid), "You are not a member of this team.");
    require(
        !t.captainId().equals(uid),
        "Make another member captain before you leave, or delete the team.");
    requireUnlockedRoster(tid);
    data.change(
        "Left team: " + t.name(),
        () -> {
          data.state().teams().put(tid, t.withoutMember(uid));
          return null;
        });
  }
}
