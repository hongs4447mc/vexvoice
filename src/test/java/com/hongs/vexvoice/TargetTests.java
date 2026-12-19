package com.hongs.vexvoice;

import com.hongs.vexvoice.TeamResolver.Decision;
import com.hongs.vexvoice.TeamResolver.Kind;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import vexbot.bot.BotManager;
import vexbot.team.TeamManager;

/** Tests for "attack <player>" / "stop attacking <player>" voice orders. Run with scripts/run-tests.sh. */
public final class TargetTests {
   static int passed;
   static int failed;
   static final Set<String> TEAMS = new LinkedHashSet<>(List.of("Eastboyteam", "Void", "crow"));
   static final UUID HONGS = UUID.nameUUIDFromBytes("hongs".getBytes());

   /** Fake server object: only the methods VexVoice looks up by reflection. */
   public static final class FakeServer {
      public FakePlayerManager getPlayerManager() {
         return new FakePlayerManager();
      }
   }

   public static final class FakePlayerManager {
      public String[] getPlayerNames() {
         return new String[]{"Hongs4447", "Steve_99", "Stevie", "Alice", "Bob", "Notch", "KingSlayer"};
      }
   }

   static void test(String name, DispatcherTests.Body body) {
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
      DispatcherTests.eq(expected, actual, what);
   }

   static void yes(boolean cond, String what) {
      DispatcherTests.yes(cond, what);
   }

   static TargetCommands.Order order(String text) {
      return TargetCommands.parse(VoiceConfig.normalize(text));
   }

   static String say(CommandDispatcher d, VoiceConfig c, String team, String text, List<String> sent) throws Exception {
      TargetCommands.Order o = order(text);
      yes(o != null, "'" + text + "' should parse");
      sent.clear();
      d.targetOrder(new FakeServer(), "player", "Hongs4447", TeamManager.get(team), team, o);
      return sent.isEmpty() ? "" : sent.get(sent.size() - 1);
   }

