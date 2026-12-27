# Mistakes in the report and the slides

`report/Arena-Report-Final.docx` and `pptx/Arena.pptx` are the team's submitted work and stay as they are. This list is for the team, in case it makes a new version.

- **Part A** lists what was already wrong when the documents were submitted.
- **Part B** lists what was right then, but no longer matches the app after the later improvements.

## Part A: mistakes at submission

### Statements that are wrong or contradict each other

| Section | Current text | Suggested correction |
|---|---|---|
| Analysis 1.3 | It’s the same password for every account | Say that only the 16 demo accounts share this password. New accounts get their own. |
| Analysis 3.6, FR-11 | certifies the results after every round. Which moves the competition to the Judging state after, and results cannot be published without that. | "certifies the results once, after all matches are complete. This moves the competition to the Judging state, and results cannot be published without it." |
| Analysis 4.2, NFR-02 | they are different for each account even though all accounts share the same password. It can not be determined. | "they differ for each account, even if two accounts use the same password." |
| Analysis A.5 | We didn’t do a thorough testing to the app. | Slide 18 reports 120 passed checks. Suggested: "These pictures do not test the behaviour. The executed tests are described in the final report." The final report then needs the numbers too, because today only the slides give them. |
| Design 2.1 | Competition-Rules has a no-rubric policy named ProjectRules, ProgrammingRules, QuizRules and the old-fashioned Knock-outRules. | "CompetitionRules has the policies ProjectRules, ProgrammingRules and QuizRules, and KnockoutRules, which has no rubric." |
| Design 2.3 | New quiz/league records are expected to be read by the original application. | "are not expected to be readable by the original application." The next sentence advises a backup for exactly this reason. |
| Design 2.3 | If there is already a corrupt file, it is saved and the system does not start. | "If the file is corrupt, it is left unchanged and the system does not start." |
| Design 2.4 | URLs are checked for and then opened or fetched only if they are HTTP(S). | "Only HTTP(S) links are accepted. The app stores them and never opens or fetches them." |
| Design 3.2 | the maximum number of rosters | "the maximum team size" |
| Design 3.3 | withdrawal (cid,tid) | "withdraw(cid,tid)", the real name of the method. |
| Design 3.3 | Students are allowed to be on multiple teams around the world | "Students may belong to several teams" |
| Design 3.4 | the other judges' submissions will not be affected | "the other teams' submissions will not be affected" |
| Design 3.4 | ignores a knockout draw | "rejects a knockout draw" |
| Design 4.1 | The tournament rules are divided into four separate rule sets | "The tournament rules have four responsibilities". There were three classes, not four. |
| Design 4.3 | the native scripts are still an option available only in the JDK | "the native scripts are still an option that needs only the JDK" |
| Design 4.3 | TC-69 is a pre-refactor fixture | "TC-69 checks this with a save file made before the restructuring" |
| Design 4.4 | No other student is a member of the same competition as the student. | "A student can belong to only one entry per competition." |
| Design 4.4 | There is a submission for each project/programming scored entry. | "Each project or programming entry needs one submission before judging." |
| Design 4.4 | Round robin is already in place without quiz scoring. | "Round robin is already in place, also for quizzes." |
| Final 2.1 | java.cryptography | "javax.crypto and java.security" |
| Final 2.1 | both on graphical desktop | "the second one needs a graphical desktop". `mvn test` does not. |
| Final 3.1 | Have the ability to support deadlines and round time-slots | "Support deadlines, but leave time slots and a venue calendar for later." Final 4.2 says that time slots are not in scope. |
| Final 4.1 | LaTeX reports | "a Word report". Analysis 1.4 explains the change from LaTeX to Word. |
| Final 4.1 | Original outlines of task are retained for reference. | Remove it, or add the outlines. They are not in the repository. |
| Final A.1 | Windows with PowerShell, a graphical desktop, and JDK 17 or newer. | Also name the POSIX build script that Final 2.1 mentions. |

### Files and folders that do not exist

