package com.hongs.vexvoice;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.logging.Level;

final class VoiceLeaderCommands {
   private static final String[] COMMAND_MANAGER_CLASSES = new String[]{"net.minecraft.class_2170", "net.minecraft.server.command.CommandManager"};
   private static final String TEAM_MANAGER = "vexbot.team.TeamManager";
   private final VoiceConfig config;

   private VoiceLeaderCommands(VoiceConfig var1) {
      this.config = var1;
   }

   static void register(VoiceConfig var0) {
      try {
         Class var1 = Class.forName("net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback");
         Field var2 = var1.getField("EVENT");
         Object var3 = var2.get(null);
         Object var4 = Proxy.newProxyInstance(var1.getClassLoader(), new Class[]{var1}, (var1x, var2x, var3x) -> {
            if (var2x.getName().equals("register") && var3x != null && var3x.length >= 1) {
               try {
                  new VoiceLeaderCommands(var0).registerTree(var3x[0]);
               } catch (Throwable var5x) {
                  VexVoicePlugin.LOGGER.log(Level.SEVERE, "Could not register VexVoice leader commands", var5x);
               }
            }

            return null;
         });
         Method var5 = null;

         try {
            Class var6 = Class.forName("net.fabricmc.fabric.api.event.Event");
            var5 = var6.getMethod("register", Object.class);
         } catch (ReflectiveOperationException var11) {
            for (Method var10 : var3.getClass().getMethods()) {
               if (var10.getName().equals("register") && var10.getParameterCount() == 1 && var10.getParameterTypes()[0].isAssignableFrom(var1)) {
                  var5 = var10;
                  var5.setAccessible(true);
                  break;
               }
            }
         }

         if (var5 == null) {
            throw new NoSuchMethodException("Fabric Event.register(listener)");
         }

         var5.invoke(var3, var4);
         VexVoicePlugin.LOGGER.info("Registered OP-only /vexbot team <team> leaders commands (with /vexvoice compatibility commands).");
      } catch (Throwable var12) {
         VexVoicePlugin.LOGGER
            .log(
               Level.SEVERE,
               "Could not hook Fabric command registration. Ensure Fabric API is installed; /vexvoice leaders commands will be unavailable.",
               var12
            );
      }
   }

   private void registerTree(Object var1) throws Exception {
      this.registerVexBotTeamLeaders(var1);
      this.registerLegacyVexVoiceTree(var1);
   }

   private void registerVexBotTeamLeaders(Object var1) throws Exception {
      Object var2 = this.literal("vexbot");
      Object var3 = this.literal("team");
      Object var4 = this.argument("teamName");
      var4 = this.requires(var4, var0 -> hasPermission(var0, 2));
      Object var5 = this.literal("leaders");
      var5 = this.requires(var5, var0 -> hasPermission(var0, 2));
      Object var6 = this.argument("player");
      var6 = this.executes(
         var6,
         (var1x, var2x) -> {
            String var3x = getArgument(var2x, "teamName");
            String var4x = getArgument(var2x, "player");
            String var5x = this.resolveTeam(var3x);
            String var6x;
            if (var5x == null) {
               var6x = "Unknown VexBot team '" + var3x + "'. Use /vexbot team list.";
            } else if (!validPlayer(var4x)) {
               var6x = "Invalid Minecraft username. Use 1-16 letters, numbers, or underscores.";
            } else {
               var6x = this.config.addTeamLeader(var5x, var4x)
                  ? "Added " + var4x + " as a voice leader of " + var5x + "."
                  : var4x + " is already a voice leader of " + var5x + ".";
            }

            send(var1x, var6x);
            return 1;
         }
      );
      var5 = this.then(var5, var6);
      var5 = this.then(
         var5,
         this.teamPlayerAction(
            "add",
            (var1x, var2x) -> {
               if (!validPlayer(var2x)) {
                  return "Invalid Minecraft username. Use 1-16 letters, numbers, or underscores.";
               } else {
                  return this.config.addTeamLeader(var1x, var2x)
                     ? "Added " + var2x + " as a voice leader of " + var1x + "."
                     : var2x + " is already a voice leader of " + var1x + ".";
               }
            }
         )
      );
      var5 = this.then(var5, this.teamPlayerAction("set", (var1x, var2x) -> {
         if (!validPlayer(var2x)) {
            return "Invalid Minecraft username. Use 1-16 letters, numbers, or underscores.";
         }

         this.config.setTeamLeaders(var1x, new LinkedHashSet<>(Set.of(var2x)));
         return "Set " + var2x + " as the only voice leader of " + var1x + ".";
      }));
      var5 = this.then(
         var5,
         this.teamPlayerAction(
            "remove",
            (var1x, var2x) -> this.config.removeTeamLeader(var1x, var2x)
               ? "Removed " + var2x + " from the voice leaders of " + var1x + "."
               : var2x + " was not a voice leader of " + var1x + "."
         )
      );
      var5 = this.then(
         var5,
         this.teamTeamAction(
            "list",
            var1x -> {
               Set var2x = this.config.teamLeaders(var1x);
               return var2x.isEmpty()
                  ? "No voice leaders are assigned to " + var1x + ". Nobody can voice-control this team yet."
                  : "Voice leaders for " + var1x + ": " + String.join(", ", var2x);
            }
         )
      );
      var5 = this.then(var5, this.teamTeamAction("clear", var1x -> {
         this.config.clearTeamLeaders(var1x);
         return "Cleared all voice leaders for " + var1x + ". Nobody can voice-control this team now.";
      }));
      var4 = this.then(var4, var5);
      var3 = this.then(var3, var4);
      var2 = this.then(var2, var3);
      invokeCompatible(var1, "register", var2);
      VexVoicePlugin.LOGGER.info("Attached /vexbot team <team> leaders management to the VexBot command tree.");
   }