   public static void main(String[] args) throws Exception {
      VexVoicePlugin.LOGGER.setLevel(Level.OFF);
      List<String> sent = new ArrayList<>();
      CommandDispatcher.messageSink = (p, m) -> sent.add(m);

      test("A1. attack phrases parse (verbs, fillers, number words)", () -> {
         String[][] cases = {
            {"attack steve", "attack steve"}, {"Attack Steve!", "attack steve"}, {"please attack the player steve", "attack steve"},
            {"kill alice", "attack alice"}, {"go attack bob", "attack bob"}, {"go after notch", "attack notch"}, {"hunt down notch", "attack notch"},
            {"target hongs four four four seven", "attack hongs four four four seven"}, {"attack alice please", "attack alice"},
            {"a tack alice", "attack alice"}, {"attack", "attack"}, {"fight king slayer", "attack king slayer"}
         };
         for (String[] c : cases) {
            TargetCommands.Order o = order(c[0]);
            yes(o != null && !o.stop(), "'" + c[0] + "' should be an attack order");
            eq(c[1], o.canonical(), "canonical of '" + c[0] + "'");
         }
      });

      test("A2. stop-attacking phrases parse", () -> {
         String[][] cases = {
            {"stop attacking steve", "stop attacking steve"}, {"Stop attacking.", "stop attacking"}, {"stop attack in alice", "stop attacking alice"},
            {"don't attack bob", "stop attacking bob"}, {"do not attack bob", "stop attacking bob"}, {"stop fighting alice", "stop attacking alice"},
            {"leave steve alone", "stop attacking steve"}, {"leave him alone", "stop attacking"}, {"cease fire", "stop attacking"},
            {"stand down", "stop attacking"}, {"hold fire", "stop attacking"}, {"stop targeting notch please", "stop attacking notch"},
            {"stop attacking everyone", "stop attacking"}
         };
         for (String[] c : cases) {
            TargetCommands.Order o = order(c[0]);
            yes(o != null && o.stop(), "'" + c[0] + "' should be a stop order");
            eq(c[1], o.canonical(), "canonical of '" + c[0] + "'");
         }
      });

      test("A3. existing orders and chatter are NOT hijacked", () -> {
         for (String s : new String[]{"follow me", "retreat", "stop", "hold position", "regroup", "go to the base", "set base here", "leave it", "leave me", "hello there", "what a nice day", "the attacker is here", "stay here"}) {
            yes(order(s) == null, "'" + s + "' must not parse as an attack/stop-attack order");
         }

         eq("stop", CommandDispatcher.canonicalAction("stop"), "plain stop still means stop");
         eq("follow me", CommandDispatcher.canonicalAction("follow me"), "follow still follows");
         eq("attack steve", CommandDispatcher.canonicalAction("attack steve"), "canonicalAction knows attack");
         eq("stop attacking steve", CommandDispatcher.canonicalAction("please stop attacking steve now"), "canonicalAction strips please/now");
      });

      test("B1. spoken names resolve to real usernames", () -> {
         List<String> players = List.of("Hongs4447", "Steve_99", "Stevie", "Alice", "Bob", "Notch", "KingSlayer", "xX_Dragon_Xx", "Twenty");
         String[][] cases = {
            {"hongs four four four seven", "Hongs4447"}, {"hongs forty four forty seven", "Hongs4447"}, {"steve ninety nine", "Steve_99"},
            {"steve underscore ninety nine", "Steve_99"}, {"alice", "Alice"}, {"alyce", "Alice"}, {"notch", "Notch"}, {"king slayer", "KingSlayer"},
            {"hongs", "Hongs4447"}, {"dragon", null}, {"twenty", "Twenty"}
         };
         for (String[] c : cases) {
            TargetCommands.Resolution r = TargetCommands.resolve(c[0], players);
            if (c[1] == null) {
               yes(r.result() != TargetCommands.Result.MATCH, "'" + c[0] + "' must not match anything (got " + r + ")");
            } else {
               eq(TargetCommands.Result.MATCH, r.result(), "'" + c[0] + "' result");
               eq(c[1], r.name(), "'" + c[0] + "' name");
            }
         }
      });

      test("B2. unclear names are ambiguous or unknown - never a guess", () -> {
         List<String> players = List.of("Steve1", "Steve2", "Alice");
         eq(TargetCommands.Result.AMBIGUOUS, TargetCommands.resolve("steve", players).result(), "steve -> ambiguous");
         eq(TargetCommands.Result.NONE, TargetCommands.resolve("zebra", players).result(), "zebra -> none");
         eq(TargetCommands.Result.NONE, TargetCommands.resolve("", players).result(), "empty -> none");
         eq(TargetCommands.Result.NONE, TargetCommands.resolve("al", players).result(), "too short for fuzzy -> none");
         eq("Steve2", TargetCommands.resolve("steve two", players).name(), "steve two -> Steve2");
      });

      test("C1. team resolver: one led team gets 'attack steve' with no team name", () -> {
         VoiceConfig c = DispatcherTests.config(DispatcherTests.tempDir());
         c.addTeamLeader("Eastboyteam", "Hongs4447");
         TeamResolver r = new TeamResolver(c);
         Decision d = r.decide(HONGS, "Hongs4447", "Attack Steve.", TEAMS);
         eq(Kind.EXECUTE, d.kind(), "kind");
         eq("Eastboyteam", d.team(), "team");
         eq("attack steve", d.action(), "action");
         d = r.decide(HONGS, "Hongs4447", "stop attacking steve", TEAMS);
         eq(Kind.EXECUTE, d.kind(), "kind (stop)");
         eq("stop attacking steve", d.action(), "action (stop)");
      });

      test("C2. explicit team name + attack order; unauthorized team is refused", () -> {
         VoiceConfig c = DispatcherTests.config(DispatcherTests.tempDir());
         c.addTeamLeader("Eastboyteam", "Hongs4447");
         TeamResolver r = new TeamResolver(c);
         Decision d = r.decide(HONGS, "Hongs4447", "Eastboy team attack Steve", TEAMS);
         eq(Kind.EXECUTE, d.kind(), "kind");
         eq("Eastboyteam", d.team(), "team");
         eq("attack steve", d.action(), "action");
         d = r.decide(HONGS, "Hongs4447", "void attack steve", TEAMS);
         eq(Kind.DENY_TEAM, d.kind(), "a team they do not lead is denied");
         d = r.decide(HONGS, "Hongs4447", "crow stop attacking alice", TEAMS);
         eq(Kind.DENY_TEAM, d.kind(), "stop on a team they do not lead is denied");
      });

      test("C3. several led teams: asks which team, then executes the attack", () -> {
         VoiceConfig c = DispatcherTests.config(DispatcherTests.tempDir());
         c.addTeamLeader("Eastboyteam", "Hongs4447");
         c.addTeamLeader("Void", "Hongs4447");
         TeamResolver r = new TeamResolver(c);
         Decision d = r.decide(HONGS, "Hongs4447", "attack alice", TEAMS);
         eq(Kind.ASK, d.kind(), "asks");
         d = r.decide(HONGS, "Hongs4447", "void", TEAMS);
         eq(Kind.EXECUTE, d.kind(), "executes after answer");
         eq("Void", d.team(), "team");
         eq("attack alice", d.action(), "pending action kept");
      });

      test("C4. non-leader cannot order attacks", () -> {
         VoiceConfig c = DispatcherTests.config(DispatcherTests.tempDir());
         TeamResolver r = new TeamResolver(c);
         eq(Kind.DENY_NOT_LEADER, r.decide(HONGS, "Hongs4447", "attack steve", TEAMS).kind(), "denied");
      });

      TeamManager.TEAMS.put("Eastboyteam", new TeamManager.Team(List.of("EBot1", "EBot2", "EBot3")));
      TeamManager.TEAMS.put("Void", new TeamManager.Team(List.of("VoidBot1")));
      VoiceConfig cfg = DispatcherTests.config(DispatcherTests.tempDir());
      CommandDispatcher disp = new CommandDispatcher(cfg);

      test("D1. attack: every bot of the team gets the target; others untouched", () -> {
         BotManager.TARGETS.clear();
         String msg = say(disp, cfg, "Eastboyteam", "attack steve ninety nine", sent);
         eq("Steve_99", BotManager.TARGETS.get("EBot1"), "EBot1");
         eq("Steve_99", BotManager.TARGETS.get("EBot2"), "EBot2");
         eq("Steve_99", BotManager.TARGETS.get("EBot3"), "EBot3");
         yes(!BotManager.TARGETS.containsKey("VoidBot1"), "other team untouched");
         yes(msg.contains("Steve_99") && msg.contains("now attacking"), "feedback: " + msg);
      });

      test("D2. stop attacking <name> only clears bots that attack that player", () -> {
         BotManager.TARGETS.clear();
         BotManager.TARGETS.put("EBot1", "Steve_99");
         BotManager.TARGETS.put("EBot2", "Alice");
         BotManager.TARGETS.put("EBot3", "Steve_99");
         BotManager.TARGETS.put("VoidBot1", "Steve_99");
         String msg = say(disp, cfg, "Eastboyteam", "stop attacking steve ninety nine", sent);
         yes(!BotManager.TARGETS.containsKey("EBot1") && !BotManager.TARGETS.containsKey("EBot3"), "Steve_99 attackers cleared");
         eq("Alice", BotManager.TARGETS.get("EBot2"), "EBot2 still on Alice");
         eq("Steve_99", BotManager.TARGETS.get("VoidBot1"), "other team untouched");
         yes(msg.contains("stopped attacking Steve_99"), "feedback: " + msg);
      });

      test("D3. plain 'stop attacking' / 'cease fire' clears the whole team", () -> {
         BotManager.TARGETS.clear();
         BotManager.TARGETS.put("EBot1", "Alice");
         BotManager.TARGETS.put("EBot2", "Bob");
         BotManager.TARGETS.put("VoidBot1", "Bob");
         say(disp, cfg, "Eastboyteam", "cease fire", sent);
         yes(!BotManager.TARGETS.containsKey("EBot1") && !BotManager.TARGETS.containsKey("EBot2"), "team cleared");
         eq("Bob", BotManager.TARGETS.get("VoidBot1"), "other team untouched");
      });

      test("D4. stop attacking someone they are not attacking -> says so, changes nothing", () -> {
         BotManager.TARGETS.clear();
         BotManager.TARGETS.put("EBot1", "Alice");
         String msg = say(disp, cfg, "Eastboyteam", "stop attacking bob", sent);
         eq("Alice", BotManager.TARGETS.get("EBot1"), "unchanged");
         yes(msg.contains("isn't attacking"), "feedback: " + msg);
      });

      test("D5. safety: not yourself, not own bots, not protected players, ambiguity and unknown names do nothing", () -> {
         BotManager.TARGETS.clear();
         String msg = say(disp, cfg, "Eastboyteam", "attack hongs four four four seven", sent);
         yes(BotManager.TARGETS.isEmpty() && msg.contains("won't send"), "self: " + msg);
         msg = say(disp, cfg, "Eastboyteam", "attack e bot one", sent);
         yes(BotManager.TARGETS.isEmpty() && msg.contains("member of"), "own bot: " + msg);
         msg = say(disp, cfg, "Eastboyteam", "attack zebra", sent);
         yes(BotManager.TARGETS.isEmpty() && msg.contains("couldn't find"), "unknown: " + msg);
         msg = say(disp, cfg, "Eastboyteam", "attack steve", sent);
         yes(BotManager.TARGETS.isEmpty() && msg.contains("could be"), "Steve_99 vs Stevie is ambiguous: " + msg);
         msg = say(disp, cfg, "Eastboyteam", "attack", sent);
         yes(BotManager.TARGETS.isEmpty() && msg.contains("Who should"), "no name: " + msg);
         VoiceConfig prot = DispatcherTests.config(DispatcherTests.tempDir());
         prot.setOption("protectedPlayers", "Notch, Alice");
         CommandDispatcher d2 = new CommandDispatcher(prot);
         msg = say(d2, prot, "Eastboyteam", "attack notch", sent);
         yes(BotManager.TARGETS.isEmpty() && msg.contains("protected"), "protected: " + msg);
      });

      test("D6. voiceAttack=false disables the orders", () -> {
         BotManager.TARGETS.clear();
         VoiceConfig off = DispatcherTests.config(DispatcherTests.tempDir());
         off.setOption("voiceAttack", "false");
         String msg = say(new CommandDispatcher(off), off, "Eastboyteam", "attack alice", sent);
         yes(BotManager.TARGETS.isEmpty() && msg.contains("turned off"), "off: " + msg);
      });

      test("D7. VexBot not confirming the target is reported, not silently claimed", () -> {
         BotManager.TARGETS.clear();
         BotManager.rejectSets = true;
         try {
            String msg = say(disp, cfg, "Eastboyteam", "attack alice", sent);
            yes(msg.contains("did not confirm"), "feedback: " + msg);
         } finally {
            BotManager.rejectSets = false;
         }
      });

      System.out.println();
      System.out.println("Target tests: " + passed + " passed, " + failed + " failed");
      if (failed > 0) {
         System.exit(1);
      }
   }
}
