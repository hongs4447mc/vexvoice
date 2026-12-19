package com.hongs.vexvoice;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Decides which VexBot team a spoken order applies to, from the SPEAKING PLAYER's own leader
 * assignments. Contains no Minecraft or VexBot types so it can be unit-tested directly.
 *
 * <ul>
 *   <li>One led team: orders without a team name go to that team.</li>
 *   <li>Several led teams: the player is asked which team; the order is stored (per player) and
 *       executed only after an authorized team is named, within the configured timeout.</li>
 *   <li>No led teams: refused.</li>
 *   <li>Explicit team names are always checked against the player's leader list; fuzzy matching can
 *       pick a team but can never grant access to one.</li>
 *   <li>Operator status is never consulted.</li>
 * </ul>
 */
final class TeamResolver {
   enum Kind {
      /** Run {@code action} on {@code team}. */
      EXECUTE,
      /** Player leads several teams; ask which one. {@code teams} lists them. */
      ASK,
      /** Answer to a pending question was unclear; ask again. */
      REPROMPT,
      /** Pending order dropped (player said cancel, or gave up). */
      CANCELLED,
      /** A reply arrived after the pending order expired. Nothing executes. */
      TIMED_OUT,
      /** Player leads no team at all. */
      DENY_NOT_LEADER,
      /** Player named a team they do not lead. */
      DENY_TEAM,
      /** Team name too close to several teams; nothing runs. */
      AMBIGUOUS,
      /** Speech was not a recognizable order. */
      UNKNOWN,
      /** Speech from a non-leader that is not an order; ignored silently. */
      IGNORED
   }

   record Decision(Kind kind, String team, String action, boolean inferred, boolean approximate, String heardName, List<String> teams) {
      static Decision of(Kind kind) {
         return new Decision(kind, null, null, false, false, null, List.of());
      }

      static Decision of(Kind kind, List<String> teams) {
         return new Decision(kind, null, null, false, false, null, teams);
      }
   }

   static final class Pending {
      final String action;
      final long expiresAt;
      int attempts;

      Pending(String action, long expiresAt) {
         this.action = action;
         this.expiresAt = expiresAt;
      }

      String action() {
         return this.action;
      }

      int attempts() {
         return this.attempts;
      }
   }

   private record Answer(String team, List<String> ambiguous) {
      static final Answer NONE = new Answer(null, List.of());
   }

   private static final int MAX_REPROMPTS = 2;
   private static final Set<String> FILLER = Set.of("the", "it", "its", "s", "uh", "um", "uhh", "umm", "er", "i", "mean", "said", "say", "want", "choose", "pick", "team", "teams", "please", "for");
   private static final Set<String> CANCEL = Set.of("cancel", "never mind", "nevermind", "forget it", "abort", "no", "nothing");

   private final VoiceConfig config;
   private final LongSupplier clock;
   private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();

   TeamResolver(VoiceConfig config) {
      this(config, System::currentTimeMillis);
   }

   TeamResolver(VoiceConfig config, LongSupplier clock) {
      this.config = config;
      this.clock = clock;
   }

   /** Teams from {@code registered} that this player leads, sorted by name. */
   List<String> ledTeams(String name, UUID id, Set<String> registered) {
      List<String> led = new ArrayList<>();
      if (registered != null) {
         for (String team : registered) {
            if (this.config.isTeamLeader(team, name, id)) {
               led.add(team);
            }
         }
      }

      led.sort(Comparator.comparing((String t) -> t.toLowerCase(Locale.ROOT)).thenComparing(Comparator.naturalOrder()));
      return led;
   }

   void forget(UUID id) {
      if (id != null) {
         this.pending.remove(id);
      }
   }

   Pending pendingFor(UUID id) {
      return id == null ? null : this.pending.get(id);
   }

   int pendingCount() {
      return this.pending.size();
   }

