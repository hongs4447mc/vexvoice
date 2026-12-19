package com.hongs.vexvoice;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Understands "attack Steve" / "stop attacking Steve" style speech and matches the (often badly
 * transcribed) spoken name against real player / bot names. Contains no Minecraft or VexBot types.
 *
 * <p>Spoken names are hard for a small offline speech model: "Hongs4447" arrives as
 * "hongs four four four seven", "Steve_99" as "steve ninety nine"... so the matcher turns number words
 * into digits, ignores punctuation/underscores/case, tolerates small spelling differences and finally
 * falls back to a rough sound-alike key. A name that is not clearly one player is reported as
 * ambiguous and nothing is attacked.
 */
final class TargetCommands {
   private TargetCommands() {
   }

   /** A parsed order. {@code name} is the spoken name words (may be empty). */
   record Order(boolean stop, String name) {
      /** Canonical text form, stable through {@link #parse}. */
      String canonical() {
         if (this.stop) {
            return this.name.isEmpty() ? "stop attacking" : "stop attacking " + this.name;
         }

         return this.name.isEmpty() ? "attack" : "attack " + this.name;
      }
   }

   enum Result {
      MATCH, AMBIGUOUS, NONE
   }

   /** {@code name} is set for MATCH; {@code options} lists the close names for AMBIGUOUS. */
   record Resolution(Result result, String name, boolean approximate, List<String> options) {
      static final Resolution NONE = new Resolution(Result.NONE, null, false, List.of());
   }

   private static final String ATTACK_VERBS = "(?:attack|attacks|attach|a tack|kill|hunt down|hunt|target|fight|destroy|eliminate|engage|charge|chase|focus fire on|focus on|go after|take out|take down)";
   private static final String STOP_VERBS = "(?:attacking|attack in|attack|a tacking|attacks|fighting|fight|targeting|target|hunting|hunt|killing|kill|chasing|chase)";
   private static final Pattern ATTACK = Pattern.compile("^(?:please |now |okay |ok )*(?:go |just )?" + ATTACK_VERBS + "(?: (.+))?$");
   private static final Pattern STOP_VERB = Pattern.compile("^(?:please |now |okay |ok )*(?:stop|quit|cease|end|halt|abort) " + STOP_VERBS + "(?: (.+))?$");
   private static final Pattern DONT = Pattern.compile("^(?:please |now |okay |ok )*(?:do not|don t|dont|do nt|never) " + STOP_VERBS + "(?: (.+))?$");
   private static final Pattern LEAVE_ALONE = Pattern.compile("^(?:please |now |okay |ok )*(?:leave|spare) (.+?)(?: alone)?$");
   private static final Pattern STOP_ALL = Pattern.compile("^(?:please |now |okay |ok )*(?:cease fire|ceasefire|hold fire|stand down|stop the attack|stop the fight|stop the fighting|call off the attack|call it off|abort the attack)$");
   private static final Set<String> PRONOUNS = Set.of("him", "her", "them", "it", "us", "everyone", "everybody", "all", "anyone", "anybody", "that", "that player", "this player", "the player", "player", "him alone", "her alone", "them alone");
   private static final Set<String> LEADING_FILLER = Set.of("the", "player", "bot", "a", "that", "guy", "dude", "named", "called", "user", "username");
   private static final Set<String> TRAILING_FILLER = Set.of("please", "now", "again", "okay", "ok", "thanks", "thank", "you");

   /** Parses already-normalized speech (see {@link VoiceConfig#normalize}); returns null if it is not an attack/stop order. */
   static Order parse(String normalized) {
      String text = VoiceConfig.normalize(normalized);
      if (text.isEmpty()) {
         return null;
      }

      if (STOP_ALL.matcher(text).matches()) {
         return new Order(true, "");
      }

      Matcher m = STOP_VERB.matcher(text);
      if (m.matches()) {
         return new Order(true, cleanName(m.group(1)));
      }

      m = DONT.matcher(text);
      if (m.matches()) {
         return new Order(true, cleanName(m.group(1)));
      }

      m = LEAVE_ALONE.matcher(text);
      if (m.matches()) {
         // "leave it" / "spare me" are common chatter: only "... alone" counts as an order.
         if (!text.endsWith(" alone")) {
            return null;
         }

         return new Order(true, cleanName(m.group(1)));
      }

      m = ATTACK.matcher(text);
      if (m.matches()) {
         String who = cleanName(m.group(1));
         return new Order(false, who);
      }

      return null;
   }

