package com.hongs.vexvoice;

import com.hongs.vexvoice.TeamResolver.Decision;
import com.hongs.vexvoice.TeamResolver.Kind;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;

/** Tests for the 0.1.6 per-player dispatcher. Run with scripts/run-tests.sh. */
public final class DispatcherTests {
   static int passed;
   static int failed;
   static final Set<String> TEAMS = new LinkedHashSet<>(List.of("Bandit", "teanfriendly", "Eastboyteam", "NULL", "eastboyteamrom", "Void", "crow", "nether_kingdom", "PracticeBots"));
   static final UUID HONGS = UUID.nameUUIDFromBytes("hongs".getBytes());
   static final UUID ALICE = UUID.nameUUIDFromBytes("alice".getBytes());
   static final UUID BOB = UUID.nameUUIDFromBytes("bob".getBytes());

   interface Body {
      void run() throws Exception;
   }

   static void test(String name, Body body) {
      try {
         body.run();
         passed++;
         System.out.println("PASS  " + name);
      } catch (Throwable t) {
         failed++;
         System.out.println("FAIL  " + name + "  -> " + t);
      }
   }

   static void eq(Object expected, Object actual, String what) {
      if (!java.util.Objects.equals(expected, actual)) {
         throw new AssertionError(what + ": expected <" + expected + "> but was <" + actual + ">");
      }
   }

   static void yes(boolean cond, String what) {
      if (!cond) {
         throw new AssertionError(what);
      }
   }

   static Path tempDir() throws Exception {
      return Files.createTempDirectory("vexvoice-test");
   }

   static VoiceConfig config(Path dir) {
      return VoiceConfig.load(dir);
   }

   static Decision say(TeamResolver r, UUID id, String name, String text) {
      return r.decide(id, name, text, TEAMS);
   }