   synchronized Decision decide(UUID id, String name, String rawText, Set<String> registered) {
      String text = VoiceConfig.normalize(rawText);
      long now = this.clock.getAsLong();
      this.sweep(now);
      List<String> led = this.ledTeams(name, id, registered);
      boolean expired = false;
      Pending p = this.pending.get(id);
      if (p != null && now > p.expiresAt) {
         this.pending.remove(id);
         VexVoicePlugin.LOGGER.info("Pending '" + p.action + "' for " + name + " timed out; nothing was executed.");
         p = null;
         expired = true;
      }

      if (text.isEmpty()) {
         return Decision.of(Kind.IGNORED);
      }

      if (p != null) {
         if (CANCEL.contains(text)) {
            this.pending.remove(id);
            VexVoicePlugin.LOGGER.info("Pending '" + p.action + "' for " + name + " cancelled by the player.");
            return Decision.of(Kind.CANCELLED);
         }

         Answer answer = this.matchAnswer(registered, text);
         if (answer.team() != null) {
            this.pending.remove(id);
            if (!led.contains(answer.team())) {
               VexVoicePlugin.LOGGER.info("Denied: " + name + " answered with team '" + answer.team() + "' which they do not lead.");
               return new Decision(Kind.DENY_TEAM, answer.team(), p.action, false, false, text, List.of());
            }

            VexVoicePlugin.LOGGER.info("Team resolved for " + name + " from their answer: " + answer.team() + " -> '" + p.action + "'.");
            return new Decision(Kind.EXECUTE, answer.team(), p.action, false, false, text, List.of());
         }

         boolean looksLikeNewOrder = CommandDispatcher.matchTeam(registered, text, this.config).match() != null || CommandDispatcher.canonicalAction(text) != null;
         if (!looksLikeNewOrder) {
            p.attempts++;
            if (p.attempts > MAX_REPROMPTS) {
               this.pending.remove(id);
               VexVoicePlugin.LOGGER.info("Pending '" + p.action + "' for " + name + " dropped after unclear answers.");
               return Decision.of(Kind.CANCELLED);
            }

            return Decision.of(Kind.REPROMPT, led);
         }

         // A fresh order replaces the pending one.
         this.pending.remove(id);
      } else if (expired && this.matchAnswer(registered, text).team() != null && CommandDispatcher.canonicalAction(text) == null) {
         return Decision.of(Kind.TIMED_OUT);
      }

      CommandDispatcher.MatchResult result = CommandDispatcher.matchTeam(registered, text, this.config);
      CommandDispatcher.TeamMatch match = result.match();
      if (match != null) {
         String team = match.teamName();
         String action = match.action() == null ? "" : match.action();
         if (action.isBlank()) {
            return Decision.of(Kind.UNKNOWN);
         }

         if (!led.contains(team)) {
            VexVoicePlugin.LOGGER.info("Denied: " + name + " asked for team '" + team + "' but is not in its leader list.");
            return new Decision(Kind.DENY_TEAM, team, action, false, result.approximate(), result.heardName(), List.of());
         }

         VexVoicePlugin.LOGGER.info("Team resolved for " + name + ": " + team + " -> '" + action + "' (named in speech).");
         return new Decision(Kind.EXECUTE, team, action, false, result.approximate(), result.heardName(), List.of());
      }

      if (!result.ambiguous().isEmpty()) {
         if (led.isEmpty()) {
            return Decision.of(Kind.DENY_NOT_LEADER);
         }

         List<String> close = new ArrayList<>();
         for (String t : result.ambiguous()) {
            if (led.contains(t)) {
               close.add(t);
            }
         }

         VexVoicePlugin.LOGGER.info("Ambiguous team name from " + name + ": " + result.ambiguous() + ". No order was run.");
         return Decision.of(Kind.AMBIGUOUS, close);
      }

      String action = CommandDispatcher.canonicalAction(text);
      if (action == null) {
         return led.isEmpty() ? Decision.of(Kind.IGNORED) : Decision.of(Kind.UNKNOWN);
      }

      if (led.isEmpty()) {
         VexVoicePlugin.LOGGER.info("Denied: " + name + " gave '" + action + "' but leads no team.");
         return Decision.of(Kind.DENY_NOT_LEADER);
      }

      if (led.size() == 1) {
         VexVoicePlugin.LOGGER.info("Team resolved for " + name + ": " + led.get(0) + " -> '" + action + "' (their only team).");
         return new Decision(Kind.EXECUTE, led.get(0), action, true, false, null, List.of());
      }

      this.pending.put(id, new Pending(action, now + this.config.pendingTimeoutMillis()));
      VexVoicePlugin.LOGGER.info(name + " leads " + led + "; asking which team for '" + action + "'.");
      return new Decision(Kind.ASK, null, action, false, false, null, led);
   }

