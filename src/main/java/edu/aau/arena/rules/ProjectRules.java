package edu.aau.arena.rules;

import static edu.aau.ccms.Model.*;

import java.util.*;

final class ProjectRules implements CompetitionRules {
  public boolean requiresAllJudges() { return true; }
  public String explanation() {
    return "Project showcase · Innovation 40% + execution 35% + presentation 25%. All assigned"
        + " judges score every submission. Equal averages share a rank.";
  }

  public void validate(int innovation, int execution, int presentation) {
    CompetitionRules.range(innovation, 100, "Innovation");
    CompetitionRules.range(execution, 100, "Execution");
    CompetitionRules.range(presentation, 100, "Presentation");
  }

  public double score(Evaluation e) {
    return e.innovation() * .40 + e.execution() * .35 + e.presentation() * .25;
  }

  public String summary(Evaluation e) {
    return "Innovation " + e.innovation() + " · Execution " + e.execution() + " · Presentation " + e.presentation();
  }

  public String detail(List<Evaluation> values) {
    return values.size() + " judge review(s) · /100";
  }
}