   public static void main(String[] args) throws Exception {
      VexVoicePlugin.LOGGER.setLevel(Level.OFF);

      test("1. leads one team, 'follow me' -> that team follows (no team name needed)", () -> {
         VoiceConfig c = config(tempDir());
         c.addTeamLeader("Eastboyteam", "Hongs4447");
         TeamResolver r = new TeamResolver(c);
         Decision d = say(r, HONGS, "Hongs4447", "Follow me.");
         eq(Kind.EXECUTE, d.kind(), "kind");
         eq("Eastboyteam", d.team(), "team");
         eq("follow me", d.action(), "action");
         yes(d.inferred(), "inferred flag");
      });

      test("2. leads one team, 'retreat' / 'stop' / goto / set base / 'please follow me'", () -> {
         VoiceConfig c = config(tempDir());
         c.addTeamLeader("Eastboyteam", "Hongs4447");
         TeamResolver r = new TeamResolver(c);
         Decision d = say(r, HONGS, "Hongs4447", "Retreat.");
         eq(Kind.EXECUTE, d.kind(), "retreat kind");
         eq("retreat", d.action(), "retreat action");
         eq("stop", say(r, HONGS, "Hongs4447", "Stop!").action(), "stop action");
         Decision g = say(r, HONGS, "Hongs4447", "Go to the water elevator");
         eq(Kind.EXECUTE, g.kind(), "goto kind");
         eq("go to the water elevator", g.action(), "goto action");
         eq("Eastboyteam", g.team(), "goto team");
         eq("set base here", say(r, HONGS, "Hongs4447", "set base here").action(), "set base");
         eq("follow me", say(r, HONGS, "Hongs4447", "please follow me").action(), "please follow me");
      });

      test("3. leads several teams, 'follow me' -> asked which team; nothing executes", () -> {
         VoiceConfig c = config(tempDir());
         for (String t : List.of("Eastboyteam", "Void", "PracticeBots")) {
            c.addTeamLeader(t, "Hongs4447");
         }
         TeamResolver r = new TeamResolver(c);
         Decision d = say(r, HONGS, "Hongs4447", "Follow me.");
         eq(Kind.ASK, d.kind(), "kind");
         eq(List.of("Eastboyteam", "PracticeBots", "Void"), d.teams(), "offered teams");
         yes(r.pendingFor(HONGS) != null, "pending stored");
         eq("follow me", r.pendingFor(HONGS).action(), "pending action");
      });

      test("4. answering with a team name executes the original pending command, then clears it", () -> {
         VoiceConfig c = config(tempDir());
         for (String t : List.of("Eastboyteam", "Void", "PracticeBots")) {
            c.addTeamLeader(t, "Hongs4447");
         }
         TeamResolver r = new TeamResolver(c);
         say(r, HONGS, "Hongs4447", "Follow me.");
         Decision d = say(r, HONGS, "Hongs4447", "Eastboyteam.");
         eq(Kind.EXECUTE, d.kind(), "kind");
         eq("Eastboyteam", d.team(), "team");
         eq("follow me", d.action(), "action");
         yes(r.pendingFor(HONGS) == null, "pending cleared");
         // a second reply must not re-run anything
         yes(say(r, HONGS, "Hongs4447", "Eastboyteam").kind() != Kind.EXECUTE, "no re-execution");
         // answer variants
         for (String[] v : new String[][]{{"the void", "Void"}, {"practice bots", "PracticeBots"}, {"Void please", "Void"}, {"eastboy team", "Eastboyteam"}, {"it's practicebots", "PracticeBots"}}) {
            say(r, HONGS, "Hongs4447", "retreat");
            Decision a = say(r, HONGS, "Hongs4447", v[0]);
            eq(Kind.EXECUTE, a.kind(), "answer '" + v[0] + "' kind");
            eq(v[1], a.team(), "answer '" + v[0] + "' team");
            eq("retreat", a.action(), "answer '" + v[0] + "' action");
         }
      });

      test("5. leads no teams -> refused with DENY_NOT_LEADER (follow/retreat/stop/goto)", () -> {
         VoiceConfig c = config(tempDir());
         c.addTeamLeader("Eastboyteam", "Hongs4447");
         TeamResolver r = new TeamResolver(c);
         for (String s : List.of("follow me", "retreat", "stop", "go to the base")) {
            eq(Kind.DENY_NOT_LEADER, say(r, BOB, "Bob", s).kind(), s);
         }
      });

      test("6. unauthorized team is rejected - explicit, fuzzy, and as a pending answer", () -> {
         VoiceConfig c = config(tempDir());
         c.addTeamLeader("Void", "Alice");
         TeamResolver r = new TeamResolver(c);
         Decision d = say(r, ALICE, "Alice", "Eastboyteam, follow me");
         eq(Kind.DENY_TEAM, d.kind(), "explicit");
         eq("Eastboyteam", d.team(), "explicit team");
         eq(Kind.DENY_TEAM, say(r, ALICE, "Alice", "east boy team follow me").kind(), "fuzzy explicit");
         // multi-team leader answering with a team they do not lead
         c.addTeamLeader("PracticeBots", "Alice");
         eq(Kind.ASK, say(r, ALICE, "Alice", "follow me").kind(), "ask");
         Decision a = say(r, ALICE, "Alice", "Eastboyteam");
         eq(Kind.DENY_TEAM, a.kind(), "answer unauthorized");
         yes(r.pendingFor(ALICE) == null, "pending cleared after denial");
         yes(say(r, ALICE, "Alice", "Void").kind() != Kind.EXECUTE, "denied pending cannot be resurrected");
      });

      test("7. fuzzy team spelling resolves the right team; aliases and punctuation work", () -> {
         VoiceConfig c = config(tempDir());
         c.addTeamLeader("Eastboyteam", "Hongs4447");
         c.addTeamLeader("Void", "Hongs4447");
         c.addTeamLeader("nether_kingdom", "Hongs4447");
         TeamResolver r = new TeamResolver(c);
         String[][] cases = {
            {"Eastboy team, follow me", "Eastboyteam", "follow me"},
            {"east boy team follow me", "Eastboyteam", "follow me"},
            {"eastboy teem follow me", "Eastboyteam", "follow me"},
            {"boys follow me", "Eastboyteam", "follow me"},
            {"Void, retreat.", "Void", "retreat"},
            {"nether retreat", "nether_kingdom", "retreat"},
            {"nether kingdom stop", "nether_kingdom", "stop"},
            {"Void go to the water elevator", "Void", "go to the water elevator"},
         };
         for (String[] t : cases) {
            Decision d = say(r, HONGS, "Hongs4447", t[0]);
            eq(Kind.EXECUTE, d.kind(), t[0] + " kind");
            eq(t[1], d.team(), t[0] + " team");
            eq(t[2], d.action(), t[0] + " action");
         }
      });

      test("7b. SECURITY: no phrase can EXECUTE a team the speaker does not lead", () -> {
         VoiceConfig c = config(tempDir());
         c.addTeamLeader("Void", "Alice");
         TeamResolver r = new TeamResolver(c);
         String[] teams = {"Eastboyteam", "eastboy team", "east boy teem", "eastboyteamro", "eastboyteamrom", "boys", "boy", "bandit", "bandid", "crow", "crowe", "null", "practice bots", "practise bots", "nether", "teanfriendly", "team friendly", "voy", "void", "avoid", "boyd"};
         String[] actions = {"follow me", "retreat", "stop", "go to the base", "set base here", "regroup"};
         int checked = 0;
         for (String t : teams) {
            for (String a : actions) {
               for (String phrase : List.of(t + " " + a, t + ", " + a, a + " " + t)) {
                  Decision d = say(r, ALICE, "Alice", phrase);
                  checked++;
                  if (d.kind() == Kind.EXECUTE) {
                     eq("Void", d.team(), "'" + phrase + "' executed a team Alice does not lead");
                  }
                  r.forget(ALICE);
               }
            }
         }
         // same property for pending answers
         c.addTeamLeader("PracticeBots", "Alice");
         for (String t : teams) {
            say(r, ALICE, "Alice", "follow me");
            Decision d = say(r, ALICE, "Alice", t);
            if (d.kind() == Kind.EXECUTE) {
               yes(d.team().equals("Void") || d.team().equals("PracticeBots"), "answer '" + t + "' executed " + d.team());
            }
            r.forget(ALICE);
            checked++;
         }
         System.out.println("      (checked " + checked + " phrases)");
      });

      test("8. two players with different teams each get their own team", () -> {
         VoiceConfig c = config(tempDir());
         c.addTeamLeader("Eastboyteam", "Hongs4447");
         c.addTeamLeader("Void", "Alice");
         TeamResolver r = new TeamResolver(c);
         eq("Eastboyteam", say(r, HONGS, "Hongs4447", "follow me").team(), "Hongs");
         eq("Void", say(r, ALICE, "Alice", "follow me").team(), "Alice");
      });

      test("9. two players with pending choices stay independent", () -> {
         VoiceConfig c = config(tempDir());
         for (String t : List.of("Eastboyteam", "Void")) {
            c.addTeamLeader(t, "Hongs4447");
         }
         for (String t : List.of("Void", "PracticeBots")) {
            c.addTeamLeader(t, "Alice");
         }
         TeamResolver r = new TeamResolver(c);
         eq(Kind.ASK, say(r, HONGS, "Hongs4447", "follow me").kind(), "hongs ask");
         eq(Kind.ASK, say(r, ALICE, "Alice", "retreat").kind(), "alice ask");
         eq(2, r.pendingCount(), "two pendings");
         // Bob, with nothing pending, cannot use their question
         yes(say(r, BOB, "Bob", "Void").kind() != Kind.EXECUTE, "bob cannot answer");
         Decision a = say(r, ALICE, "Alice", "PracticeBots");
         eq("PracticeBots", a.team(), "alice team");
         eq("retreat", a.action(), "alice action");
         yes(r.pendingFor(HONGS) != null, "hongs pending untouched by alice");
         Decision h = say(r, HONGS, "Hongs4447", "Void");
         eq("Void", h.team(), "hongs team");
         eq("follow me", h.action(), "hongs action");
      });

      test("10. pending choice times out -> nothing executes (and works just before the limit)", () -> {
         VoiceConfig c = config(tempDir());
         c.addTeamLeader("Eastboyteam", "Hongs4447");
         c.addTeamLeader("Void", "Hongs4447");
         AtomicLong now = new AtomicLong(1_000_000);
         TeamResolver r = new TeamResolver(c, now::get);
         say(r, HONGS, "Hongs4447", "follow me");
         now.addAndGet(19_000);
         eq(Kind.EXECUTE, say(r, HONGS, "Hongs4447", "Void").kind(), "within timeout");
         say(r, HONGS, "Hongs4447", "follow me");
         now.addAndGet(21_000);
         Decision late = say(r, HONGS, "Hongs4447", "Void");
         eq(Kind.TIMED_OUT, late.kind(), "after timeout");
         yes(r.pendingFor(HONGS) == null, "expired pending removed");
         yes(say(r, HONGS, "Hongs4447", "Void").kind() != Kind.EXECUTE, "still nothing executes");
      });

      test("10b. cancel, unclear answers, new order replacing a pending one", () -> {
         VoiceConfig c = config(tempDir());
         c.addTeamLeader("Eastboyteam", "Hongs4447");
         c.addTeamLeader("Void", "Hongs4447");
         TeamResolver r = new TeamResolver(c);
         say(r, HONGS, "Hongs4447", "follow me");
         eq(Kind.CANCELLED, say(r, HONGS, "Hongs4447", "never mind").kind(), "cancel");
         yes(r.pendingFor(HONGS) == null, "cleared by cancel");
         say(r, HONGS, "Hongs4447", "follow me");
         eq(Kind.REPROMPT, say(r, HONGS, "Hongs4447", "banana").kind(), "unclear 1");
         eq(Kind.REPROMPT, say(r, HONGS, "Hongs4447", "potato").kind(), "unclear 2");
         eq(Kind.CANCELLED, say(r, HONGS, "Hongs4447", "mango").kind(), "unclear 3 gives up");
         say(r, HONGS, "Hongs4447", "follow me");
         Decision replaced = say(r, HONGS, "Hongs4447", "retreat");
         eq(Kind.ASK, replaced.kind(), "new order re-asks");
         eq("retreat", r.pendingFor(HONGS).action(), "pending replaced");
         Decision explicit = say(r, HONGS, "Hongs4447", "Void, stop");
         eq(Kind.EXECUTE, explicit.kind(), "explicit during pending");
         eq("Void", explicit.team(), "explicit team");
         yes(r.pendingFor(HONGS) == null, "pending cleared by explicit order");
      });

      test("11. leader assignments persist across a restart (reload from disk)", () -> {
         Path dir = tempDir();
         VoiceConfig c = config(dir);
         c.addTeamLeader("Eastboyteam", "Hongs4447");
         c.addTeamLeader("Eastboyteam", "Alice");
         c.addTeamLeader("Void", "Hongs4447");
         c.removeTeamLeader("Eastboyteam", "Alice");
         c.addTeamLeader("Eastboyteam", "Bobby");
         VoiceConfig reloaded = config(dir);
         eq(new LinkedHashSet<>(List.of("Hongs4447", "Bobby")), reloaded.teamLeaders("Eastboyteam"), "Eastboyteam leaders");
         eq(new LinkedHashSet<>(List.of("Hongs4447")), reloaded.teamLeaders("Void"), "Void leaders");
         TeamResolver r = new TeamResolver(reloaded);
         eq(Kind.ASK, say(r, HONGS, "Hongs4447", "follow me").kind(), "behaves after restart");
         reloaded.setTeamLeaders("Eastboyteam", Set.of("Hongs4447"));
         eq(new LinkedHashSet<>(List.of("Hongs4447")), config(dir).teamLeaders("Eastboyteam"), "set persisted");
         reloaded.clearTeamLeaders("Void");
         yes(config(dir).teamLeaders("Void").isEmpty(), "clear persisted");
         yes(!Files.exists(dir.resolve("vexvoice.properties.tmp")), "no temp file left behind");
      });

      test("11b. UUID binding: learned on first speech, survives restart + rename, blocks name takeover", () -> {
         Path dir = tempDir();
         VoiceConfig c = config(dir);
         c.addTeamLeader("Eastboyteam", "Hongs4447");
         yes(c.isTeamLeader("Eastboyteam", "Hongs4447", HONGS), "legacy name entry works before binding");
         yes(c.learnPlayer("Hongs4447", HONGS), "binding learned");
         VoiceConfig reloaded = config(dir);
         yes(reloaded.isTeamLeader("Eastboyteam", "Hongs4447", HONGS), "bound uuid ok after restart");
         yes(!reloaded.isTeamLeader("Eastboyteam", "Hongs4447", BOB), "different account with same name rejected");
         yes(reloaded.isTeamLeader("Eastboyteam", "NewName", HONGS), "renamed account still leader");
         yes(reloaded.learnPlayer("NewName", HONGS), "rename followed");
         eq(new LinkedHashSet<>(List.of("NewName")), reloaded.teamLeaders("Eastboyteam"), "entry renamed");
         reloaded.removeTeamLeader("Eastboyteam", "NewName");
         yes(!reloaded.isTeamLeader("Eastboyteam", "NewName", HONGS), "removed leader is gone");
         yes(!reloaded.isLeaderOfAnyTeam("NewName", HONGS), "no leftover binding");
         // re-adding by name after removal must not resurrect the old binding to another uuid
         reloaded.addTeamLeader("Eastboyteam", "Hongs4447");
         yes(reloaded.isTeamLeader("Eastboyteam", "Hongs4447", BOB), "fresh entry is unbound until its owner speaks");
      });

      test("12. OP / allowlisted player with no leadership cannot voice-control any team", () -> {
         VoiceConfig c = config(tempDir());
         c.addTeamLeader("Eastboyteam", "Hongs4447");
         TeamResolver r = new TeamResolver(c);
         // 'OpPlayer' is an operator in-game; the resolver never sees operator status at all.
         eq(Kind.DENY_NOT_LEADER, say(r, ALICE, "OpPlayer", "follow me").kind(), "op follow");
         eq(Kind.DENY_TEAM, say(r, ALICE, "OpPlayer", "Eastboyteam stop").kind(), "op explicit team");
         yes(!c.isLeaderOfAnyTeam("OpPlayer", ALICE), "not leader of any team");
      });

      test("12b. a team with no leaders is locked; leaders of other teams cannot reach it", () -> {
         VoiceConfig c = config(tempDir());
         c.addTeamLeader("Void", "Alice");
         TeamResolver r = new TeamResolver(c);
         eq(Kind.DENY_TEAM, say(r, ALICE, "Alice", "Eastboyteam follow me").kind(), "locked team");
         yes(say(r, BOB, "Bob", "Eastboyteam follow me").kind() == Kind.DENY_TEAM || say(r, BOB, "Bob", "Eastboyteam follow me").kind() == Kind.DENY_NOT_LEADER, "locked team, non leader is refused");
      });

      test("13. existing team-name commands still parse as in 0.1.7 (explicit team + action)", () -> {
         VoiceConfig c = config(tempDir());
         eq("Eastboyteam|follow me", fmt(CommandDispatcher.matchTeam(TEAMS, "eastboyteam follow me", c)), "plain");
         eq("Eastboyteam|retreat", fmt(CommandDispatcher.matchTeam(TEAMS, "boys retreat", c)), "alias");
         eq("nether_kingdom|retreat", fmt(CommandDispatcher.matchTeam(TEAMS, "nether retreat", c)), "alias nether");
         eq("Void|go to the water elevator", fmt(CommandDispatcher.matchTeam(TEAMS, "void go to the water elevator", c)), "goto");
         eq("follow me", CommandDispatcher.canonicalAction("come with me"), "synonym");
      });

      System.out.println();
      System.out.println("Dispatcher tests: " + passed + " passed, " + failed + " failed");
      if (failed > 0) {
         System.exit(1);
      }
   }

   static String fmt(CommandDispatcher.MatchResult m) {
      return m.match() == null ? "none" : m.match().teamName() + "|" + m.match().action();
   }
}
