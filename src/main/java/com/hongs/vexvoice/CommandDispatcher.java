package com.hongs.vexvoice;

import de.maxhenkel.voicechat.api.Position;
import de.maxhenkel.voicechat.api.ServerPlayer;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

final class CommandDispatcher {
   private static final String TEAM_MANAGER = "vexbot.team.TeamManager";
   private static final String BOT_MANAGER = "vexbot.bot.BotManager";
   private static final String TEAM_MARCH = "vexbot.march.TeamMarch";
   private static final ScheduledExecutorService RETREAT_SCHEDULER = Executors.newSingleThreadScheduledExecutor(var0 -> {
      Thread var1 = new Thread(var0, "VexVoice-Retreat-Scan");
      var1.setDaemon(true);
      return var1;
   });
   private final VoiceConfig config;
   private static final String[] GENERIC_TEAM_SUFFIXES = new String[]{
      "teams", "team", "squad", "bots", "bot", "kingdom", "clan", "army", "crew", "gang", "guild"
   };
   private static final int MAX_TEAM_WORDS = 10;
   private final TeamResolver resolver;

   static String[] GENERIC_TEAM_SUFFIXES_VIEW() {
      return GENERIC_TEAM_SUFFIXES.clone();
   }

   CommandDispatcher(VoiceConfig var1) {
      this.config = var1;
      this.resolver = new TeamResolver(var1);
   }

   TeamResolver resolver() {
      return this.resolver;
   }

   /** Forget any pending team question when a player leaves. */
   void forget(UUID id) {
      this.resolver.forget(id);
   }

   boolean mayListen(ServerPlayer sp) {
      if (sp != null && sp.getPlayer() != null) {
         Object player = sp.getPlayer();
         String name = playerName(player);
         return !this.config.requireOperator()
            || this.config.allowedPlayers().contains(name.toLowerCase(Locale.ROOT))
            || this.config.isLeaderOfAnyTeam(name, sp.getUuid());
      } else {
         return false;
      }
   }

   /** Binds leader entries to the speaking player's UUID (first time) and follows renames. */
   void learn(ServerPlayer sp) {
      try {
         if (sp != null && sp.getPlayer() != null && sp.getUuid() != null) {
            if (this.config.learnPlayer(playerName(sp.getPlayer()), sp.getUuid())) {
               VexVoicePlugin.LOGGER.info("Linked voice-leader entry to the UUID of " + playerName(sp.getPlayer()) + " (" + sp.getUuid() + ").");
            }
         }
      } catch (Throwable t) {
         VexVoicePlugin.LOGGER.log(Level.FINE, "Could not link leader to UUID", t);
      }
   }

   /** One-time in-game explanation for a player whose audio is not being processed. */
   void notifyNotLeader(ServerPlayer sp) {
      try {
         Object player = sp.getPlayer();
         if (player == null) {
            return;
         }

         Object level = safeInvoke(sp.getServerLevel(), "getServerLevel");
         Object server = level == null ? null : safeInvoke(level, "getServer");
         if (server == null) {
            server = findServer(player, level);
         }

         if (server != null) {
            invokeExecute(server, () -> tell(player, "VexVoice: You are not a voice leader of any VexBot team, so your voice is not being processed. Ask a server operator to run /vexbot team <team> leaders " + playerName(player)));
         }
      } catch (Throwable t) {
         VexVoicePlugin.LOGGER.log(Level.FINE, "Could not notify non-leader", t);
      }
   }

   void accept(ServerPlayer sp, String heard) {
      if (heard == null || heard.isBlank() || sp == null) {
         return;
      }

      Object player = sp.getPlayer();
      if (player == null) {
         return;
      }

      Object level = safeInvoke(sp.getServerLevel(), "getServerLevel");
      Object server = level == null ? null : safeInvoke(level, "getServer");
      if (server == null) {
         server = findServer(player, level);
      }

      if (server == null) {
         VexVoicePlugin.LOGGER.warning("Could not locate MinecraftServer for voice command.");
         return;
      }

      Object srv = server;
      UUID uuid = sp.getUuid();
      Runnable task = () -> {
         String name = playerName(player);
         try {
            if (!this.mayListen(sp)) {
               VexVoicePlugin.LOGGER.info("Ignored voice command audio from unauthorized listener " + name);
               tell(player, "VexVoice: You are not a voice leader of any VexBot team.");
               return;
            }

            this.config.learnPlayer(name, uuid);
            this.process(srv, player, sp.getPosition(), uuid, name, heard);
         } catch (Throwable t) {
            VexVoicePlugin.LOGGER.log(Level.WARNING, "Could not execute VexVoice command from " + name + ": " + heard, t);
            tell(player, "VexVoice: Command failed. Check the server log.");
         }
      };
      if (!invokeExecute(server, task)) {
         VexVoicePlugin.LOGGER.warning("Could not schedule VexVoice command on the Minecraft server thread.");
      }
   }

   private void process(Object server, Object player, Position pos, UUID uuid, String name, String raw) throws Exception {
      String text = VoiceConfig.normalize(raw);
      String wake = VoiceConfig.normalize(this.config.wakeWord());
      if (!wake.isEmpty()) {
         if (!text.equals(wake) && !text.startsWith(wake + " ")) {
            return;
         }

         text = text.equals(wake) ? "" : text.substring(wake.length()).trim();
      } else {
         for (String prefix : List.of("hey vexbot ", "okay vexbot ", "vexbot ")) {
            if (text.startsWith(prefix)) {
               text = text.substring(prefix.length()).trim();
               break;
            }
         }
      }

      if (text.isBlank()) {
         return;
      }

      Set<String> teams = this.getTeamNames();
      VexVoicePlugin.LOGGER.info("Voice command from " + name + " (" + uuid + "): '" + raw.trim() + "'");
      List<String> led = this.resolver.ledTeams(name, uuid, teams);
      if (text.startsWith("save ") && text.endsWith(" here")) {
         if (led.isEmpty()) {
            tell(player, "VexVoice: You are not a voice leader of any VexBot team.");
            return;
         }

         String location = text.substring(5, text.length() - 5).trim();
         if (!location.isBlank()) {
            this.config.setLocation(location, currentPoint(pos, player));
            tell(player, "VexVoice: Saved location " + location + ".");
         }

         return;
      }

      if (text.equals("all teams follow me") || text.equals("all kingdoms follow me") || text.equals("everyone follow me")) {
         int ordered = 0;
         int skipped = 0;
         for (String team : teams) {
            if (!led.contains(team)) {
               skipped++;
            } else {
               Object teamObj = this.getTeam(team);
               if (teamObj != null) {
                  this.follow(teamObj, team, name);
                  ordered++;
               }
            }
         }

         VexVoicePlugin.LOGGER.info("All-teams follow from " + name + ": ordered " + ordered + ", skipped " + skipped + ".");
         if (ordered == 0) {
            tell(player, "VexVoice: You are not a voice leader of any VexBot team.");
         } else {
            tell(player, "VexVoice: Ordered " + ordered + " team(s) you lead to follow you" + (skipped > 0 ? ". Other teams were skipped because you are not their leader." : "."));
         }

         return;
      }

      TeamResolver.Decision d = this.resolver.decide(uuid, name, text, teams);
      switch (d.kind()) {
         case EXECUTE:
            this.execute(server, player, pos, name, d, raw);
            break;
         case ASK:
            tell(player, "VexVoice: Which team do you want to command? " + joinChoices(d.teams()) + "? (Order: " + d.action() + ". Say cancel to drop it.)");
            break;
         case REPROMPT:
            tell(player, "VexVoice: I didn't catch the team. Which one: " + joinChoices(d.teams()) + "? (Say cancel to drop the order.)");
            break;
         case CANCELLED:
            tell(player, "VexVoice: Order cancelled. No team was commanded.");
            break;
         case TIMED_OUT:
            tell(player, "VexVoice: That question timed out and nothing was executed. Say the order again, for example 'follow me'.");
            break;
         case DENY_NOT_LEADER:
            tell(player, "VexVoice: You are not a voice leader of any VexBot team. Ask a server operator to run /vexbot team <team> leaders " + name + ".");
            break;
         case DENY_TEAM:
            tell(player, "VexVoice: I heard \"" + raw.trim() + "\" for " + d.team() + ", but you are not a voice leader for it. Ask a server operator to run /vexbot team " + d.team() + " leaders " + name + ".");
            break;
         case AMBIGUOUS:
            tell(player, "VexVoice: I heard \"" + raw.trim() + "\" but I'm not sure which team you meant" + (d.teams().isEmpty() ? "" : " (close to: " + String.join(", ", d.teams()) + ")") + ". No order was run. Please say the team name again.");
            break;
         case UNKNOWN:
            VexVoicePlugin.LOGGER.info("Heard speech but found no matching VexBot team command: '" + raw.trim() + "'. Registered teams: " + teams);
            tell(player, "VexVoice: I heard \"" + raw.trim() + "\" but couldn't match it to a team order. Try 'follow me', 'retreat', 'stop' or 'attack <player>', or say a team name first.");
            break;
         case IGNORED:
         default:
            VexVoicePlugin.LOGGER.info("Ignored speech from " + name + ": '" + raw.trim() + "' (not an order for any team they lead).");
      }
   }

