package vexbot.team;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Test double for VexBot's TeamManager. */
public final class TeamManager {
   public static final Map<String, Team> TEAMS = new LinkedHashMap<>();

   public static Set<String> teamNames() {
      return TEAMS.keySet();
   }

   public static Team get(String name) {
      return TEAMS.get(name);
   }

   public static final class Team {
      private final List<String> bots;

      public Team(List<String> bots) {
         this.bots = bots;
      }

      public List<String> getBotNames() {
         return bots;
      }
   }
}