| Section | Current text | Suggested correction |
|---|---|---|
| Analysis A.3 | reports/assets/wireframes | `report/assets/wireframes` |
| Analysis 6, Design 5, Final 7 | requirements/system-analysis-requirements.txt | The folder `requirements/` and its five files are not in the repository. Cite "Course outlines, not included" or remove the paths. The same sentence stands in all three places. |

### Sentences that are broken or hard to understand

| Section | Current text | Suggested correction |
|---|---|---|
| Analysis, Project Summary | we discussed the scope and the requirements and Lo-Fi skeletons to interactive prototypes and other stuff. | "we discuss the scope, the requirements, the low-fidelity wireframes and the interactive prototype." |
| Analysis 1.1 | can result in a slow execution | "can slow the work down" |
| Analysis 1.3 | we have saved password as salted cryptographic derivations | "we save passwords as salted cryptographic derivations" |
| Analysis 1.3 | this does not contradict with what we wrote | "this does not contradict what we wrote" |
| Analysis 1.4 | Therfore, I am re-writing the document. | "Therefore, we rewrote the document in Word." The rest of the report says "we". |
| Analysis 2.2, Table 1 | submit his/their work | "submit their work" |
| Analysis 2.2, Table 1 | they publish result | "publish the results" |
| Analysis 2.3, Table 2 | Who solves more is ranked highest, if same then the one with lower penalty | "The team that solves more problems ranks higher. If they are equal, the lower penalty wins." |
| Analysis 2.3, Table 2 | With byes for whoever enroll first. | "Teams that enrolled first get byes when needed." |
| Analysis 3.4, FR-08 | The bracket consists of up 16 teams. | "The bracket consists of up to 16 teams." |
| Analysis 3.4, FR-08 | The winner team advance automatically | "The winning team advances automatically" |
| Analysis 3.6, FR-13 | Which means that the competition changes its stage again, and its published results remain stored locally. | "The competition changes its stage again, and its published results stay stored locally." |
| Analysis 4.3, NFR-03 | A usable system should let users should know where they are | "A usable system should let users know where they are" |
| Analysis 4.3, NFR-03 | and labelled controls help them do this | "and labelled controls" |
| Analysis A.5 | they do not test the application’s behaviour alone | "they do not test the application's behaviour" |
| Design 2.1 | the overall touch and feel for the app | "the overall look and feel of the app" |
| Design 2.3 | Records are referenced by ID and not have recursive object graphs | "Records refer to each other by ID, so there are no recursive object graphs" |
| Design 2.3 | the order of registration is determinate for bracketing | "the order of registration is fixed, which the bracket needs" |
| Design 2.3 | add an audit event that is successful.. | "add an audit event for the successful change." |
| Design 2.3 | There exists an existing temporary path that is not removed and the update fails. | "If a temporary file already exists, it is not removed and the update fails." (See also Part B.) |
| Design 2.3 | power loss guarantee in the tested version-one-to-two migration | Two sentences ran together. "There is no general migration framework, only the tested migration from version one to two. There is no write-ahead logging, encryption, backup rotation or guarantee after a power loss." |
| Design 3.2 | Change delegates fixture generation to TournamentRules, and join it to the same transaction as the phase change. | "advance delegates fixture generation to TournamentRules and saves it in the same transaction as the phase change." |
| Design 3.4 | saves the last winner of the match | "saves the winner of the match for good" |
| Design 4.1 | A user subclass hierarchy with composition. | "Composition instead of a hierarchy of user subclasses." |
| Design 4.1 | The Role enum is added to the A User as all roles have identity fields in common. | "User has a Role field, because all roles share the same identity fields." |
| Design 4.1 | there would be little behaviour added by subclasses of the type of Artificial Student | "artificial subclasses such as Student would add little behaviour" |
| Design 4.1 | Immutable records on Mutable entity setters. | "Immutable records instead of mutable entities with setters." |
| Design 4.1 | Strategies and clear branching of workflows. | "Strategies instead of large branches for each workflow." |
| Design 4.1 | Snapshot persistence of SQL. | "Snapshots instead of SQL." |
| Design 4.4 | Add another tournament system: TournamentRules and update the TournamentFormat factory | "To add another tournament system, implement TournamentRules and update the TournamentFormat factory" |
| Final 1.1 | It's the answers to the teacher's question: What's a project beyond just registering? | "It answers the teacher's question of what the project offers beyond registration." |
| Final 2.1 | Also the source is for the java 17 and compiled on windows using a locally installed JDK 21 | "The source targets Java 17 and was compiled on Windows with a locally installed JDK 21" |
| Final 2.2, Table 8 | Sign in also sign out role to assignment through administrator account creation own-password change. | "Sign in and out, accounts and roles created by the administrator, change of the own password." |
| Final 2.2, Table 8 | Create or edit draft rules or assign judges and browse/search/filter enforce staged workflow. | "Create and edit drafts, assign judges, browse, search and filter, and follow the stages in order." |
| Final 2.2, Table 8 | Creating self-join leave as noncaptain show roster and captain lock registered membership. | "Create, join and leave teams, show the roster and the captain, and lock the roster after registration." |
| Final 2.2, Table 8 | Captain do both of registration and withdrawal with duplicate overlap, size, capacity, and phase checks. | "The captain registers and withdraws the team. Duplicates, overlapping members, size, capacity and phase are checked." |
| Final 2.2, Table 8 | The manager previews publication gates leaderboard, safe CSV export, archive. | "Preview for the manager, checks before publication, leaderboard, safe CSV export, archive." |
| Final 2.3 | Fairness across formats. | The section is only a list of six titles. Add a sentence or two on what was hard and how it was solved. |
| Final 3.1 | What filled the repository was not a real baseline architecture, but outline of tasks. | "The project started from task outlines, not from an agreed architecture." |
| Final 3.1 | make it a presentation judging using a presentation submission reader and a presentation scoring dialog | "use separate dialogs for reading a submission and for scoring it" |
| Final 3.2 | The choices are not only convenient to run but also show the application at the same time while maintaining the substantive OOAD behavior. | "These choices make the app easy to run and show, and keep the object-oriented design." |
| Final 4.2 | No automatic code grader or sandbox scoring is done by a judge. | "There is no automatic code grader or sandbox. A judge enters the scores." |
| Final 4.2 | a rosters is deliberately locked | "the roster is deliberately locked" |
| Final 6 | the next major architectural milestone would be in sight | "The next major step would be a service with a database, separate signed-in clients, and richer scheduling and recovery." |