   private static String joinChoices(List<String> teams) {
      if (teams.isEmpty()) {
         return "";
      }

      if (teams.size() == 1) {
         return teams.get(0);
      }

      if (teams.size() == 2) {
         return teams.get(0) + " or " + teams.get(1);
      }

      return String.join(", ", teams.subList(0, teams.size() - 1)) + ", or " + teams.get(teams.size() - 1);
   }

   private void execute(Object server, Object player, Position pos, String name, TeamResolver.Decision d, String raw) throws Exception {
      String team = d.team();
      String action = d.action();
      Object teamObj = this.getTeam(team);
      if (teamObj == null) {
         VexVoicePlugin.LOGGER.warning("Team '" + team + "' is not registered in VexBot any more.");
         tell(player, "VexVoice: I couldn't find the VexBot team " + team + ".");
         return;
      }

      VexVoicePlugin.LOGGER.info("Permission granted: " + name + " leads " + team + "; executing '" + action + "'.");
      if (d.approximate()) {
         VexVoicePlugin.LOGGER.info("Close team-name match: heard '" + d.heardName() + "' -> " + team + " (" + action + ") from " + name + ".");
      }

      if (this.config.feedback()) {
         String note = d.inferred() ? " (your team)" : (d.approximate() ? " (close match for \"" + d.heardName() + "\")" : "");
         tell(player, "VexVoice heard: \"" + raw.trim() + "\" -> " + team + note + ": " + action);
      }

      if (action.equals("set base here") || action.equals("set home here") || action.equals("make this base")) {
         this.config.setBase(team, currentPoint(pos, player));
         tell(player, "VexVoice: Saved the retreat base for " + team + ".");
      } else if (action.equals("follow") || action.equals("follow me") || action.equals("follow me now")) {
         this.follow(teamObj, team, name);
         tell(player, "VexVoice: " + team + " is following you.");
      } else if (action.equals("retreat") || action.equals("fall back") || action.equals("withdraw") || action.equals("escape") || action.equals("get out")) {
         this.retreat(server, player, pos, name, teamObj, team);
      } else if (action.equals("stop") || action.equals("hold") || action.equals("hold position")) {
         this.stop(teamObj, team);
         tell(player, "VexVoice: " + team + " has been ordered to stop.");
      } else if (TargetCommands.parse(action) != null) {
         this.targetOrder(server, player, name, teamObj, team, TargetCommands.parse(action));
      } else {
         String destination = null;
         if (action.startsWith("go to ")) {
            destination = action.substring(6).trim();
         } else if (action.startsWith("goto ")) {
            destination = action.substring(5).trim();
         } else if (action.startsWith("move to ")) {
            destination = action.substring(8).trim();
         }

         if (destination != null) {
            if (destination.startsWith("the ")) {
               destination = destination.substring(4).trim();
            }

            VoiceConfig.SavedPoint point = this.config.getLocation(destination);
            if (point == null) {
               tell(player, "VexVoice: No saved location named " + destination + ". Say 'VexBot save " + destination + " here' while standing there.");
            } else if (!sameDimension(point, player)) {
               tell(player, "VexVoice: That saved location is in a different dimension.");
            } else {
               this.march(teamObj, team, point, name);
               tell(player, "VexVoice: " + team + " is moving to " + destination + ".");
            }
         } else if (action.equals("regroup")) {
            this.follow(teamObj, team, name);
            tell(player, "VexVoice: " + team + " is regrouping on you.");
         } else {
            VexVoicePlugin.LOGGER.info("Recognized team '" + team + "' but did not understand action: '" + action + "'.");
            tell(player, "VexVoice: I heard " + team + ", but didn't understand that order. Try follow me, retreat, stop, attack <player>, stop attacking <player>, or go to a saved location.");
         }
      }
   }

   // ------------------------------------------------------------------ attack / stop attacking

   private static final List<String> SETTER_NAMES = List.of("setAttackTarget", "attackPlayer", "attack", "startAttack", "setTarget", "targetPlayer", "setCombatTarget", "assignTarget");
   private static final List<String> CLEAR_NAMES = List.of("clearAttackTarget", "stopAttacking", "stopAttack", "clearTarget", "removeAttackTarget", "cancelAttack", "resetAttackTarget", "resetTarget", "unsetAttackTarget");
   private static final java.util.regex.Pattern SAFE_COMMAND_ARG = java.util.regex.Pattern.compile("[A-Za-z0-9_.\\-]{1,40}");

   void targetOrder(Object server, Object player, String speaker, Object teamObj, String team, TargetCommands.Order order) throws Exception {
      if (!this.config.voiceAttack()) {
         tell(player, "VexVoice: Voice attack orders are turned off (voiceAttack=false in the config).");
         return;
      }

      List<String> bots = botNamesOf(teamObj);
      if (bots.isEmpty()) {
         tell(player, "VexVoice: " + team + " has no bots to command.");
         return;
      }

      Class<?> botManager = Class.forName(BOT_MANAGER);
      if (order.stop()) {
         this.stopAttacking(server, player, team, bots, botManager, order);
      } else {
         this.startAttacking(server, player, speaker, team, bots, botManager, order);
      }
   }

