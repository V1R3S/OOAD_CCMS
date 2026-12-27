package edu.aau.arena.service;

import static edu.aau.arena.service.Workspace.*;
import static edu.aau.ccms.Model.*;

import edu.aau.arena.model.UserSummary;
import edu.aau.arena.util.Passwords;
import java.util.*;

/** Signing in, passwords and the account directory. */
final class AccountService {
  private final Workspace data;

  AccountService(Workspace data) {
    this.data = data;
  }

  public UserSummary login(String email, String password) {
    data.signOut();
    require(email != null && password != null, "Email or password is incorrect.");
    User user =
        data.state().users().values().stream()
            .filter(u -> u.email().equalsIgnoreCase(email.strip()))
            .findFirst()
            .orElse(null);
    if (user == null || !Passwords.verify(password, user.password()))
      throw new IllegalArgumentException("Email or password is incorrect.");
    data.signIn(user.id());
    return summary(user);
  }

  public void logout() {
    data.signOut();
  }

  public boolean passwordChangeRequired() {
    return data.signedIn().temporaryPassword();
  }

  private static UserSummary summary(User u) {
    return new UserSummary(u.id(), u.name(), u.email(), u.role());
  }

  public UserSummary currentUser() {
    return summary(data.account());
  }

  public List<UserSummary> users() {
    data.role(Role.ADMIN);
    return data.state().users().values().stream().map(AccountService::summary).toList();
  }

  public List<UserSummary> judges() {
    data.role(Role.ADMIN, Role.ORGANIZER);
    return data.state().users().values().stream()
        .filter(u -> u.role() == Role.JUDGE)
        .map(AccountService::summary)
        .toList();
  }

  public String userName(String uid) {
    currentUser();
    User u = data.state().users().get(uid);
    return u == null ? "Unknown" : u.name();
  }

  /** True for an unused data file. Whoever sets Arena up becomes the administrator. */
  public boolean needsFirstAdministrator() {
    return data.state().users().isEmpty();
  }

  /** True if the file holds the fictional accounts, whose password is public. */
  public boolean demoData() {
    return DemoData.isIn(data.state());
  }

  public UserSummary createFirstAdministrator(String name, String email, String password) {
    require(needsFirstAdministrator(), "An administrator already exists.");
    User u = newUser(name, email, Role.ADMIN, password);
    return data.change(
        "Created the first administrator: " + u.name(),
        () -> {
          data.state().users().put(u.id(), u);
          data.signIn(u.id());
          return summary(u);
        });
  }

  public UserSummary createUser(String name, String email, Role userRole, String password) {
    data.role(Role.ADMIN);
    User u = newUser(name, email, userRole, password);
    return data.change(
        "Created " + userRole + " account: " + u.name(),
        () -> {
          data.state().users().put(u.id(), u);
          return summary(u);
        });
  }

  private User newUser(String name, String email, Role userRole, String password) {
    String n = text(name, "Name", 80), e = text(email, "Email", 120).toLowerCase(Locale.ROOT);
    require(e.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+"), "Enter a valid email address.");
    require(
        data.state().users().values().stream().noneMatch(u -> u.email().equalsIgnoreCase(e)),
        "Email is already registered.");
    require(userRole != null, "Choose an account role.");
    return new User(id(), n, e, userRole, Passwords.hash(password));
  }

  public void setTemporaryPassword(String uid, String password) {
    User admin = data.role(Role.ADMIN);
    User u = data.state().users().get(uid);
    require(u != null, "Account does not exist.");
    require(!u.id().equals(admin.id()), "Use Change password for your own account.");
    String hash = Passwords.hash(password);
    data.change(
        "Set a temporary password for: " + u.name(),
        () -> data.state().users().put(uid, u.withPassword(hash, true)));
  }

  public void changePassword(String oldPassword, String newPassword) {
    User u = data.signedIn();
    require(Passwords.verify(oldPassword, u.password()), "Current password is incorrect.");
    require(
        !u.temporaryPassword() || !oldPassword.equals(newPassword),
        "Choose a password that is different from the temporary one.");
    String hash = Passwords.hash(newPassword);
    data.change(
        "Changed own password",
        () -> data.state().users().put(u.id(), u.withPassword(hash, false)));
  }
}