   private void sweep(long now) {
      this.pending.entrySet().removeIf(e -> now > e.getValue().expiresAt + 60000L);
   }

   /**
    * Matches a reply that is just a team name (optionally with filler like "the" or "team").
    * Considers every registered team, never only the teams the player leads, so a near-miss on a
    * team the player does not lead is denied rather than quietly redirected to one they do.
    */
   private Answer matchAnswer(Set<String> registered, String text) {
      if (registered == null || registered.isEmpty()) {
         return Answer.NONE;
      }

      List<String> tokens = new ArrayList<>();
      for (String word : VoiceConfig.normalize(text).split("\\s+")) {
         String t = word.replaceAll("[^\\p{L}\\p{N}]", "");
         if (!t.isEmpty()) {
            tokens.add(t);
         }
      }

      List<String> trimmed = new ArrayList<>(tokens);
      while (!trimmed.isEmpty() && FILLER.contains(trimmed.get(0)) && trimmed.size() > 1) {
         trimmed.remove(0);
      }

      while (trimmed.size() > 1 && (trimmed.get(trimmed.size() - 1).equals("please"))) {
         trimmed.remove(trimmed.size() - 1);
      }

      LinkedHashSet<String> variants = new LinkedHashSet<>();
      variants.add(String.join("", trimmed));
      List<String> noTeamWord = new ArrayList<>();
      for (String t : trimmed) {
         if (!t.equals("team") && !t.equals("teams")) {
            noTeamWord.add(t);
         }
      }

      if (!noTeamWord.isEmpty()) {
         variants.add(String.join("", noTeamWord));
      }

      variants.removeIf(String::isEmpty);
      if (variants.isEmpty() || trimmed.size() > 6) {
         return Answer.NONE;
      }

      boolean fuzzy = this.config.fuzzyTeamMatching();
      Map<String, Integer> best = new java.util.LinkedHashMap<>();
      for (String team : registered) {
         List<String[]> candidates = new ArrayList<>();
         candidates.add(new String[]{team, "0"});
         String compactName = CommandDispatcher.compactTeamName(team);
         for (String suffix : CommandDispatcher.GENERIC_TEAM_SUFFIXES_VIEW()) {
            if (compactName.endsWith(suffix) && compactName.length() - suffix.length() >= 4) {
               candidates.add(new String[]{compactName.substring(0, compactName.length() - suffix.length()), "1"});
               break;
            }
         }

         for (String alias : this.config.teamAliases(team)) {
            candidates.add(new String[]{alias, "0"});
         }

         for (String[] candidate : candidates) {
            String spoken = CommandDispatcher.compactTeamName(candidate[0]);
            if (spoken.isEmpty()) {
               continue;
            }

            int derived = candidate[1].equals("1") ? 1 : 0;
            int allowed = fuzzy ? CommandDispatcher.allowedDistance(spoken.length()) : 0;
            for (String v : variants) {
               int d;
               if (v.equals(spoken)) {
                  d = 0;
               } else if (allowed > 0 && Math.abs(v.length() - spoken.length()) <= allowed) {
                  d = CommandDispatcher.levenshtein(v, spoken);
                  if (d > allowed || !(spoken.length() > 5 || CommandDispatcher.shortNameClose(v, spoken))) {
                     continue;
                  }
               } else {
                  continue;
               }

               int key = d * 2 + derived;
               best.merge(team, key, Math::min);
            }
         }
      }

      if (best.isEmpty()) {
         return Answer.NONE;
      }

      int min = Integer.MAX_VALUE;
      for (int k : best.values()) {
         min = Math.min(min, k);
      }

      int margin = min <= 1 ? 0 : 2;
      List<String> near = new ArrayList<>();
      for (Map.Entry<String, Integer> e : best.entrySet()) {
         if (e.getValue() <= min + margin) {
            near.add(e.getKey());
         }
      }

      return near.size() == 1 ? new Answer(near.get(0), List.of()) : new Answer(null, near);
   }
}