   private void startAttacking(Object server, Object player, String speaker, String team, List<String> bots, Class<?> botManager, TargetCommands.Order order) {
      if (order.name().isEmpty()) {
         tell(player, "VexVoice: Who should " + team + " attack? Say 'attack <player name>'.");
         return;
      }

      LinkedHashSet<String> candidates = new LinkedHashSet<>(onlineNames(server));
      boolean sawPlayers = !candidates.isEmpty();
      candidates.addAll(this.allBotNames());
      if (!sawPlayers) {
         VexVoicePlugin.LOGGER.warning("Could not read the online player list from the server; attack-by-name can only match VexBot bots.");
      }

      TargetCommands.Resolution r = TargetCommands.resolve(order.name(), candidates);
      if (r.result() == TargetCommands.Result.NONE) {
         VexVoicePlugin.LOGGER.info("Attack order: no player or bot matched '" + order.name() + "'. Candidates: " + candidates);
         tell(player, "VexVoice: I couldn't find a player or bot called \"" + order.name() + "\". Say the name again, a bit slower.");
         return;
      }

      if (r.result() == TargetCommands.Result.AMBIGUOUS) {
         VexVoicePlugin.LOGGER.info("Attack order: '" + order.name() + "' is ambiguous: " + r.options() + ". Nothing was attacked.");
         tell(player, "VexVoice: \"" + order.name() + "\" could be " + joinChoices(r.options()) + ". Nothing was attacked - say the full name again.");
         return;
      }

      String target = r.name();
      if (target.equalsIgnoreCase(speaker)) {
         tell(player, "VexVoice: I won't send " + team + " after you.");
         return;
      }

      for (String bot : bots) {
         if (bot.equalsIgnoreCase(target)) {
            tell(player, "VexVoice: " + target + " is a member of " + team + ", so I won't attack them.");
            return;
         }
      }

      if (this.config.protectedPlayers().contains(target.toLowerCase(Locale.ROOT))) {
         VexVoicePlugin.LOGGER.info(speaker + " tried to order " + team + " to attack protected player " + target + ".");
         tell(player, "VexVoice: " + target + " is protected and cannot be targeted by voice orders.");
         return;
      }

      int ok = 0;
      int unverified = 0;
      String failure = null;
      for (String bot : bots) {
         try {
            boolean verified = this.setTarget(server, botManager, team, bot, target);
            ok++;
            if (!verified) {
               unverified++;
            }
         } catch (Throwable t) {
            Throwable cause = t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null ? t.getCause() : t;
            failure = String.valueOf(cause.getMessage());
            VexVoicePlugin.LOGGER.log(Level.WARNING, "Could not order bot " + bot + " to attack " + target, cause);
            break;
         }
      }

      if (failure != null) {
         tell(player, "VexVoice: I couldn't give the attack order to VexBot. Check the server log (it lists VexBot's attack methods); you can also set attackCommand in vexvoice.properties.");
         return;
      }

      VexVoicePlugin.LOGGER.info(speaker + " ordered " + team + " (" + ok + " bots) to attack " + target + (r.approximate() ? " (heard '" + order.name() + "')" : "") + ".");
      String heard = r.approximate() ? " (heard \"" + order.name() + "\")" : "";
      tell(player, "VexVoice: " + team + " is now attacking " + target + heard + "." + (unverified > 0 ? " VexBot did not confirm the target for " + unverified + " bot(s) - check they are in combat mode." : ""));
   }

   private void stopAttacking(Object server, Object player, String team, List<String> bots, Class<?> botManager, TargetCommands.Order order) {
      Map<String, String> current = new LinkedHashMap<>();
      for (String bot : bots) {
         String t = currentTarget(botManager, bot);
         if (t != null) {
            current.put(bot, t);
         }
      }

      List<String> toClear = new ArrayList<>(bots);
      String label = "everyone";
      if (!order.name().isEmpty()) {
         LinkedHashSet<String> targets = new LinkedHashSet<>(current.values());
         TargetCommands.Resolution r = TargetCommands.resolve(order.name(), targets);
         if (r.result() == TargetCommands.Result.AMBIGUOUS) {
            tell(player, "VexVoice: \"" + order.name() + "\" could be " + joinChoices(r.options()) + ". Nothing was changed - say the full name again.");
            return;
         }

         if (r.result() == TargetCommands.Result.NONE) {
            tell(player, "VexVoice: " + team + " isn't attacking anyone called \"" + order.name() + "\"" + (targets.isEmpty() ? "." : " (current targets: " + String.join(", ", targets) + ")."));
            return;
         }

         label = r.name();
         toClear.clear();
         for (Map.Entry<String, String> e : current.entrySet()) {
            if (e.getValue().equalsIgnoreCase(r.name())) {
               toClear.add(e.getKey());
            }
         }
      }

      int cleared = 0;
      for (String bot : toClear) {
         try {
            this.clearTarget(server, botManager, team, bot);
            cleared++;
         } catch (Throwable t) {
            Throwable cause = t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null ? t.getCause() : t;
            VexVoicePlugin.LOGGER.log(Level.WARNING, "Could not clear the attack target of bot " + bot, cause);
            tell(player, "VexVoice: I couldn't clear the attack target in VexBot. Check the server log, or set stopAttackCommand in vexvoice.properties.");
            return;
         }
      }

      VexVoicePlugin.LOGGER.info(team + ": stopped attacking " + label + " (" + cleared + " bots cleared).");
      tell(player, "VexVoice: " + team + " stopped attacking " + (order.name().isEmpty() ? "anyone" : label) + ".");
   }

   /** @return true if VexBot reports the new target afterwards (or a server command was used, which cannot be checked). */
   private boolean setTarget(Object server, Class<?> botManager, String team, String bot, String target) throws Exception {
      String template = this.config.attackCommand();
      if (!template.isBlank()) {
         this.runTemplate(server, template, team, bot, target);
         return true;
      }

      Method setter = findSetter(botManager);
      if (setter == null) {
         VexVoicePlugin.LOGGER.warning("No attack-target setter found on " + BOT_MANAGER + ". Attack/target related methods it does have: " + describeTargetApi(botManager));
         throw new NoSuchMethodException("VexBot attack-target setter not found");
      }

      setter.invoke(null, bot, target);
      String now = currentTarget(botManager, bot);
      return now != null && now.equalsIgnoreCase(target);
   }

   private void clearTarget(Object server, Class<?> botManager, String team, String bot) throws Exception {
      String template = this.config.stopAttackCommand();
      if (!template.isBlank()) {
         this.runTemplate(server, template, team, bot, "");
         return;
      }

      Method clear = findClearer(botManager);
      if (clear != null) {
         clear.invoke(null, bot);
         return;
      }

      Method setter = findSetter(botManager);
      if (setter != null) {
         setter.invoke(null, bot, null);
         return;
      }

      VexVoicePlugin.LOGGER.warning("No attack-target clear method found on " + BOT_MANAGER + ". Attack/target related methods it does have: " + describeTargetApi(botManager));
      throw new NoSuchMethodException("VexBot attack-target clear method not found");
   }

   private void runTemplate(Object server, String template, String team, String bot, String target) throws Exception {
      for (String value : new String[]{team, bot, target}) {
         if (!value.isEmpty() && !SAFE_COMMAND_ARG.matcher(value).matches()) {
            throw new IllegalArgumentException("Refusing to put '" + value + "' into a server command (unsafe characters).");
         }
      }

      String command = template.replace("{team}", team).replace("{bot}", bot).replace("{target}", target).trim();
      if (command.startsWith("/")) {
         command = command.substring(1);
      }

      Object manager = firstNonNull(safeInvoke(server, "getCommandManager"), safeInvoke(server, "method_3734"));
      Object source = firstNonNull(safeInvoke(server, "getCommandSource"), safeInvoke(server, "method_3739"));
      if (manager != null && source != null) {
         for (Method m : manager.getClass().getMethods()) {
            if (m.getParameterCount() == 2
               && m.getParameterTypes()[1] == String.class
               && m.getParameterTypes()[0].isInstance(source)
               && (m.getName().equals("executeWithPrefix") || m.getName().equals("method_44252"))) {
               m.invoke(manager, source, command);
               return;
            }
         }
      }

      throw new NoSuchMethodException("Could not run the server command '" + command + "'");
   }

