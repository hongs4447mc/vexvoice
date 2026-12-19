package com.hongs.vexvoice;

import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;

/**
 * Differential test: runs the ORIGINAL 0.1.7 jar's team-name matcher and the new one on the same
 * phrases and reports any difference. Proves explicit-team parsing was not changed by 0.1.6.
 */
public final class RegressionTests {
   public static void main(String[] args) throws Exception {
      Path oldJar = Path.of(System.getProperty("old.jar"));
      String voicechat = System.getProperty("java.class.path");
      List<URL> urls = new ArrayList<>();
      for (String part : voicechat.split(java.io.File.pathSeparator)) {
         if (part.endsWith("voicechat.jar")) {
            urls.add(Path.of(part).toUri().toURL());
         }
      }
      URLClassLoader api = new URLClassLoader(urls.toArray(new URL[0]), ClassLoader.getPlatformClassLoader());
      URLClassLoader old = new URLClassLoader(new URL[]{oldJar.toUri().toURL()}, api);
      Class<?> oldCfgC = old.loadClass("com.hongs.vexvoice.VoiceConfig");
      Class<?> oldDispC = old.loadClass("com.hongs.vexvoice.CommandDispatcher");
      Method oldLoad = oldCfgC.getDeclaredMethod("load", Path.class);
      oldLoad.setAccessible(true);
      Object oldCfg = oldLoad.invoke(null, Files.createTempDirectory("old"));
      Method oldMatch = oldDispC.getDeclaredMethod("matchTeam", Set.class, String.class, oldCfgC);
      oldMatch.setAccessible(true);
      Method oldCanon = oldDispC.getDeclaredMethod("canonicalAction", String.class);
      oldCanon.setAccessible(true);
      VoiceConfig newCfg = VoiceConfig.load(Files.createTempDirectory("new"));
      java.util.logging.Logger.getLogger("VexVoice").setLevel(Level.OFF);

      Set<String> teams = DispatcherTests.TEAMS;
      String[] names = {"Eastboyteam", "eastboy team", "east boy team", "eastboy teem", "boys", "boy", "Void", "void", "boyd", "Bandit", "bandid", "crow", "crowe", "null", "teanfriendly", "team friendly", "nether", "nether kingdom", "nether_kingdom", "practice bots", "practicebots", "practise bots", "eastboyteamrom", "eastboyteamro", "avoid", ""};
      String[] actions = {"follow me", "follow", "retreat", "stop", "fall back", "hold position", "regroup", "set base here", "go to the water elevator", "move to base", "please follow me", "follow me now", "dance", "", "come here", "get out"};
      int total = 0;
      List<String> diffs = new ArrayList<>();
      for (String n : names) {
         for (String a : actions) {
            for (String phrase : new String[]{(n + " " + a).trim(), n + ", " + a + ".", (a + " " + n).trim(), "hey vexbot " + (n + " " + a).trim()}) {
               total++;
               String o = fmtOld(oldMatch.invoke(null, new LinkedHashSet<>(teams), phrase, oldCfg));
               String w = fmtNew(CommandDispatcher.matchTeam(new LinkedHashSet<>(teams), phrase, newCfg));
               if (!o.equals(w)) {
                  diffs.add("'" + phrase + "': 0.1.7=" + o + "  0.1.6=" + w);
               }
            }
         }
      }
      int canonTotal = 0;
      List<String> canonDiffs = new ArrayList<>();
      for (String a : actions) {
         for (String p : new String[]{a, "please " + a, a + " please", "go to the " + a}) {
            canonTotal++;
            Object o = oldCanon.invoke(null, p);
            Object w = CommandDispatcher.canonicalAction(p);
            if (!java.util.Objects.equals(o, w)) {
               canonDiffs.add("'" + p + "': 0.1.7=" + o + " 0.1.6=" + w);
            }
         }
      }
      System.out.println("Team matcher compared on " + total + " phrases: " + diffs.size() + " differences");
      diffs.forEach(d -> System.out.println("   DIFF " + d));
      System.out.println("Action normalizer compared on " + canonTotal + " phrases: " + canonDiffs.size() + " differences");
      canonDiffs.forEach(d -> System.out.println("   DIFF " + d));
      if (!diffs.isEmpty()) {
         System.exit(1);
      }
   }

   static String fmtOld(Object result) throws Exception {
      Method mm = result.getClass().getMethod("match");
      mm.setAccessible(true);
      Method am = result.getClass().getMethod("ambiguous");
      am.setAccessible(true);
      Object m = mm.invoke(result);
      List<?> amb = (List<?>) am.invoke(result);
      if (m == null) {
         return "none" + (amb.isEmpty() ? "" : " ambiguous=" + amb);
      }
      Method t = m.getClass().getMethod("teamName");
      Method a = m.getClass().getMethod("action");
      t.setAccessible(true);
      a.setAccessible(true);
      return t.invoke(m) + "|" + a.invoke(m);
   }

   static String fmtNew(CommandDispatcher.MatchResult r) {
      if (r.match() == null) {
         return "none" + (r.ambiguous().isEmpty() ? "" : " ambiguous=" + r.ambiguous());
      }
      return r.match().teamName() + "|" + r.match().action();
   }
}