### Layout

| Section | Current text | Suggested correction |
|---|---|---|
| Design 2.1 | The system allows the creation of a repository and passwords. | Three lines of normal text have the style Heading 3. Make them body text. |
| Design 2.1 to 2.3 | 2.3 Persistent Data Management | There is no section 2.2. Renumber the sections. |
| Design 2.3 | 2.4 Access Control and Security | This heading is glued to the end of a paragraph, so it is also missing from the contents. Put it on its own line as Heading 3. |
| Design 3.4 | If a registered entry is active and before its deadline, submit(...) will replace the one submission | The whole paragraph has the style Heading 3. Make it body text. |
| Design 4.3 | Production sources are under src/main/java/edu/aau/arena | The next paragraph says nearly the same again. Keep one of the two. |
| Design 2.1, 4.1 and Final 6 | pro-gramming | Remove the left-over hyphens, also in "Competition-Rules", "Knock-outRules" and "recov-ery". |
| Final 4 | 4 Project Status | It has the style Heading 3. The other main sections have Heading 2. |

### Slides

| Slide | Current text | Suggested correction |
|---|---|---|
| Notes 10, 12 to 21 | Slide 9: Architecture | From slide 10 onward the notes are one number behind. Slide 10 says "Slide 9", slide 12 says "Slide 11", and so on up to slide 21, which says "Slide 20". The notes of slides 9 and 11 have no number. |
| Notes 4 | not the old concept film | There is no film in the deck. Remove the words. |
| Notes 20 | follow the detailed cue sheet below | There is no cue sheet. Add it or remove the words. |
| Notes 21 | Return from the app to slide 20. The remaining slides are hidden technical backups. | "Return from the app to slide 21." It is the last slide, and no slide is hidden. |