   private static Method findSetter(Class<?> botManager) {
      Method[] methods = botManager.getMethods();
      for (String wanted : SETTER_NAMES) {
         for (Method m : methods) {
            if (Modifier.isStatic(m.getModifiers()) && m.getName().equals(wanted) && stringParams(m, 2)) {
               return m;
            }
         }
      }

      for (Method m : methods) {
         String n = m.getName().toLowerCase(Locale.ROOT);
         if (Modifier.isStatic(m.getModifiers())
            && stringParams(m, 2)
            && (n.contains("attack") || n.contains("target"))
            && (n.startsWith("set") || n.startsWith("assign") || n.startsWith("order") || n.startsWith("start") || n.startsWith("attack") || n.startsWith("target"))
            && !(n.contains("clear") || n.contains("remove") || n.contains("stop") || n.contains("cancel") || n.contains("reset") || n.contains("unset"))) {
            return m;
         }
      }

      return null;
   }

   private static Method findClearer(Class<?> botManager) {
      Method[] methods = botManager.getMethods();
      for (String wanted : CLEAR_NAMES) {
         for (Method m : methods) {
            if (Modifier.isStatic(m.getModifiers()) && m.getName().equals(wanted) && stringParams(m, 1)) {
               return m;
            }
         }
      }

      for (Method m : methods) {
         String n = m.getName().toLowerCase(Locale.ROOT);
         if (Modifier.isStatic(m.getModifiers())
            && stringParams(m, 1)
            && (n.contains("attack") || n.contains("target"))
            && (n.startsWith("clear") || n.startsWith("stop") || n.startsWith("remove") || n.startsWith("cancel") || n.startsWith("reset") || n.startsWith("unset"))
            && !n.contains("follow")) {
            return m;
         }
      }

      return null;
   }

   private static boolean stringParams(Method m, int count) {
      if (m.getParameterCount() != count) {
         return false;
      }

      for (Class<?> c : m.getParameterTypes()) {
         if (c != String.class) {
            return false;
         }
      }

      return true;
   }

   private static String describeTargetApi(Class<?> botManager) {
      List<String> out = new ArrayList<>();
      for (Method m : botManager.getMethods()) {
         String n = m.getName().toLowerCase(Locale.ROOT);
         if (n.contains("attack") || n.contains("target")) {
            StringBuilder sb = new StringBuilder(Modifier.isStatic(m.getModifiers()) ? "static " : "").append(m.getReturnType().getSimpleName()).append(' ').append(m.getName()).append('(');
            Class<?>[] ps = m.getParameterTypes();
            for (int i = 0; i < ps.length; i++) {
               sb.append(i > 0 ? ", " : "").append(ps[i].getSimpleName());
            }

            out.add(sb.append(')').toString());
         }
      }

      return out.isEmpty() ? "(none)" : String.join("; ", out);
   }

   private static String currentTarget(Class<?> botManager, String bot) {
      Object t = invokeStaticOptional(botManager, "getAttackTarget", new Class[]{String.class}, bot);
      return t instanceof String s && !s.isBlank() ? s : null;
   }

   private static List<String> botNamesOf(Object teamObj) {
      List<String> out = new ArrayList<>();
      try {
         for (Object o : (Collection<?>) invoke(teamObj, "getBotNames")) {
            out.add(String.valueOf(o));
         }
      } catch (Throwable t) {
         VexVoicePlugin.LOGGER.log(Level.FINE, "Could not read team bot names", t);
      }

      return out;
   }

   private Set<String> allBotNames() {
      Set<String> out = new LinkedHashSet<>();
      try {
         for (String team : this.getTeamNames()) {
            Object obj = this.getTeam(team);
            if (obj != null) {
               out.addAll(botNamesOf(obj));
            }
         }
      } catch (Throwable t) {
         VexVoicePlugin.LOGGER.log(Level.FINE, "Could not list VexBot bots", t);
      }

      return out;
   }

   /** Names of the players currently online (best effort across mappings). */
   private static Set<String> onlineNames(Object server) {
      Set<String> out = new LinkedHashSet<>();
      try {
         Object manager = firstNonNull(safeInvoke(server, "getPlayerManager"), safeInvoke(server, "method_3760"));
         if (manager != null) {
            if (firstNonNull(safeInvoke(manager, "getPlayerNames"), safeInvoke(manager, "method_14580")) instanceof String[] names) {
               out.addAll(List.of(names));
            }

            if (firstNonNull(safeInvoke(manager, "getPlayerList"), safeInvoke(manager, "method_14571")) instanceof Collection<?> players) {
               for (Object p : players) {
                  String n = playerName(p);
                  if (n != null && !n.equals("unknown")) {
                     out.add(n);
                  }
               }
            }
         }

         if (firstNonNull(safeInvoke(server, "getPlayerNames"), safeInvoke(server, "method_3858")) instanceof String[] names) {
            out.addAll(List.of(names));
         }
      } catch (Throwable t) {
         VexVoicePlugin.LOGGER.log(Level.FINE, "Could not read the online player list", t);
      }

      return out;
   }

   static CommandDispatcher.TeamMatch matchTeamPrefix(Set<String> var0, String var1) {
      return matchTeamPrefix(var0, var1, null);
   }

   static CommandDispatcher.TeamMatch matchTeamPrefix(Set<String> var0, String var1, VoiceConfig var2) {
      return matchTeam(var0, var1, var2).match();
   }

   static CommandDispatcher.MatchResult matchTeam(Set<String> var0, String var1, VoiceConfig var2) {
      if (var0 != null && !var0.isEmpty() && var1 != null && !var1.isBlank()) {
         String var3 = VoiceConfig.normalize(var1);
         ArrayList var4 = new ArrayList();

         for (String var8 : var3.split("\\s+")) {
            String var9 = var8.replaceAll("[^\\p{L}\\p{N}]", "");
            if (!var9.isEmpty()) {
               var4.add(var9);
            }
         }

         if (var4.isEmpty()) {
            return CommandDispatcher.MatchResult.NONE;
         }

         boolean var21 = (var2 == null || var2.fuzzyTeamMatching()) && normalizeSimpleAction(var3) == null;
         ArrayList<AliasCandidate> var22 = new ArrayList<>();

         for (String var25 : var0) {
            addCandidates(var22, var25, var25);
            if (var2 != null) {
               for (String var10 : var2.teamAliases(var25)) {
                  addCandidates(var22, var25, var10);
               }
            }
         }

         ArrayList<Hit> var24 = new ArrayList<>();
         int var26 = Math.min(var4.size(), 10);

         for (CommandDispatcher.AliasCandidate var30 : var22) {
            String var11 = compactTeamName(var30.spokenName());
            if (!var11.isEmpty()) {
               int var12 = var21 ? allowedDistance(var11.length()) : 0;
               StringBuilder var13 = new StringBuilder();

               for (int var14 = 1; var14 <= var26; var14++) {
                  var13.append((String)var4.get(var14 - 1));
                  String var15 = var13.toString();
                  if (Math.abs(var15.length() - var11.length()) <= var12) {
                     int var16 = var15.equals(var11) ? 0 : levenshtein(var15, var11);
                     if (var16 <= var12 && (var16 <= 0 || var11.length() > 5 || shortNameClose(var15, var11))) {
                        String var17 = String.join(" ", var4.subList(var14, var4.size()));
                        String var18 = canonicalAction(var17);
                        if (var16 <= 0 || var18 != null) {
                           double var19 = var16 == 0 ? 1.0 : 1.0 - (double)var16 / Math.max(var11.length(), var15.length());
                           var24.add(
                              new CommandDispatcher.Hit(
                                 var30.teamName(), var11.length(), var16, var30.derived(), var19, var18, var17, String.join(" ", var4.subList(0, var14))
                              )
                           );
                        }
                     }
                  }
               }
            }
         }

         if (var24.isEmpty()) {
            return CommandDispatcher.MatchResult.NONE;
         }

         ArrayList<Hit> var29 = new ArrayList<>();

         for (CommandDispatcher.Hit var34 : var24) {
            if (var34.action() != null) {
               var29.add(var34);
            }
         }

         if (!var29.isEmpty()) {
            Comparator var33 = Comparator.<CommandDispatcher.Hit, Boolean>comparing(var0x -> var0x.confident())
               .reversed()
               .thenComparing(Comparator.comparingDouble(CommandDispatcher.Hit::score).reversed())
               .thenComparing(Comparator.comparingInt(CommandDispatcher.Hit::expectedLength).reversed());
            var29.sort(var33);
            CommandDispatcher.Hit var36 = (CommandDispatcher.Hit)var29.get(0);
            if (!var36.confident()) {
               LinkedHashSet<String> var38 = new LinkedHashSet<>();
               var38.add(var36.teamName());

               for (CommandDispatcher.Hit var40 : var29) {
                  if (!var40.teamName().equals(var36.teamName()) && !var40.confident() && var40.score() >= var36.score() - 0.05) {
                     var38.add(var40.teamName());
                  }
               }

               if (var38.size() > 1) {
                  return new CommandDispatcher.MatchResult(null, null, false, new ArrayList<>(var38));
               }
            }

            return new CommandDispatcher.MatchResult(
               new CommandDispatcher.TeamMatch(var36.teamName(), var36.action()), var36.heardName(), var36.dist() > 0 || var36.derived(), List.of()
            );
         } else {
            CommandDispatcher.Hit var32 = null;

            for (CommandDispatcher.Hit var37 : var24) {
               if (var37.dist() == 0 && !var37.derived() && (var32 == null || var37.expectedLength() > var32.expectedLength())) {
                  var32 = var37;
               }
            }

            return var32 == null
               ? CommandDispatcher.MatchResult.NONE
               : new CommandDispatcher.MatchResult(new CommandDispatcher.TeamMatch(var32.teamName(), var32.rawAction()), var32.heardName(), false, List.of());
         }
      } else {
         return CommandDispatcher.MatchResult.NONE;
      }
   }