   private void registerLegacyVexVoiceTree(Object var1) throws Exception {
      Object var2 = this.literal("vexvoice");
      var2 = this.requires(var2, var0 -> hasPermission(var0, 2));
      Object var3 = this.literal("leaders");
      var3 = this.then(var3, this.action("set", "team", "player", (var1x, var2x, var3x) -> {
         String var4x = this.resolveTeam(var2x);
         if (var4x == null) {
            return "Unknown VexBot team '" + var2x + "'. Use /vexvoice teams.";
         }

         if (!validPlayer(var3x)) {
            return "Invalid Minecraft username. Use a username containing 1-16 letters, numbers, or underscores.";
         }

         this.config.setTeamLeaders(var4x, new LinkedHashSet<>(Set.of(var3x)));
         return "Set " + var3x + " as the only voice leader of " + var4x + ".";
      }));
      var3 = this.then(
         var3,
         this.action(
            "add",
            "team",
            "player",
            (var1x, var2x, var3x) -> {
               String var4x = this.resolveTeam(var2x);
               if (var4x == null) {
                  return "Unknown VexBot team '" + var2x + "'. Use /vexvoice teams.";
               } else if (!validPlayer(var3x)) {
                  return "Invalid Minecraft username. Use a username containing 1-16 letters, numbers, or underscores.";
               } else {
                  return this.config.addTeamLeader(var4x, var3x)
                     ? "Added " + var3x + " as a voice leader of " + var4x + "."
                     : var3x + " is already a leader of " + var4x + ", or the username is invalid.";
               }
            }
         )
      );
      var3 = this.then(
         var3,
         this.action(
            "remove",
            "team",
            "player",
            (var1x, var2x, var3x) -> {
               String var4x = this.resolveTeam(var2x);
               if (var4x == null) {
                  return "Unknown VexBot team '" + var2x + "'. Use /vexvoice teams.";
               } else {
                  return this.config.removeTeamLeader(var4x, var3x)
                     ? "Removed " + var3x + " from the voice leaders of " + var4x + "."
                     : var3x + " was not a voice leader of " + var4x + ".";
               }
            }
         )
      );
      var3 = this.then(
         var3,
         this.oneArgumentAction(
            "list",
            "team",
            (var1x, var2x) -> {
               String var3x = this.resolveTeam(var2x);
               if (var3x == null) {
                  return "Unknown VexBot team '" + var2x + "'. Use /vexvoice teams.";
               }

               Set var4x = this.config.teamLeaders(var3x);
               return var4x.isEmpty()
                  ? "No voice leaders are assigned to " + var3x + ". Nobody can voice-control this team yet."
                  : "Voice leaders for " + var3x + ": " + String.join(", ", var4x);
            }
         )
      );
      var3 = this.then(var3, this.oneArgumentAction("clear", "team", (var1x, var2x) -> {
         String var3x = this.resolveTeam(var2x);
         if (var3x == null) {
            return "Unknown VexBot team '" + var2x + "'. Use /vexvoice teams.";
         }

         this.config.clearTeamLeaders(var3x);
         return "Cleared all voice leaders for " + var3x + ". Nobody can voice-control this team now.";
      }));
      var2 = this.then(var2, var3);
      var2 = this.then(var2, this.executes(this.literal("teams"), (var1x, var2x) -> {
         Set var3x = this.getTeamNames();
         send(var1x, var3x.isEmpty() ? "No VexBot teams are registered." : "Registered VexBot teams: " + String.join(", ", var3x));
         return 1;
      }));
      var2 = this.then(var2, this.executes(this.literal("help"), (var0, var1x) -> {
         send(var0, "VexVoice leader commands (OP only): /vexvoice teams; /vexvoice leaders set <team> <player>; add/remove/list/clear <team> [player].");
         send(var0, "Only players listed as leaders of a team can control that team's bots by voice. Each team can have multiple leaders.");
         return 1;
      }));
      invokeCompatible(var1, "register", var2);
   }

