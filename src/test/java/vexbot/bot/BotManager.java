package vexbot.bot;

import java.util.HashMap;
import java.util.Map;

/** Test double for VexBot's BotManager (only what VexVoice touches for attack orders). */
public final class BotManager {
   public static final Map<String, String> TARGETS = new HashMap<>();
   public static boolean rejectSets;

   public static void setAttackTarget(String bot, String target) {
      if (!rejectSets) {
         TARGETS.put(bot, target);
      }
   }

   public static void clearAttackTarget(String bot) {
      TARGETS.remove(bot);
   }

   public static String getAttackTarget(String bot) {
      return TARGETS.get(bot);
   }
}