   private static void addCandidates(List<CommandDispatcher.AliasCandidate> var0, String var1, String var2) {
      var0.add(new CommandDispatcher.AliasCandidate(var1, var2, false));
      String var3 = compactTeamName(var2);

      for (String var7 : GENERIC_TEAM_SUFFIXES) {
         if (var3.endsWith(var7) && var3.length() - var7.length() >= 4) {
            var0.add(new CommandDispatcher.AliasCandidate(var1, var3.substring(0, var3.length() - var7.length()), true));
            break;
         }
      }
   }

   static int allowedDistance(int var0) {
      if (var0 < 4) {
         return 0;
      } else if (var0 <= 7) {
         return 1;
      } else {
         return var0 <= 12 ? 2 : 3;
      }
   }

   static boolean shortNameClose(String var0, String var1) {
      if (var0.equals(var1 + "s")) {
         return true;
      }

      if (var0.length() != var1.length()) {
         return false;
      }

      int var2 = -1;

      for (int var3 = 0; var3 < var0.length(); var3++) {
         if (var0.charAt(var3) != var1.charAt(var3)) {
            if (var2 != -1) {
               return false;
            }

            var2 = var3;
         }
      }

      if (var2 == -1) {
         return true;
      }

      char var9 = var0.charAt(var2);
      char var4 = var1.charAt(var2);

      for (String var8 : new String[]{"ckgq", "bp", "dt", "fv", "mn", "sz"}) {
         if (var8.indexOf(var9) >= 0 && var8.indexOf(var4) >= 0) {
            return true;
         }
      }

      return false;
   }

   static int levenshtein(String var0, String var1) {
      int[] var2 = new int[var1.length() + 1];
      int[] var3 = new int[var1.length() + 1];
      int var4 = 0;

      while (var4 <= var1.length()) {
         var2[var4] = var4++;
      }

      for (int var7 = 1; var7 <= var0.length(); var7++) {
         var3[0] = var7;

         for (int var5 = 1; var5 <= var1.length(); var5++) {
            int var6 = var0.charAt(var7 - 1) == var1.charAt(var5 - 1) ? 0 : 1;
            var3[var5] = Math.min(Math.min(var3[var5 - 1] + 1, var2[var5] + 1), var2[var5 - 1] + var6);
         }

         int[] var8 = var2;
         var2 = var3;
         var3 = var8;
      }

      return var2[var1.length()];
   }

   static String canonicalAction(String var0) {
      String var1 = VoiceConfig.normalize(var0);
      var1 = var1.replaceAll("^(please|okay|ok|now) ", "").replaceAll(" (please|now)$", "").trim();
      if (var1.isEmpty()) {
         return null;
      }

      String var2 = normalizeSimpleAction(var1);
      if (var2 != null) {
         return var2;
      }

      String targetOrder = TargetCommands.canonical(var1);
      if (targetOrder != null) {
         return targetOrder;
      }

      if (!var1.equals("set base here") && !var1.equals("set home here") && !var1.equals("make this base")) {
         for (String var6 : new String[]{"go to ", "goto ", "move to "}) {
            if (var1.startsWith(var6) && var1.length() > var6.length()) {
               return var1;
            }
         }

         return null;
      } else {
         return "set base here";
      }
   }

   static String compactTeamName(String var0) {
      return VoiceConfig.normalize(var0).replaceAll("[^\\p{L}\\p{N}]", "");
   }

   static String normalizeSimpleAction(String var0) {
      return switch (VoiceConfig.normalize(var0)) {
         case "follow", "follow me", "follow us", "come here", "come with me", "come to me", "come follow me", "fallow me", "hollow me", "follow knee", "follow be" -> "follow me";
         case "retreat", "retreats", "re treat", "fall back", "fallback", "withdraw", "escape", "get out", "go back" -> "retreat";
         case "stop", "stop it", "halt", "freeze", "hold", "hold position", "stay", "stay here" -> "stop";
         case "regroup", "group up", "gather" -> "regroup";
         default -> null;
      };
   }

   private void retreat(Object var1, Object var2, Position var3, String var4, Object var5, String var6) throws Exception {
      VoiceConfig.SavedPoint var7 = this.config.getBase(var6);
      if (var7 != null && sameDimension(var7, var2)) {
         this.march(var5, var6, var7, var4);
         tell(var2, "VexVoice: " + var6 + " is retreating to its saved base.");
      } else {
         CommandDispatcher.EscapeScanContext var8 = this.createEscapeScanContext(var1, var5, var2);
         if (var8 != null) {
            Object var9 = this.requestWanderScan(var8);
            if (var9 == null) {
               tell(var2, "VexVoice: " + var6 + " is searching for a reachable exit...");
               this.retryEscapeScan(var1, var2, var4, var5, var6, var8, 0);
               return;
            }

            VoiceConfig.SavedPoint var10 = this.selectOpenExit(var8, var9);
            if (var10 != null) {
               this.march(var5, var6, var10, var4);
               tell(var2, "VexVoice: " + var6 + " found a reachable open exit and is retreating.");
               return;
            }
         }

         VoiceConfig.SavedPoint var11 = this.calculateEscape(var1, var5, var3, var2);
         this.march(var5, var6, var11, var4);
         tell(var2, "VexVoice: No reachable open exit was found nearby; " + var6 + " is moving away from its current threats.");
      }
   }