   /** Canonical action string for the team resolver ("attack steve", "stop attacking steve", "stop attacking") or null. */
   static String canonical(String text) {
      Order o = parse(text);
      return o == null ? null : o.canonical();
   }

   private static String cleanName(String words) {
      if (words == null) {
         return "";
      }

      List<String> t = new ArrayList<>(List.of(VoiceConfig.normalize(words).split(" ")));
      t.removeIf(String::isEmpty);
      while (!t.isEmpty() && LEADING_FILLER.contains(t.get(0)) && t.size() > 1) {
         t.remove(0);
      }

      while (t.size() > 1 && TRAILING_FILLER.contains(t.get(t.size() - 1))) {
         t.remove(t.size() - 1);
      }

      String joined = String.join(" ", t);
      if (PRONOUNS.contains(joined) || TRAILING_FILLER.contains(joined) || LEADING_FILLER.contains(joined)) {
         return "";
      }

      return joined;
   }

   // ------------------------------------------------------------------ name matching

   private static final Map<String, String> NUMBER_WORDS = new LinkedHashMap<>();
   private static final Set<String> SEPARATOR_WORDS = Set.of("underscore", "dash", "hyphen", "dot");

   static {
      String[] ones = {"zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine"};
      for (int i = 0; i < ones.length; i++) {
         NUMBER_WORDS.put(ones[i], String.valueOf(i));
      }

      NUMBER_WORDS.put("oh", "0");
      NUMBER_WORDS.put("won", "1");
      NUMBER_WORDS.put("to", "2");
      NUMBER_WORDS.put("too", "2");
      NUMBER_WORDS.put("for", "4");
      NUMBER_WORDS.put("ate", "8");
      NUMBER_WORDS.put("ten", "10");
      NUMBER_WORDS.put("eleven", "11");
      NUMBER_WORDS.put("twelve", "12");
      NUMBER_WORDS.put("thirteen", "13");
      NUMBER_WORDS.put("fourteen", "14");
      NUMBER_WORDS.put("fifteen", "15");
      NUMBER_WORDS.put("sixteen", "16");
      NUMBER_WORDS.put("seventeen", "17");
      NUMBER_WORDS.put("eighteen", "18");
      NUMBER_WORDS.put("nineteen", "19");
      NUMBER_WORDS.put("twenty", "20");
      NUMBER_WORDS.put("thirty", "30");
      NUMBER_WORDS.put("forty", "40");
      NUMBER_WORDS.put("fifty", "50");
      NUMBER_WORDS.put("sixty", "60");
      NUMBER_WORDS.put("seventy", "70");
      NUMBER_WORDS.put("eighty", "80");
      NUMBER_WORDS.put("ninety", "90");
   }

   /**
    * Spoken words -> comparison key: lower case, number words as digits, no punctuation or spaces.
    * Tens followed by a single digit are merged ("ninety nine" -> 99). "to/for/ate" only count as digits when
    * they are not the first word (so "to" at the start of a name stays a word).
    */
   static String spokenKey(String words) {
      List<String> t = new ArrayList<>();
      for (String w : VoiceConfig.normalize(words).split(" ")) {
         if (!w.isEmpty() && !SEPARATOR_WORDS.contains(w)) {
            t.add(w);
         }
      }

      StringBuilder sb = new StringBuilder();
      for (int i = 0; i < t.size(); i++) {
         String w = t.get(i);
         String n = NUMBER_WORDS.get(w);
         boolean homophone = w.equals("to") || w.equals("too") || w.equals("for") || w.equals("won") || w.equals("ate") || w.equals("oh");
         if (n == null || (homophone && i == 0)) {
            sb.append(w);
            continue;
         }

         if (n.length() == 2 && n.endsWith("0") && i + 1 < t.size()) {
            String next = NUMBER_WORDS.get(t.get(i + 1));
            if (next != null && next.length() == 1 && !next.equals("0")) {
               sb.append(Integer.parseInt(n) + Integer.parseInt(next));
               i++;
               continue;
            }
         }

         sb.append(n);
      }

      return sb.toString().replaceAll("[^\\p{L}\\p{N}]", "");
   }

   /** The same words as one plain string (no number-word conversion), for names that really contain words like "twenty". */
   static String rawKey(String words) {
      StringBuilder sb = new StringBuilder();
      for (String w : VoiceConfig.normalize(words).split(" ")) {
         if (!SEPARATOR_WORDS.contains(w)) {
            sb.append(w);
         }
      }

      return sb.toString().replaceAll("[^\\p{L}\\p{N}]", "");
   }

