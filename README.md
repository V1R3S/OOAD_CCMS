# Arena

[![Tests](https://github.com/V1R3S/OOAD_CCMS/actions/workflows/tests.yml/badge.svg)](https://github.com/V1R3S/OOAD_CCMS/actions/workflows/tests.yml)

Arena is a desktop app for running campus competitions: teams sign up, judges score them, and the organizer publishes the results.
It handles project showcases, programming contests, quizzes, knockout brackets and leagues, and each kind follows its own rules.

It is written in Java 17 with Swing and has no runtime libraries. It began as team coursework for Object Oriented Analysis and Design at Al Ain University.

![The overview page, signed in as an organizer](docs/screenshots/overview.png)

## Run it

You need a **JDK 17 or newer**, on the `PATH` or in `JAVA_HOME`. The start script builds the app and opens it with demo data.

| System | Start |
|---|---|
| Windows | Double-click `start-app.cmd` |
| macOS, Linux | `./start-app.sh` |

All demo accounts use the password **`Campus@2026`**.

| Role | Account |
|---|---|
| Organizer | `organizer1@campus.test` |
| Administrator | `admin@campus.test` |
| Judge, project event | `judge1@campus.test`, `judge2@campus.test` |
| Judge, knockout event | `judge3@campus.test` |
| Student, captain of Team Alpha | `student1@campus.test` |

The demo is saved in `data/arena.bin`. For real use, take another file. Without `--demo`, Arena starts empty and asks for the first administrator:

```sh
java -jar build/arena.jar --data data/my-campus.bin
```

## What it does

- Four roles: student, judge, organizer and administrator. The service checks every action, not only the buttons.
- Teams with a captain. Students ask to join and the captain accepts. The captain can hand over the role or delete the team.
- An event goes through Draft, Registration, Active, Judging, Published and Archived. It can be cancelled until its results are published.
- A team that misses the submission deadline is listed without a rank and does not hold up the others.
- Results stay hidden until the organizer publishes them. They can be exported as a CSV file.
- An administrator can give someone a temporary password, which must be changed at the next sign-in.

| Competition type | Score ranking | Knockout | League (round robin) |
|---|:---:|:---:|:---:|
| Project | yes | – | – |
| Programming | yes | – | – |
| Quiz | yes | yes | yes |
| General match | – | yes | yes |

Rankings take 2 to 64 teams, knockouts and leagues 2 to 16.

![A knockout bracket](docs/screenshots/bracket.png)

## How it is built

| Layer | Package | Job |
|---|---|---|
| Screens | `edu.aau.arena.ui` | Show data and send requests to `ArenaService` |
| Services | `edu.aau.arena.service` | `ArenaService` is the entry point. Behind it are separate services for accounts, teams, competitions, judging and results |
| Rules | `edu.aau.arena.rules` | How each kind of event scores, ranks and advances |
| Storage | `edu.aau.arena.repository` | `Storage` is the interface, `Repository` the version that writes a file |
| Data | `edu.aau.ccms.Model` | Immutable records. The old package name stays so that old save files still load |

**Two families of rules.** A competition uses exactly one of them:

- `CompetitionRules` is for events where judges give points: `ProjectRules`, `ProgrammingRules`, `QuizRules`.
- `TournamentRules` is for events made of matches: `KnockoutTournamentRules`, `RoundRobinRules`.

![Class diagram of the two families of rules](report/assets/uml/07_strategy_class.svg)

**Saving and rollback.** Every change goes through one method, `Workspace.change`:

1. Copy the current state.
2. Make the change and add a line to the activity log.
3. Write everything to a temporary file, then put it in place of the old file.
4. If anything fails, put the copy back. The change is then neither in memory nor on disk.

A lock file stops a second Arena from opening the same data.

The other diagrams are in [report/assets/uml](report/assets/uml/README.md).

## Tests

The tests use JUnit 5 and need **Maven 3.9 or newer**. The first run downloads JUnit and the Maven plugins.

```sh
mvn test                # rules, storage, old save files
mvn -Pui-tests test     # also the tests that open windows
```

| Suite | Tests | Covers |
|---|---:|---|
| `ArenaServiceTest` | 70 | One long story through accounts, teams, events and saving |
| `ArenaTournamentTest` | 52 | Knockout, league, quiz, deadlines, cancelling, permissions |
| `ArenaUiSmokeTest` | 37 | The real screens and dialogs. Needs a desktop |

Last full run, 27 December 2026: **159 passed, 0 failed**, on Windows 11 with JDK 21 and on Linux (Ubuntu) with JDK 17 and JDK 21. Plain `mvn test` runs 122 and skips the 37 window tests.

GitHub runs all tests on Linux after every push. Arena has not been tried on macOS yet, and `start-app.sh` has only been run in Git Bash on Windows.

## Known limits

- One computer and one person at a time. There is no server, e-mail or university login.
- The save file is not encrypted. Back it up while Arena is closed. It can be at most 20 MB.
- If the only administrator forgets the password, nobody can reset it. Create a second administrator.
- Match results are final. There are no forfeits and no double elimination.
- Judges enter programming and quiz results by hand. Arena runs no code and asks no quiz questions.
- Submissions are links. Arena checks that they start with `http` or `https`, not that they work.

## Team and contributions

| Member | Part in the coursework |
|---|---|
| Khaled Alkhawaldeh | Problem statement and UML diagrams |
| Abdulrahman Alnaqbi | Java application |
| Yousif Alhammadi | Requirements and architecture |
| Ahmed Alsamma | Design and project objectives |

The submitted version is tagged `v1.0-coursework`. The report and slides in `report/` and `pptx/` describe that version. [DOCUMENT-FIXES.md](DOCUMENT-FIXES.md) lists their known mistakes and what has changed since.

After the coursework, Khaled Alkhawaldeh led the improvement of the app: the goals, the list of faults to fix, the rules for the work (a failing test before every fix, old save files must keep loading, no new runtime libraries) and the final decisions. The code for it was written with an AI assistant, as described below.

### Use of AI

The team's report states that an AI agent generated and revised the application code from the team's requirements and feedback. The later improvements (bug fixes, the new structure, the JUnit tests, the updated diagrams and this README) were also written with an AI coding assistant, at Khaled's request.