   private void retryEscapeScan(Object var1, Object var2, String var3, Object var4, String var5, CommandDispatcher.EscapeScanContext var6, int var7) {
      if (var7 >= 20) {
         this.fallbackRetreat(var1, var2, var3, var4, var5, var6);
      } else {
         RETREAT_SCHEDULER.schedule(() -> {
            boolean var8 = invokeExecute(var1, () -> {
               try {
                  Object var8x = this.requestWanderScan(var6);
                  if (var8x == null) {
                     this.retryEscapeScan(var1, var2, var3, var4, var5, var6, var7 + 1);
                     return;
                  }

                  VoiceConfig.SavedPoint var9 = this.selectOpenExit(var6, var8x);
                  if (var9 != null) {
                     this.march(var4, var5, var9, var3);
                     tell(var2, "VexVoice: " + var5 + " found a reachable open exit and is retreating.");
                  } else {
                     this.fallbackRetreat(var1, var2, var3, var4, var5, var6);
                  }
               } catch (Throwable var10) {
                  VexVoicePlugin.LOGGER.log(Level.WARNING, "VexBot exit scan failed; using directional retreat.", var10);
                  this.fallbackRetreat(var1, var2, var3, var4, var5, var6);
               }
            });
            if (!var8) {
               VexVoicePlugin.LOGGER.warning("Could not schedule retreat scan on the server thread.");
            }
         }, 400L, TimeUnit.MILLISECONDS);
      }
   }

   private void fallbackRetreat(Object var1, Object var2, String var3, Object var4, String var5, CommandDispatcher.EscapeScanContext var6) {
      try {
         VoiceConfig.SavedPoint var7 = var6 == null
            ? this.calculateEscape(var1, var4, null, var2)
            : this.calculateEscapeFromCentroid(var1, var4, var6.position, var2, var6.dimension);
         this.march(var4, var5, var7, var3);
         tell(var2, "VexVoice: " + var5 + " is moving away from its current threats.");
      } catch (Throwable var8) {
         VexVoicePlugin.LOGGER.log(Level.WARNING, "Could not start fallback retreat", var8);
         tell(var2, "VexVoice: Retreat failed. Check the server log.");
      }
   }

   private CommandDispatcher.EscapeScanContext createEscapeScanContext(Object var1, Object var2, Object var3) {
      try {
         Class var4 = Class.forName("vexbot.bot.BotManager");
         Collection var5 = (Collection)invoke(var2, "getBotNames");
         Object var6 = null;
         double var7 = 0.0;
         double var9 = 0.0;
         double var11 = 0.0;
         int var13 = 0;

         for (Object var15 : var5) {
            Object var16 = invokeStatic(var4, "trackedBotEntity", new Class[]{String.class}, String.valueOf(var15));
            if (var16 != null) {
               if (var6 == null) {
                  var6 = var16;
               }

               double[] var17 = entityPosition(var16);
               if (var17 != null) {
                  var7 += var17[0];
                  var9 += var17[1];
                  var11 += var17[2];
                  var13++;
               }
            }
         }

         if (var6 == null) {
            return null;
         }

         Object var24 = firstNonNull(safeInvoke(var6, "method_51469"), safeInvoke(var6, "getServerWorld"));
         Object var25 = firstNonNull(safeInvoke(var6, "method_24515"), safeInvoke(var6, "getBlockPos"));
         if (var24 != null && var25 != null) {
            if (var13 == 0) {
               double[] var26 = entityPosition(var6);
               if (var26 == null) {
                  return null;
               }

               var7 = var26[0];
               var9 = var26[1];
               var11 = var26[2];
               var13 = 1;
            }

            double var27 = var7 / var13;
            double var18 = var9 / var13;
            double var20 = var11 / var13;
            double[] var22 = this.retreatDirection(var1, var2, var3, var27, var20);
            return new CommandDispatcher.EscapeScanContext(
               var24, var25, new CommandDispatcher.PositionSnapshot(var27, var18, var20), var22[0], var22[1], dimensionKey(var6)
            );
         } else {
            return null;
         }
      } catch (Throwable var23) {
         VexVoicePlugin.LOGGER.log(Level.FINE, "Could not prepare VexBot WanderScan context", var23);
         return null;
      }
   }

   private Object requestWanderScan(CommandDispatcher.EscapeScanContext var1) throws Exception {
      Class var2 = Class.forName("vexbot.nav.WanderScan");

      for (Method var6 : var2.getMethods()) {
         if (var6.getName().equals("get") && Modifier.isStatic(var6.getModifiers()) && var6.getParameterCount() == 3) {
            return var6.invoke(null, var1.world, var1.blockPos, (int)Math.min(64.0, Math.ceil(this.config.retreatDistance())));
         }
      }

      throw new NoSuchMethodException("VexBot WanderScan.get(ServerWorld, BlockPos, int)");
   }

   private VoiceConfig.SavedPoint selectOpenExit(CommandDispatcher.EscapeScanContext var1, Object var2) {
      try {
         if (var2.getClass().getField("open").get(var2) instanceof Collection var4 && !var4.isEmpty()) {
            double var5 = Double.POSITIVE_INFINITY;
            VoiceConfig.SavedPoint var7 = null;

            for (Object var9 : var4) {
               double[] var10 = blockPosition(var9);
               if (var10 != null) {
                  double var11 = var10[0] + 0.5 - var1.position.x;
                  double var13 = var10[2] + 0.5 - var1.position.z;
                  double var15 = Math.sqrt(var11 * var11 + var13 * var13);
                  double var17 = var11 * var1.directionX + var13 * var1.directionZ;
                  double var19 = var15 - var17 * 0.8 + (var15 < 8.0 ? 18.0 : 0.0);
                  if (var19 < var5) {
                     var5 = var19;
                     var7 = new VoiceConfig.SavedPoint(var10[0] + 0.5, var10[1], var10[2] + 0.5, var1.dimension);
                  }
               }
            }

            return var7;
         } else {
            return null;
         }
      } catch (Throwable var21) {
         VexVoicePlugin.LOGGER.log(Level.FINE, "Could not read VexBot exit scan results", var21);
         return null;
      }
   }

   private double[] retreatDirection(Object var1, Object var2, Object var3, double var4, double var6) {
      try {
         Class var8 = Class.forName("vexbot.bot.BotManager");
         Collection var9 = (Collection)invoke(var2, "getBotNames");
         double var10 = 0.0;
         double var12 = 0.0;
         int var14 = 0;

         for (Object var16 : var9) {
            String var17 = String.valueOf(var16);
            if (invokeStaticOptional(var8, "getAttackTarget", new Class[]{String.class}, var17) instanceof String var19 && !var19.isBlank()) {
               Object var20 = resolveTarget(var8, var1, var19);
               double[] var21 = entityPosition(var20);
               if (var21 != null) {
                  var10 += var21[0];
                  var12 += var21[2];
                  var14++;
               }
            }
         }

         if (var14 > 0) {
            return normalized(var4 - var10 / var14, var6 - var12 / var14);
         }
      } catch (Throwable var22) {
      }

      double var23 = readYaw(var3);
      return normalized(Math.sin(Math.toRadians(var23)), -Math.cos(Math.toRadians(var23)));
   }

   private static double[] normalized(double var0, double var2) {
      double var4 = Math.sqrt(var0 * var0 + var2 * var2);
      return var4 < 0.001 ? new double[]{0.0, 1.0} : new double[]{var0 / var4, var2 / var4};
   }

