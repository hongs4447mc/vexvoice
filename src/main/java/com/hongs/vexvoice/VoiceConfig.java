package com.hongs.vexvoice;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

final class VoiceConfig {
   private final Path directory;
   private final Path file;
   private final Properties properties = new Properties();

   private VoiceConfig(Path var1) {
      this.directory = var1;
      this.file = var1.resolve("vexvoice.properties");
   }

   static VoiceConfig load(Path var0) {
      VoiceConfig var1 = new VoiceConfig(var0);

      try {
         Files.createDirectories(var0);
         if (Files.isRegularFile(var1.file)) {
            try (InputStream var2 = Files.newInputStream(var1.file)) {
               var1.properties.load(var2);
            }
         } else {
            var1.writeDefaults();
         }

         var1.fillDefaults();
         var1.save();
      } catch (IOException var7) {
         VexVoicePlugin.LOGGER.warning("Could not load VexVoice config: " + var7.getMessage());
      }

      return var1;
   }

   private void writeDefaults() {
      this.properties.setProperty("requireOperator", "true");
      this.properties.setProperty("allowedPlayers", "");
      this.properties.setProperty("wakeWord", "");
      this.properties.setProperty("retreatDistance", "48");
      this.properties.setProperty("aliases.eastboyteam", "boys,boy");
      this.properties.setProperty("aliases.nether_kingdom", "nether");
      this.properties
         .setProperty("description", "Manage per-team voice leaders with /vexbot team <team> leaders <player>. Empty leader lists deny all voice control.");
   }

   private void fillDefaults() {
      this.properties.putIfAbsent("requireOperator", "true");
      this.properties.putIfAbsent("allowedPlayers", "");
      this.properties.putIfAbsent("wakeWord", "");
      this.properties.putIfAbsent("retreatDistance", "48");
      this.properties.putIfAbsent("aliases.eastboyteam", "boys,boy");
      this.properties.putIfAbsent("aliases.nether_kingdom", "nether");
      this.properties.putIfAbsent("fuzzyTeamMatching", "true");
      this.properties.putIfAbsent("feedback", "true");
      this.properties.putIfAbsent("pendingTimeoutSeconds", "20");
      this.properties.putIfAbsent("voiceAttack", "true");
      this.properties.putIfAbsent("protectedPlayers", "");
      this.properties.putIfAbsent("attackCommand", "");
      this.properties.putIfAbsent("stopAttackCommand", "");
   }

   /** Master switch for "attack <player>" / "stop attacking <player>" voice orders. */
   boolean voiceAttack() {
      return Boolean.parseBoolean(this.properties.getProperty("voiceAttack", "true"));
   }

   /** Players (lower-case) that voice orders may never target. */
   Set<String> protectedPlayers() {
      LinkedHashSet<String> out = new LinkedHashSet<>();
      for (String s : this.properties.getProperty("protectedPlayers", "").split(",")) {
         if (!s.isBlank()) {
            out.add(s.trim().toLowerCase(Locale.ROOT));
         }
      }

      return out;
   }

   /** Optional server-command template used instead of VexBot's Java API. Placeholders: {bot} {team} {target}. Blank = use the API. */
   String attackCommand() {
      return this.properties.getProperty("attackCommand", "").trim();
   }

   String stopAttackCommand() {
      return this.properties.getProperty("stopAttackCommand", "").trim();
   }

   /** Sets one option in memory (used by tests; call {@link #save()} to persist). */
   void setOption(String key, String value) {
      this.properties.setProperty(key, value);
   }

   boolean fuzzyTeamMatching() {
      return Boolean.parseBoolean(this.properties.getProperty("fuzzyTeamMatching", "true"));
   }

   boolean feedback() {
      return Boolean.parseBoolean(this.properties.getProperty("feedback", "true"));
   }