   private Object teamPlayerAction(String var1, VoiceLeaderCommands.TeamPlayerAction var2) throws Exception {
      Object var3 = this.literal(var1);
      Object var4 = this.argument("player");
      var4 = this.executes(var4, (var2x, var3x) -> {
         String var4x = getArgument(var3x, "teamName");
         String var5x = this.resolveTeam(var4x);
         String var6 = var5x == null ? "Unknown VexBot team '" + var4x + "'. Use /vexbot team list." : var2.run(var5x, getArgument(var3x, "player"));
         send(var2x, var6);
         return 1;
      });
      return this.then(var3, var4);
   }

   private Object teamTeamAction(String var1, VoiceLeaderCommands.TeamOnlyAction var2) throws Exception {
      Object var3 = this.literal(var1);
      return this.executes(var3, (var2x, var3x) -> {
         String var4 = getArgument(var3x, "teamName");
         String var5 = this.resolveTeam(var4);
         String var6 = var5 == null ? "Unknown VexBot team '" + var4 + "'. Use /vexbot team list." : var2.run(var5);
         send(var2x, var6);
         return 1;
      });
   }

   private Object action(String var1, String var2, String var3, VoiceLeaderCommands.TriAction var4) throws Exception {
      Object var5 = this.literal(var1);
      Object var6 = this.argument(var2);
      Object var7 = this.argument(var3);
      var7 = this.executes(var7, (var3x, var4x) -> {
         String var5x = getArgument(var4x, var2);
         String var6x = getArgument(var4x, var3);
         send(var3x, var4.run(var3x, var5x, var6x));
         return 1;
      });
      var6 = this.then(var6, var7);
      return this.then(var5, var6);
   }

   private Object oneArgumentAction(String var1, String var2, VoiceLeaderCommands.BiAction var3) throws Exception {
      Object var4 = this.literal(var1);
      Object var5 = this.argument(var2);
      var5 = this.executes(var5, (var2x, var3x) -> {
         send(var2x, var3.run(var2x, getArgument(var3x, var2)));
         return 1;
      });
      return this.then(var4, var5);
   }

   private Object executes(Object var1, VoiceLeaderCommands.ContextAction var2) throws Exception {
      Class var3 = Class.forName("com.mojang.brigadier.Command");
      Object var4 = Proxy.newProxyInstance(var3.getClassLoader(), new Class[]{var3}, (var1x, var2x, var3x) -> {
         if (var2x.getName().equals("run") && var3x != null && var3x.length == 1) {
            Object var4x = var3x[0];
            Object var5 = invoke(var4x, "getSource");

            try {
               return var2.run(var5, var4x);
            } catch (Throwable var7) {
               VexVoicePlugin.LOGGER.log(Level.WARNING, "VexVoice leader command failed", var7);
               send(var5, "VexVoice: Command failed. Check the server log.");
               return 0;
            }
         } else {
            return proxyObjectMethod(var1x, var2x.getName(), var3x);
         }
      });
      invokeCompatible(var1, "executes", var4);
      return var1;
   }