## Part B: out of date since the improvements

These were true for `v1.0-coursework`. The app has changed since.

| Section | Current text | Now |
|---|---|---|
| Analysis 3.2, FR-03 | The remaining stages are Active, Judging, Published, and Archived. | An event can also be cancelled until its results are published. |
| Analysis 3.3, FR-05 | Students can create and join teams. | Students ask to join and the captain accepts. |
| Analysis A.2, Table 5 | join team before registration | "ask to join a team before registration" |
| Design 1.2 | three tournament policies | There are two, knockout and round robin. Score ranking belongs to the scoring policies. |
| Design 2.1 | “ArenaService” has information about who’s logged in and handles multiple actions. | `ArenaService` passes the work to five services. They share one `Workspace`, which knows who is signed in and does the saving and the rollback. |
| Design 2.1 | There are ScoreRankingRules, KnockoutTournamentRules and RoundRobinRules in TournamentRules. | `ScoreRankingRules` and `KnockoutRules` are gone. |
| Design 2.1 and 2.5 | If data file does not exist, seed fictional accounts, teams and competitions. | Demo data appears only with `--demo`, which the start scripts use. Otherwise Arena asks for the first administrator. |
| Design 2.3 | There exists an existing temporary path that is not removed | A temporary file left by a crash is replaced at the next save. |
| Design 3.3 | will not be accepted by joinTeam and leaveTeam | `joinTeam` is now `requestToJoin` and `acceptJoinRequest`. |
| Design 4.1 | score aggregation (including pro-gramming penalties) remain in the service | The rules now do this themselves. |
| Design 4.2, Figures 33 to 36, and 4.3, Figure 37 | Source-checked overview (All of our classes). | The app has 47 named types instead of 37. The new drawings are in `report/assets/uml`. Figures 3, 4 and 32 have new versions too. |
| Design 4.3 | ArenaApp.main constructs Repository at startup | `Launcher` does this now. |
| Design 4.3 | The existing lifecycle suites are executed using JUnit Jupiter and Surefire | Every check is now a JUnit test of its own. The scripts build with only a JDK, but they need Maven for the tests. |
| Design 4.4, Table 7 | state: State; repository: Repository; session: String; clock: Clock | The table lacks the new classes, and several fields have changed. Use the class diagrams instead. |
| Final 4.2 | anything not submitted can delay projects/Programming | After the deadline, a team without a submission no longer holds up the others. |
| Final 4.2 | Future work – Forfeit/disqualification and cancellation flows. | Cancelling an event exists. Forfeits are still future work. |
| Final 4.2 | No roster invitations, team deletion, team transfer of captains, account deletion or credential-reset workflow is available. | Join requests, deleting a team, handing over the captain role and temporary passwords exist. Deleting accounts does not. |
| Final A.5 | students create or join teams through My teams | "students create teams or ask to join them through My teams" |
| Slide 6 | Create/join teams · captains register and submit | "Create teams or ask to join · captains accept, register and submit" |
| Slide 12, notes | TournamentRules separately selects ranking, knockout or round-robin progression. | An event uses one family: `CompetitionRules` for scored events, `TournamentRules` for matches. The picture on the slide is out of date as well. |
| Slide 15 | Then team name and stable ID | Teams that are equal on all four values share the rank, so a league can have joint champions. |
| Slide 18 | Executed application checks: 120 passed | 159 JUnit tests: 70 service, 52 tournament and 37 window tests. The three wrappers are gone. |
| Slides 4, 7, 8, 10 | Arena in use | The screenshots and diagrams show the old version. |