   synchronized void save() {
      try {
         Files.createDirectories(this.directory);
         Path tmp = this.directory.resolve("vexvoice.properties.tmp");

         try (OutputStream out = Files.newOutputStream(tmp)) {
            this.properties.store(out, "VexVoice Commander - VexBot + Simple Voice Chat");
         }

         try {
            Files.move(tmp, this.file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
         } catch (IOException atomicFailed) {
            Files.move(tmp, this.file, StandardCopyOption.REPLACE_EXISTING);
         }
      } catch (IOException e) {
         VexVoicePlugin.LOGGER.warning("Could not save VexVoice config: " + e.getMessage());
      }
   }

   /** Seconds a "which team?" question stays open (5-120). */
   long pendingTimeoutMillis() {
      try {
         long seconds = Long.parseLong(this.properties.getProperty("pendingTimeoutSeconds", "20").trim());
         return Math.max(5L, Math.min(120L, seconds)) * 1000L;
      } catch (NumberFormatException e) {
         return 20000L;
      }
   }

   boolean requireOperator() {
      return Boolean.parseBoolean(this.properties.getProperty("requireOperator", "true"));
   }

   Set<String> allowedPlayers() {
      LinkedHashSet var1 = new LinkedHashSet();

      for (String var5 : this.properties.getProperty("allowedPlayers", "").split(",")) {
         if (!var5.isBlank()) {
            var1.add(var5.trim().toLowerCase(Locale.ROOT));
         }
      }

      return var1;
   }

   synchronized Set<String> teamLeaders(String var1) {
      LinkedHashSet var2 = new LinkedHashSet();
      String var3 = "leaders." + slug(var1);

      for (String var7 : this.properties.getProperty(var3, "").split(",")) {
         String var8 = var7.trim();
         if (!var8.isBlank()) {
            var2.add(var8);
         }
      }

      return var2;
   }

   synchronized boolean isTeamLeader(String team, String name) {
      return this.isTeamLeader(team, name, null);
   }

   /**
    * True when the player is on the team's leader list. When a leader entry has been bound to a
    * UUID, only that UUID matches (so a different account that later takes over a freed username
    * is NOT a leader, and a renamed leader still is). Unbound legacy entries match by name.
    */
   synchronized boolean isTeamLeader(String team, String name, UUID id) {
      if (team == null) {
         return false;
      }

      for (String entry : this.teamLeaders(team)) {
         UUID bound = this.boundId(team, entry);
         if (bound != null && id != null) {
            if (bound.equals(id)) {
               return true;
            }
         } else if (name != null && !name.isBlank() && entry.equalsIgnoreCase(name.trim())) {
            if (bound == null) {
               return true;
            }
            // Bound entry but caller has no UUID: fall back to name only (never happens for live players).
            return true;
         }
      }

      return false;
   }

   synchronized boolean isLeaderOfAnyTeam(String name) {
      return this.isLeaderOfAnyTeam(name, null);
   }

   synchronized boolean isLeaderOfAnyTeam(String name, UUID id) {
      for (String key : this.properties.stringPropertyNames()) {
         if (key.startsWith("leaders.")) {
            String team = key.substring("leaders.".length());
            if (this.isTeamLeader(team, name, id)) {
               return true;
            }
         }
      }

      return false;
   }

   /**
    * Called when a live player speaks. Binds unbound name entries to the player's UUID and follows
    * username changes for entries already bound to this UUID. Returns true if anything changed.
    */
   synchronized boolean learnPlayer(String name, UUID id) {
      if (id == null || name == null || name.isBlank() || !isValidPlayerName(name)) {
         return false;
      }

      boolean changed = false;
      for (String key : new java.util.ArrayList<>(this.properties.stringPropertyNames())) {
         if (!key.startsWith("leaders.")) {
            continue;
         }

         String team = key.substring("leaders.".length());
         Set<String> entries = this.teamLeaders(team);
         Set<String> updated = new LinkedHashSet<>();
         boolean teamChanged = false;
         for (String entry : entries) {
            UUID bound = this.boundId(team, entry);
            if (bound == null && entry.equalsIgnoreCase(name.trim())) {
               this.properties.setProperty(idKey(team, entry), id.toString());
               updated.add(entry);
               teamChanged = true;
            } else if (bound != null && bound.equals(id) && !entry.equals(name.trim())) {
               this.properties.remove(idKey(team, entry));
               this.properties.setProperty(idKey(team, name.trim()), id.toString());
               updated.add(name.trim());
               teamChanged = true;
            } else {
               updated.add(entry);
            }
         }

         if (teamChanged) {
            this.properties.setProperty(key, String.join(",", updated));
            changed = true;
         }
      }

      if (changed) {
         this.save();
      }

      return changed;
   }

   private UUID boundId(String team, String entry) {
      String value = this.properties.getProperty(idKey(team, entry));
      if (value == null || value.isBlank()) {
         return null;
      }

      try {
         return UUID.fromString(value.trim());
      } catch (IllegalArgumentException e) {
         return null;
      }
   }

   private static String idKey(String team, String entry) {
      return "leaderid." + slug(team) + "." + entry.trim().toLowerCase(Locale.ROOT);
   }

   private void dropBindings(String team, Set<String> keep) {
      String prefix = "leaderid." + slug(team) + ".";
      for (String key : new java.util.ArrayList<>(this.properties.stringPropertyNames())) {
         if (key.startsWith(prefix)) {
            String entry = key.substring(prefix.length());
            boolean kept = false;
            for (String k : keep) {
               if (k.equalsIgnoreCase(entry)) {
                  kept = true;
                  break;
               }
            }

            if (!kept) {
               this.properties.remove(key);
            }
         }
      }
   }

   synchronized void setTeamLeaders(String team, Set<String> names) {
      String key = "leaders." + slug(team);
      LinkedHashSet<String> clean = new LinkedHashSet<>();
      if (names != null) {
         for (String n : names) {
            if (isValidPlayerName(n)) {
               boolean dup = false;
               for (String c : clean) {
                  if (c.equalsIgnoreCase(n.trim())) {
                     dup = true;
                     break;
                  }
               }

               if (!dup) {
                  clean.add(n.trim());
               }
            }
         }
      }

      this.properties.setProperty(key, String.join(",", clean));
      this.dropBindings(team, clean);
      this.save();
   }

   synchronized boolean addTeamLeader(String team, String name) {
      if (!isValidPlayerName(name)) {
         return false;
      }

      Set<String> current = this.teamLeaders(team);
      for (String existing : current) {
         if (existing.equalsIgnoreCase(name.trim())) {
            return false;
         }
      }

      current.add(name.trim());
      this.setTeamLeaders(team, current);
      return true;
   }

   synchronized boolean removeTeamLeader(String team, String name) {
      if (name == null || name.isBlank()) {
         return false;
      }

      Set<String> current = this.teamLeaders(team);
      boolean removed = current.removeIf(e -> e.equalsIgnoreCase(name.trim()));
      if (removed) {
         this.setTeamLeaders(team, current);
      }

      return removed;
   }

   synchronized void clearTeamLeaders(String team) {
      this.properties.setProperty("leaders." + slug(team), "");
      this.dropBindings(team, Set.of());
      this.save();
   }

   private static boolean isValidPlayerName(String var0) {
      return var0 != null && var0.trim().matches("[A-Za-z0-9_]{1,16}");
   }

   String wakeWord() {
      return this.properties.getProperty("wakeWord", "").trim();
   }

   Set<String> teamAliases(String var1) {
      LinkedHashSet var2 = new LinkedHashSet();
      String var3 = "aliases." + slug(var1);

      for (String var7 : this.properties.getProperty(var3, "").split(",")) {
         String var8 = normalize(var7);
         if (!var8.isBlank()) {
            var2.add(var8);
         }
      }

      return var2;
   }

   double retreatDistance() {
      try {
         double var1 = Double.parseDouble(this.properties.getProperty("retreatDistance", "48"));
         return Math.max(16.0, Math.min(160.0, var1));
      } catch (NumberFormatException var3) {
         return 48.0;
      }
   }

   synchronized VoiceConfig.SavedPoint getLocation(String var1) {
      return this.getPoint("location." + slug(var1));
   }

   synchronized void setLocation(String var1, VoiceConfig.SavedPoint var2) {
      this.setPoint("location." + slug(var1), var2);
   }

   synchronized VoiceConfig.SavedPoint getBase(String var1) {
      return this.getPoint("base." + slug(var1));
   }

   synchronized void setBase(String var1, VoiceConfig.SavedPoint var2) {
      this.setPoint("base." + slug(var1), var2);
   }

   private VoiceConfig.SavedPoint getPoint(String var1) {
      String var2 = this.properties.getProperty(var1);
      if (var2 == null) {
         return null;
      }

      try {
         String[] var3 = var2.split("\\|", 2);
         String[] var4 = var3[0].split(",");
         return var4.length != 3
            ? null
            : new VoiceConfig.SavedPoint(Double.parseDouble(var4[0]), Double.parseDouble(var4[1]), Double.parseDouble(var4[2]), var3.length > 1 ? var3[1] : "");
      } catch (RuntimeException var5) {
         return null;
      }
   }

   private synchronized void setPoint(String var1, VoiceConfig.SavedPoint var2) {
      this.properties.setProperty(var1, var2.x + "," + var2.y + "," + var2.z + "|" + var2.dimension);
      this.save();
   }

   static String normalize(String var0) {
      return var0 == null ? "" : var0.toLowerCase(Locale.ROOT).replace('_', ' ').replaceAll("[^\\p{L}\\p{N} ]", " ").replaceAll("\\s+", " ").trim();
   }

   static String slug(String var0) {
      return normalize(var0).replace(' ', '_');
   }

   record SavedPoint(double x, double y, double z, String dimension) {
   }
}