   private Object literal(String var1) throws Exception {
      Class var2 = loadFirst(COMMAND_MANAGER_CLASSES);
      return invokeStaticByNames(var2, new String[]{"literal", "method_9247"}, new Class[]{String.class}, var1);
   }

   private Object argument(String var1) throws Exception {
      Class var2 = Class.forName("com.mojang.brigadier.arguments.StringArgumentType");
      Object var3 = var2.getMethod("word").invoke(null);
      Class var4 = loadFirst(COMMAND_MANAGER_CLASSES);

      for (Method var8 : var4.getMethods()) {
         if (Modifier.isStatic(var8.getModifiers())
            && (var8.getName().equals("argument") || var8.getName().equals("method_9244"))
            && var8.getParameterCount() == 2) {
            return var8.invoke(null, var1, var3);
         }
      }

      throw new NoSuchMethodException("CommandManager.argument/method_9244");
   }

   private Object requires(Object var1, Predicate<Object> var2) throws Exception {
      return invokeCompatible(var1, "requires", var2);
   }

   private Object then(Object var1, Object var2) throws Exception {
      invokeCompatible(var1, "then", var2);
      return var1;
   }

   private static Object invokeCompatible(Object var0, String var1, Object var2) throws Exception {
      for (Method var6 : var0.getClass().getMethods()) {
         if (var6.getName().equals(var1) && var6.getParameterCount() == 1 && var6.getParameterTypes()[0].isAssignableFrom(var2.getClass())) {
            return var6.invoke(var0, var2);
         }
      }

      throw new NoSuchMethodException(var0.getClass().getName() + "." + var1 + "(" + var2.getClass().getName() + ")");
   }

   private String resolveTeam(String var1) throws Exception {
      Set<String> var2 = this.getTeamNames();

      for (String var4 : var2) {
         if (var4.equalsIgnoreCase(var1)) {
            return var4;
         }
      }

      String var6 = compact(var1);

      for (String var5 : var2) {
         if (compact(var5).equals(var6)) {
            return var5;
         }
      }

      return null;
   }

   private Set<String> getTeamNames() throws Exception {
      Class var1 = Class.forName("vexbot.team.TeamManager");
      Object var2 = var1.getMethod("teamNames").invoke(null);
      LinkedHashSet var3 = new LinkedHashSet();
      if (var2 instanceof Collection) {
         for (Object var6 : (Collection)var2) {
            var3.add(String.valueOf(var6));
         }
      }

      return var3;
   }

   private static String compact(String var0) {
      return VoiceConfig.normalize(var0).replaceAll("[^\\p{L}\\p{N}]", "");
   }

   private static boolean validPlayer(String var0) {
      return var0 != null && var0.matches("[A-Za-z0-9_]{1,16}");
   }

   private static boolean hasPermission(Object var0, int var1) {
      try {
         Object var2 = invokeNamedOrIntermediary(var0, "getPermissions", "method_75037");
         if (var2 != null) {
            Class var3 = loadFirst("net.minecraft.class_12094", "net.minecraft.command.permission.PermissionLevel");
            Enum var4 = Enum.valueOf(var3.asSubclass(Enum.class), var1 >= 4 ? "OWNERS" : (var1 >= 3 ? "ADMINS" : (var1 >= 2 ? "GAMEMASTERS" : "ALL")));
            Class var5 = loadFirst("net.minecraft.class_12087$class_12089", "net.minecraft.command.permission.Permission$Level");
            Object var6 = null;

            for (Constructor var10 : var5.getConstructors()) {
               if (var10.getParameterCount() == 1 && var10.getParameterTypes()[0].isInstance(var4)) {
                  var6 = var10.newInstance(var4);
                  break;
               }
            }

            if (var6 != null) {
               for (Method var19 : var2.getClass().getMethods()) {
                  if (var19.getName().equals("hasPermission") && var19.getParameterCount() == 1 && var19.getParameterTypes()[0].isInstance(var6)) {
                     return Boolean.TRUE.equals(var19.invoke(var2, var6));
                  }
               }
            }
         }
      } catch (Throwable var12) {
         VexVoicePlugin.LOGGER.log(Level.FINE, "Could not use the Minecraft 1.21.11 permission predicate", var12);
      }

      for (String var14 : List.of("hasPermissionLevel", "method_5678")) {
         try {
            Object var15 = var0.getClass().getMethod(var14, int.class).invoke(var0, var1);
            return Boolean.TRUE.equals(var15);
         } catch (Throwable var11) {
         }
      }

      return false;
   }