   private static double[] blockPosition(Object var0) {
      if (var0 == null) {
         return null;
      }

      Object var1 = firstNonNull(safeInvoke(var0, "getX"), safeInvoke(var0, "method_10263"));
      Object var2 = firstNonNull(safeInvoke(var0, "getY"), safeInvoke(var0, "method_10264"));
      Object var3 = firstNonNull(safeInvoke(var0, "getZ"), safeInvoke(var0, "method_10260"));
      return var1 instanceof Number var4 && var2 instanceof Number var5 && var3 instanceof Number var6
         ? new double[]{var4.doubleValue(), var5.doubleValue(), var6.doubleValue()}
         : null;
   }

   private VoiceConfig.SavedPoint calculateEscapeFromCentroid(Object var1, Object var2, CommandDispatcher.PositionSnapshot var3, Object var4, String var5) throws Exception {
      if (var3 == null) {
         return this.calculateEscape(var1, var2, null, var4);
      }

      double[] var6 = this.retreatDirection(var1, var2, var4, var3.x, var3.z);
      double var7 = this.config.retreatDistance();
      return new VoiceConfig.SavedPoint(var3.x + var6[0] * var7, var3.y, var3.z + var6[1] * var7, var5 != null && !var5.isBlank() ? var5 : dimensionKey(var4));
   }

   private VoiceConfig.SavedPoint calculateEscape(Object var1, Object var2, Position var3, Object var4) throws Exception {
      Collection var5 = (Collection)invoke(var2, "getBotNames");
      Class var6 = Class.forName("vexbot.bot.BotManager");
      double var7 = 0.0;
      double var9 = 0.0;
      double var11 = 0.0;
      int var13 = 0;
      String var14 = "";
      double var15 = 0.0;
      double var17 = 0.0;
      double var19 = 0.0;
      int var21 = 0;

      for (Object var23 : var5) {
         String var24 = String.valueOf(var23);
         Object var25 = invokeStatic(var6, "trackedBotEntity", new Class[]{String.class}, var24);
         double[] var26 = entityPosition(var25);
         if (var26 != null) {
            var7 += var26[0];
            var9 += var26[1];
            var11 += var26[2];
            var13++;
            if (var14.isBlank()) {
               var14 = dimensionKey(var25);
            }
         }

         if (invokeStaticOptional(var6, "getAttackTarget", new Class[]{String.class}, var24) instanceof String var28 && !var28.isBlank()) {
            Object var29 = resolveTarget(var6, var1, var28);
            double[] var30 = entityPosition(var29);
            if (var30 != null) {
               var15 += var30[0];
               var17 += var30[1];
               var19 += var30[2];
               var21++;
            }
         }
      }

      if (var13 == 0) {
         if (var3 == null) {
            throw new IllegalStateException("No live VexBot team members were found for retreat");
         }

         var7 = var3.getX();
         var9 = var3.getY();
         var11 = var3.getZ();
         boolean var34 = true;
      } else {
         var7 /= var13;
         var9 /= var13;
         var11 /= var13;
      }

      double var37;
      double var38;
      if (var21 > 0) {
         var15 /= var21;
         var19 /= var21;
         var37 = var7 - var15;
         var38 = var11 - var19;
      } else {
         double var39 = readYaw(var4);
         var37 = Math.sin(Math.toRadians(var39));
         var38 = -Math.cos(Math.toRadians(var39));
      }

      double var40 = Math.sqrt(var37 * var37 + var38 * var38);
      if (var40 < 0.001) {
         double var41 = readYaw(var4);
         var37 = Math.sin(Math.toRadians(var41));
         var38 = -Math.cos(Math.toRadians(var41));
         var40 = 1.0;
      }

      double var42 = this.config.retreatDistance();
      return new VoiceConfig.SavedPoint(var7 + var37 / var40 * var42, var9, var11 + var38 / var40 * var42, var14.isBlank() ? dimensionKey(var4) : var14);
   }

   private void follow(Object var1, String var2, String var3) throws Exception {
      Class var4 = Class.forName("vexbot.march.TeamMarch");
      invokeStaticOptional(var4, "stop", new Class[]{String.class}, var2);
      Class var5 = Class.forName("vexbot.bot.BotManager");
      Object var6 = getField(var1, "tactics");
      Object var7 = getField(var6, "formation");
      int var8 = intField(var6, "formationSize", 4);
      Class var9 = Class.forName("vexbot.bot.ai.FollowFormation$Type");
      if (var7 == null) {
         var7 = Enum.valueOf(var9.asSubclass(Enum.class), "NONE");
      }

      Collection var10 = (Collection)invoke(var1, "getBotNames");
      Method var11 = var5.getMethod("setFollowTarget", String.class, String.class, var9, int.class, boolean.class);

      for (Object var13 : var10) {
         var11.invoke(null, String.valueOf(var13), var3, var7, var8, false);
      }
   }

   private void stop(Object var1, String var2) throws Exception {
      Class var3 = Class.forName("vexbot.march.TeamMarch");
      invokeStaticOptional(var3, "stop", new Class[]{String.class}, var2);
      Class var4 = Class.forName("vexbot.bot.BotManager");
      Collection var5 = (Collection)invoke(var1, "getBotNames");
      Method var6 = var4.getMethod("clearFollowTarget", String.class);

      for (Object var8 : var5) {
         var6.invoke(null, String.valueOf(var8));
      }
   }

   private void march(Object var1, String var2, VoiceConfig.SavedPoint var3, String var4) throws Exception {
      Class var5 = Class.forName("vexbot.march.TeamMarch");
      invokeStaticOptional(var5, "stop", new Class[]{String.class}, var2);
      Class var6 = Class.forName("vexbot.march.TeamMarch$Destination");
      Method var7 = null;

      for (Method var11 : var6.getMethods()) {
         if (var11.getName().equals("at") && Modifier.isStatic(var11.getModifiers()) && var11.getParameterCount() == 1) {
            var7 = var11;
            break;
         }
      }

      if (var7 == null) {
         throw new NoSuchMethodException("TeamMarch.Destination.at");
      }

      Class var19 = var7.getParameterTypes()[0];
      Constructor var20 = var19.getConstructor(double.class, double.class, double.class);
      Object var21 = var20.newInstance(var3.x(), var3.y(), var3.z());
      Object var22 = var7.invoke(null, var21);
      Class var12 = Class.forName("vexbot.bot.ai.FollowFormation$Type");
      Object var13 = getField(var1, "tactics");
      Object var14 = getField(var13, "formation");
      if (var14 == null) {
         var14 = Enum.valueOf(var12.asSubclass(Enum.class), "NONE");
      }

      int var15 = intField(var13, "formationSize", 4);
      Class var16 = Class.forName("vexbot.march.TeamMarch$Arrival");
      Object var17 = var16.getMethod("hold").invoke(null);
      Method var18 = var5.getMethod("start", var1.getClass(), var6, String.class, var12, int.class, var16);
      var18.invoke(null, var1, var22, var4, var14, var15, var17);
   }

   private Set<String> getTeamNames() throws Exception {
      Class var1 = Class.forName("vexbot.team.TeamManager");
      Object var2 = var1.getMethod("teamNames").invoke(null);
      return (Set<String>)var2;
   }

   private Object getTeam(String var1) throws Exception {
      Class var2 = Class.forName("vexbot.team.TeamManager");
      return var2.getMethod("get", String.class).invoke(null, var1);
   }

   private static String playerName(Object var0) {
      Object var1 = safeInvoke(var0, "getGameProfile");
      Object var2 = var1 == null ? null : safeInvoke(var1, "getName");
      if (var2 != null) {
         return String.valueOf(var2);
      }

      Object var3 = safeInvoke(var0, "method_5477");
      Object var4 = var3 == null ? null : safeInvoke(var3, "getString");
      if (var4 != null) {
         return String.valueOf(var4);
      }

      Object var5 = safeInvoke(var0, "getName");
      return var5 == null ? "unknown" : String.valueOf(var5);
   }

