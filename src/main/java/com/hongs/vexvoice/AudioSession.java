package com.hongs.vexvoice;

import de.maxhenkel.voicechat.api.opus.OpusDecoder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.logging.Level;

final class AudioSession {
   private static final long END_OF_UTTERANCE_IDLE_MS = 700L;
   private final OpusDecoder decoder;
   private final SpeechRuntime runtime;
   private final Consumer<String> transcripts;
   private final ArrayBlockingQueue<byte[]> packets = new ArrayBlockingQueue<>(80);
   private final AtomicBoolean running = new AtomicBoolean(true);
   private final Thread worker;
   private volatile long lastPacketMillis = System.currentTimeMillis();

   AudioSession(OpusDecoder var1, SpeechRuntime var2, Consumer<String> var3) {
      this.decoder = var1;
      this.runtime = var2;
      this.transcripts = var3;
      this.worker = new Thread(this::run, "VexVoice-Audio");
      this.worker.setDaemon(true);
      this.worker.start();
   }

   long lastPacketMillis() {
      return this.lastPacketMillis;
   }

   void offer(byte[] var1, long var2) {
      this.lastPacketMillis = var2;
      if (!this.packets.offer((byte[])var1.clone())) {
         this.packets.poll();
         this.packets.offer((byte[])var1.clone());
      }
   }

   void close() {
      if (this.running.compareAndSet(true, false)) {
         this.worker.interrupt();
      }
   }

   private void run() {
      Object var1 = null;
      boolean var2 = false;
      long var3 = 0L;
      long var5 = 0L;

      try {
         var1 = this.runtime.newRecognizer();

         while (this.running.get()) {
            byte[] var7 = this.packets.poll(100L, TimeUnit.MILLISECONDS);
            if (var7 != null) {
               short[] var8 = this.decoder.decode(var7);
               if (var8 != null && var8.length > 0) {
                  byte[] var9 = downsample48kTo16k(var8);
                  if (var9.length > 0) {
                     var2 = true;
                     var3 = System.currentTimeMillis();
                     var5 += var9.length / 32;
                     if (this.runtime.acceptWaveForm(var1, var9)) {
                        this.deliver(this.runtime.result(var1), var5);
                        var5 = 0L;
                        var2 = false;
                     }
                  }
               }
            } else if (var2 && System.currentTimeMillis() - var3 >= 700L) {
               this.deliver(this.runtime.finish(var1), var5);
               var5 = 0L;
               this.runtime.closeRecognizer(var1);
               var1 = this.runtime.newRecognizer();
               var2 = false;
            }
         }
      } catch (InterruptedException var20) {
         Thread.currentThread().interrupt();
      } catch (Throwable var21) {
         VexVoicePlugin.LOGGER.log(Level.WARNING, "Audio recognition failed for a voice session", var21);
      } finally {
         if (var1 != null) {
            this.runtime.closeRecognizer(var1);
         }

         try {
            this.decoder.close();
         } catch (Throwable var19) {
         }
      }
   }

   private void deliver(String var1, long var2) {
      if (var1 != null && !var1.isBlank()) {
         this.transcripts.accept(var1.trim());
      } else if (var2 >= 300L) {
         VexVoicePlugin.LOGGER
            .info("VexVoice received about " + var2 + " ms of microphone audio but the speech model returned no words (too quiet, noisy, or not speech).");
      }
   }

   private static byte[] downsample48kTo16k(short[] var0) {
      int var1 = var0.length / 3;
      if (var1 == 0) {
         return new byte[0];
      }

      ByteBuffer var2 = ByteBuffer.allocate(var1 * 2).order(ByteOrder.LITTLE_ENDIAN);

      for (int var3 = 0; var3 < var1; var3++) {
         int var4 = var3 * 3;
         int var5 = (var0[var4] + var0[var4 + 1] + var0[var4 + 2]) / 3;
         var2.putShort((short)var5);
      }

      return var2.array();
   }
}