   /** Key for a real username: lower case, no underscores / punctuation. */
   static String nameKey(String name) {
      return name == null ? "" : name.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
   }

   /** Very rough sound-alike key: c/q->k, z->s, ph->f, drop vowels and h/w/y after the first letter, collapse repeats. */
   static String soundKey(String key) {
      String s = key.replace("ph", "f").replace("ck", "k").replace('c', 'k').replace('q', 'k').replace('z', 's').replace('x', 'k');
      StringBuilder sb = new StringBuilder();
      for (int i = 0; i < s.length(); i++) {
         char c = s.charAt(i);
         if (i > 0 && "aeiouhwy".indexOf(c) >= 0) {
            continue;
         }

         if (sb.length() > 0 && sb.charAt(sb.length() - 1) == c) {
            continue;
         }

         sb.append(c);
      }

      return sb.toString();
   }

   private static int allowed(int len) {
      if (len <= 3) {
         return 0;
      }

      if (len <= 5) {
         return 1;
      }

      return len <= 9 ? 2 : 3;
   }

   /** {tier, distance} or null. Tiers: 0 exact, 1 close spelling, 2 sound-alike, 2.5 clear prefix. */
   private static double[] score(String heard, String key) {
      if (key.equals(heard)) {
         return new double[]{0, 0};
      }

      int allow = allowed(Math.max(key.length(), heard.length()));
      if (allow > 0 && Math.abs(key.length() - heard.length()) <= allow) {
         int d = CommandDispatcher.levenshtein(heard, key);
         if (d <= allow) {
            return new double[]{1, d};
         }
      }

      if (heard.length() >= 4 && key.length() >= 4) {
         String a = soundKey(heard);
         String b = soundKey(key);
         if (a.length() >= 3 && a.equals(b)) {
            return new double[]{2, CommandDispatcher.levenshtein(heard, key)};
         }
      }

      // The model often drops the digits / suffix of a long name ("hongs" for Hongs4447). Several prefix hits tie -> ambiguous.
      if (heard.length() >= 4 && key.length() > heard.length() && key.startsWith(heard)) {
         return new double[]{2.5, 0};
      }

      return null;
   }

   /**
    * Matches spoken words against candidate usernames. Exact (ignoring case/punctuation/number words) beats a
    * small spelling difference, which beats a sound-alike. If two different names tie at the best level the result
    * is AMBIGUOUS and nothing should be attacked.
    */
   static Resolution resolve(String spokenWords, Collection<String> candidates) {
      String heardNum = spokenKey(spokenWords);
      String heardRaw = rawKey(spokenWords);
      if (heardNum.length() < 2 || candidates == null || candidates.isEmpty()) {
         return Resolution.NONE;
      }

      List<String> variants = heardNum.equals(heardRaw) ? List.of(heardNum) : List.of(heardNum, heardRaw);

      // tier 0 exact, 1 close spelling, 2 sound-alike
      Map<String, double[]> best = new LinkedHashMap<>();
      Set<String> seen = new LinkedHashSet<>();
      for (String cand : candidates) {
         if (cand == null || cand.isBlank() || !seen.add(cand.toLowerCase(Locale.ROOT))) {
            continue;
         }

         String key = nameKey(cand);
         if (key.isEmpty()) {
            continue;
         }

         double[] score = null;
         for (String heard : variants) {
            double[] one = score(heard, key);
            if (one != null && (score == null || one[0] < score[0] || (one[0] == score[0] && one[1] < score[1]))) {
               score = one;
            }
         }

         if (score != null) {
            best.put(cand, score);
         }
      }

      if (best.isEmpty()) {
         return Resolution.NONE;
      }

      double bestTier = Double.MAX_VALUE;
      double bestDist = Double.MAX_VALUE;
      for (double[] s : best.values()) {
         if (s[0] < bestTier || (s[0] == bestTier && s[1] < bestDist)) {
            bestTier = s[0];
            bestDist = s[1];
         }
      }

      // An exact name wins outright. Anything approximate is only trusted when it is the ONLY plausible player:
      // attacking the wrong person is worse than asking again.
      List<String> top = new ArrayList<>();
      if (bestTier == 0) {
         for (Map.Entry<String, double[]> e : best.entrySet()) {
            if (e.getValue()[0] == 0) {
               top.add(e.getKey());
            }
         }
      } else {
         top.addAll(best.keySet());
      }

      if (top.size() == 1) {
         return new Resolution(Result.MATCH, top.get(0), bestTier > 0, List.of());
      }

      return new Resolution(Result.AMBIGUOUS, null, true, top);
   }
}