   private static Object invokeNamedOrIntermediary(Object var0, String var1, String var2) throws Exception {
      for (String var4 : List.of(var1, var2)) {
         try {
            return var0.getClass().getMethod(var4).invoke(var0);
         } catch (NoSuchMethodException var6) {
         }
      }

      throw new NoSuchMethodException(var1 + "/" + var2);
   }

   private static Class<?> loadFirst(String... var0) throws ClassNotFoundException {
      for (String var4 : var0) {
         try {
            return Class.forName(var4);
         } catch (ClassNotFoundException var6) {
         }
      }

      throw new ClassNotFoundException(String.join(" or ", var0));
   }

   private static Object invokeStaticByNames(Class<?> var0, String[] var1, Class<?>[] var2, Object... var3) throws Exception {
      for (String var7 : var1) {
         try {
            return var0.getMethod(var7, var2).invoke(null, var3);
         } catch (NoSuchMethodException var9) {
         }
      }

      throw new NoSuchMethodException(var0.getName() + "." + String.join("/", var1));
   }

   private static String getArgument(Object var0, String var1) throws Exception {
      return String.valueOf(var0.getClass().getMethod("getArgument", String.class, Class.class).invoke(var0, var1, String.class));
   }

   private static Object invoke(Object var0, String var1) throws Exception {
      return var0.getClass().getMethod(var1).invoke(var0);
   }

   private static void send(Object var0, String var1) {
      try {
         Class var2 = loadFirst("net.minecraft.class_2561", "net.minecraft.text.Text");
         Object var3 = invokeStaticByNames(var2, new String[]{"literal", "method_43470"}, new Class[]{String.class}, var1);

         for (Method var7 : var0.getClass().getMethods()) {
            if ((var7.getName().equals("sendFeedback") || var7.getName().equals("method_9226"))
               && var7.getParameterCount() == 2
               && var7.getParameterTypes()[0].isAssignableFrom(Supplier.class)
               && var7.getParameterTypes()[1] == boolean.class) {
               var7.invoke(var0, (Supplier<Object>)() -> var3, false);
               return;
            }
         }

         for (Method var12 : var0.getClass().getMethods()) {
            if ((var12.getName().equals("sendError") || var12.getName().equals("method_9213"))
               && var12.getParameterCount() == 1
               && var12.getParameterTypes()[0].isAssignableFrom(var2)) {
               var12.invoke(var0, var3);
               return;
            }
         }
      } catch (Throwable var8) {
         VexVoicePlugin.LOGGER.log(Level.FINE, "Could not send VexVoice command feedback", var8);
      }
   }

   private static Object proxyObjectMethod(Object proxy, String name, Object[] args) {
      switch (name) {
         case "toString":
            return "VexVoice proxy";
         case "hashCode":
            return System.identityHashCode(proxy);
         case "equals":
            return args != null && args.length == 1 && proxy == args[0];
         default:
            return null;
      }
   }

   private interface BiAction {
      String run(Object var1, String var2) throws Exception;
   }

   private interface ContextAction {
      int run(Object var1, Object var2) throws Exception;
   }

   private interface TeamOnlyAction {
      String run(String var1) throws Exception;
   }

   private interface TeamPlayerAction {
      String run(String var1, String var2) throws Exception;
   }

   private interface TriAction {
      String run(Object var1, String var2, String var3) throws Exception;
   }
}
