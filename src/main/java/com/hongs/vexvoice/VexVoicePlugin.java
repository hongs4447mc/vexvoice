package com.hongs.vexvoice;

import de.maxhenkel.voicechat.api.ServerPlayer;
import de.maxhenkel.voicechat.api.VoicechatApi;
import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.MicrophonePacketEvent;
import de.maxhenkel.voicechat.api.events.PlayerDisconnectedEvent;
import de.maxhenkel.voicechat.api.packets.MicrophonePacket;
import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class VexVoicePlugin implements VoicechatPlugin {
   static final Logger LOGGER = Logger.getLogger("VexVoice");
   private final ConcurrentMap<UUID, AudioSession> sessions = new ConcurrentHashMap<>();
   private final Set<UUID> announcedAudio = ConcurrentHashMap.newKeySet();
   private final Set<UUID> announcedDenied = ConcurrentHashMap.newKeySet();
   private volatile VoicechatServerApi voiceApi;
   private volatile VoiceConfig config;
   private volatile SpeechRuntime speechRuntime;
   private volatile CommandDispatcher dispatcher;

   public String getPluginId() {
      return "vexvoice";
   }

   public void initialize(VoicechatApi var1) {
      if (var1 instanceof VoicechatServerApi var2) {
         this.voiceApi = var2;
         this.config = VoiceConfig.load(Path.of("config", "vexvoice"));
         this.dispatcher = new CommandDispatcher(this.config);
         VoiceLeaderCommands.register(this.config);
         this.speechRuntime = new SpeechRuntime(Path.of("config", "vexvoice", "runtime"));
         this.speechRuntime.initializeAsync();
         LOGGER.info("VexVoice 0.1.8 initialized. Speech model/dependencies are being prepared in config/vexvoice/runtime.");
         LOGGER.info("Voice command access is controlled by per-team leader lists. Server operators can manage leaders with /vexbot team <team> leaders.");
      } else {
         LOGGER.severe("VexVoice requires the Simple Voice Chat server API; plugin disabled.");
      }
   }

   public void registerEvents(EventRegistration var1) {
      var1.registerEvent(MicrophonePacketEvent.class, this::onMicrophonePacket);
      var1.registerEvent(PlayerDisconnectedEvent.class, var1x -> {
         UUID var2 = var1x.getPlayerUuid();
         AudioSession var3 = this.sessions.remove(var2);
         if (var3 != null) {
            var3.close();
         }

         this.announcedAudio.remove(var2);
         this.announcedDenied.remove(var2);
         CommandDispatcher disconnectDispatcher = this.dispatcher;
         if (disconnectDispatcher != null) {
            disconnectDispatcher.forget(var2);
         }
      });
   }

   private void onMicrophonePacket(MicrophonePacketEvent var1) {
      VoicechatServerApi var2 = this.voiceApi;
      SpeechRuntime var3 = this.speechRuntime;
      VoiceConfig var4 = this.config;
      if (var2 != null && var3 != null && var4 != null && var3.isReady()) {
         try {
            VoicechatConnection var5 = var1.getSenderConnection();
            if (var5 == null || var5.getPlayer() == null) {
               return;
            }

            ServerPlayer var6 = var5.getPlayer();
            UUID var7 = var6.getUuid();
            if (var7 == null) {
               return;
            }

            CommandDispatcher var8 = this.dispatcher;
            if (var8 == null || !var8.mayListen(var6)) {
               if (this.announcedDenied.add(var7)) {
                  LOGGER.warning(
                     "Ignoring microphone audio from "
                        + playerLabel(var6)
                        + ": player is not a voice leader of any team (and not allowlisted). Use /vexbot team <team> leaders <player>."
                  );
                  if (var8 != null) {
                     var8.notifyNotLeader(var6);
                  }
               }

               return;
            }

            byte[] var9 = ((MicrophonePacket)var1.getPacket()).getOpusEncodedData();
            if (var9 == null || var9.length == 0) {
               return;
            }

            if (this.announcedAudio.add(var7)) {
               var8.learn(var6);
               LOGGER.info("Receiving Simple Voice Chat microphone audio from " + playerLabel(var6) + ". VexVoice is listening.");
            }

            long var10 = System.currentTimeMillis();
            this.sessions.entrySet().removeIf(var2x -> {
               if (var10 - var2x.getValue().lastPacketMillis() > 90000L) {
                  var2x.getValue().close();
                  return true;
               } else {
                  return false;
               }
            });
            AudioSession var12 = this.sessions.computeIfAbsent(var7, var5x -> {
               LOGGER.info("Started offline speech recognition session for " + playerLabel(var6) + ".");
               return new AudioSession(var2.createDecoder(), var3, var3xx -> {
                  VoicechatConnection var4xx = var2.getConnectionOf(var7);
                  CommandDispatcher var5xx = this.dispatcher;
                  if (var4xx != null && var4xx.getPlayer() != null && var5xx != null) {
                     LOGGER.info("Recognized speech from " + playerLabel(var4xx.getPlayer()) + ": " + var3xx);
                     var5xx.accept(var4xx.getPlayer(), var3xx);
                  }
               });
            });
            var12.offer(var9, var10);
         } catch (Throwable var13) {
            LOGGER.log(Level.FINE, "Ignoring malformed voice packet", var13);
         }
      }
   }

   private static String playerLabel(ServerPlayer var0) {
      try {
         Object var1 = var0.getPlayer();
         Object var2 = var1.getClass().getMethod("getGameProfile").invoke(var1);
         Object var3 = var2.getClass().getMethod("getName").invoke(var2);
         return String.valueOf(var3);
      } catch (Throwable var4) {
         return String.valueOf(var0.getUuid());
      }
   }
}