   private static VoiceConfig.SavedPoint currentPoint(Position var0, Object var1) {
      return new VoiceConfig.SavedPoint(var0.getX(), var0.getY(), var0.getZ(), dimensionKey(var1));
   }

   private static boolean sameDimension(VoiceConfig.SavedPoint var0, Object var1) {
      String var2 = dimensionKey(var1);
      return var0.dimension().isBlank() || var2.isBlank() || var0.dimension().equals(var2);
   }

   private static String dimensionKey(Object var0) {
      Object var1 = firstNonNull(safeInvoke(var0, "getServerWorld"), safeInvoke(var0, "method_37908"), safeInvoke(var0, "getLevel"));
      if (var1 == null) {
         return "";
      }

      Object var2 = firstNonNull(safeInvoke(var1, "getRegistryKey"), safeInvoke(var1, "method_27983"));
      return var2 == null ? "" : String.valueOf(var2);
   }

   private static double readYaw(Object var0) {
      return firstNonNull(safeInvoke(var0, "getYaw"), safeInvoke(var0, "getYRot"), safeInvoke(var0, "method_36454")) instanceof Number var2
         ? var2.doubleValue()
         : 0.0;
   }

   private static double[] entityPosition(Object var0) {
      if (var0 == null) {
         return null;
      }

      Object var1 = firstNonNull(safeInvoke(var0, "getX"), safeInvoke(var0, "method_23317"));
      Object var2 = firstNonNull(safeInvoke(var0, "getY"), safeInvoke(var0, "method_23318"));
      Object var3 = firstNonNull(safeInvoke(var0, "getZ"), safeInvoke(var0, "method_23321"));
      return var1 instanceof Number var4 && var2 instanceof Number var5 && var3 instanceof Number var6
         ? new double[]{var4.doubleValue(), var5.doubleValue(), var6.doubleValue()}
         : null;
   }

   private static Object resolveTarget(Class<?> var0, Object var1, String var2) {
      for (Method var6 : var0.getMethods()) {
         if (Modifier.isStatic(var6.getModifiers()) && var6.getName().equals("resolvePlayerOrBotByName") && var6.getParameterCount() == 2) {
            try {
               return var6.invoke(null, var1, var2);
            } catch (Throwable var8) {
               return null;
            }
         }
      }

      return null;
   }

   private static Object findServer(Object var0, Object var1) {
      Object var2 = firstNonNull(safeInvoke(var1, "getServer"), safeInvoke(var0, "getServer"));
      if (var2 != null) {
         return var2;
      }

      for (Object var6 : new Object[]{var1, var0}) {
         if (var6 != null) {
            for (Method var10 : var6.getClass().getMethods()) {
               if (var10.getParameterCount() == 0
                  && !var10.getReturnType().isPrimitive()
                  && var10.getReturnType().getName().toLowerCase(Locale.ROOT).contains("server")) {
                  try {
                     Object var11 = var10.invoke(var6);
                     if (var11 != null && hasExecute(var11)) {
                        return var11;
                     }
                  } catch (Throwable var12) {
                  }
               }
            }
         }
      }

      return null;
   }

   private static boolean invokeExecute(Object var0, Runnable var1) {
      for (Method var5 : var0.getClass().getMethods()) {
         if (var5.getName().equals("execute") && var5.getParameterCount() == 1 && var5.getParameterTypes()[0].isAssignableFrom(Runnable.class)) {
            try {
               var5.invoke(var0, var1);
               return true;
            } catch (Throwable var7) {
            }
         }
      }

      return false;
   }

   private static boolean hasExecute(Object var0) {
      for (Method var4 : var0.getClass().getMethods()) {
         if (var4.getName().equals("execute") && var4.getParameterCount() == 1 && var4.getParameterTypes()[0].isAssignableFrom(Runnable.class)) {
            return true;
         }
      }

      return false;
   }

   /** Test hook: when set, receives every in-game message instead of it being sent to the player. */
   static volatile java.util.function.BiConsumer<Object, String> messageSink;

   private static void tell(Object var0, String var1) {
      java.util.function.BiConsumer<Object, String> sink = messageSink;
      if (sink != null) {
         sink.accept(var0, var1);
         return;
      }

      try {
         Class var2 = null;

         for (String var4 : List.of("net.minecraft.class_2561", "net.minecraft.text.Text")) {
            try {
               var2 = Class.forName(var4);
               break;
            } catch (ClassNotFoundException var8) {
            }
         }

         if (var2 == null) {
            return;
         }

         Object var10 = null;

         for (Method var7 : var2.getMethods()) {
            if (Modifier.isStatic(var7.getModifiers())
               && var7.getParameterCount() == 1
               && var7.getParameterTypes()[0] == String.class
               && (var7.getName().equals("method_43470") || var7.getName().equals("literal"))) {
               var10 = var7.invoke(null, var1);
               break;
            }
         }

         if (var10 == null) {
            return;
         }

         for (Method var15 : var0.getClass().getMethods()) {
            if ((var15.getName().equals("method_43496") || var15.getName().equals("sendMessage") || var15.getName().equals("sendSystemMessage"))
               && var15.getParameterCount() >= 1
               && var15.getParameterTypes()[0].isAssignableFrom(var2)) {
               if (var15.getParameterCount() == 1) {
                  var15.invoke(var0, var10);
               } else if (var15.getParameterTypes()[1] == boolean.class) {
                  var15.invoke(var0, var10, false);
               }

               return;
            }
         }
      } catch (Throwable var9) {
      }
   }

   private static Object invoke(Object var0, String var1) throws Exception {
      return var0.getClass().getMethod(var1).invoke(var0);
   }

   private static Object invokeStatic(Class<?> var0, String var1, Class<?>[] var2, Object... var3) throws Exception {
      return var0.getMethod(var1, var2).invoke(null, var3);
   }

   private static Object invokeStaticOptional(Class<?> var0, String var1, Class<?>[] var2, Object... var3) {
      try {
         return invokeStatic(var0, var1, var2, var3);
      } catch (Throwable var5) {
         return null;
      }
   }

   private static Object getField(Object var0, String var1) throws Exception {
      Field var2 = var0.getClass().getField(var1);
      return var2.get(var0);
   }

   private static int intField(Object var0, String var1, int var2) {
      try {
         return ((Number)getField(var0, var1)).intValue();
      } catch (Throwable var4) {
         return var2;
      }
   }

   private static Object safeInvoke(Object var0, String var1) {
      if (var0 == null) {
         return null;
      }

      try {
         return var0.getClass().getMethod(var1).invoke(var0);
      } catch (Throwable var3) {
         return null;
      }
   }

   private static Object firstNonNull(Object... var0) {
      for (Object var4 : var0) {
         if (var4 != null) {
            return var4;
         }
      }

      return null;
   }

   private record AliasCandidate(String teamName, String spokenName, boolean derived) {
   }

   private record EscapeScanContext(
      Object world, Object blockPos, CommandDispatcher.PositionSnapshot position, double directionX, double directionZ, String dimension
   ) {
   }

   private record Hit(String teamName, int expectedLength, int dist, boolean derived, double score, String action, String rawAction, String heardName) {
      boolean confident() {
         return this.dist == 0 && !this.derived;
      }
   }

   record MatchResult(CommandDispatcher.TeamMatch match, String heardName, boolean approximate, List<String> ambiguous) {
      static final CommandDispatcher.MatchResult NONE = new CommandDispatcher.MatchResult(null, null, false, List.of());
   }

   private record PositionSnapshot(double x, double y, double z) {
   }

   record TeamMatch(String teamName, String action) {
   }
}
