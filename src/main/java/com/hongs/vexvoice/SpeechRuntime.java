package com.hongs.vexvoice;

import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

final class SpeechRuntime {
   private static final String VOSK_URL = "https://repo.maven.apache.org/maven2/com/alphacephei/vosk/0.3.45/vosk-0.3.45.jar";
   private static final String JNA_URL = "https://repo.maven.apache.org/maven2/net/java/dev/jna/jna/5.7.0/jna-5.7.0.jar";
   private static final String MODEL_URL = "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip";
   private final Path runtimeDir;
   private final Path modelDir;
   private final AtomicBoolean ready = new AtomicBoolean(false);
   private volatile Object model;
   private volatile URLClassLoader classLoader;
   private volatile Class<?> recognizerClass;

   SpeechRuntime(Path var1) {
      this.runtimeDir = var1;
      this.modelDir = var1.resolve("vosk-model-small-en-us-0.15");
   }

   void initializeAsync() {
      Thread var1 = new Thread(this::initialize, "VexVoice-Setup");
      var1.setDaemon(true);
      var1.start();
   }

   boolean isReady() {
      return this.ready.get();
   }

   private void initialize() {
      try {
         Files.createDirectories(this.runtimeDir);
         Path var1 = this.runtimeDir.resolve("vosk-0.3.45.jar");
         Path var2 = this.runtimeDir.resolve("jna-5.7.0.jar");
         downloadIfMissing("https://repo.maven.apache.org/maven2/com/alphacephei/vosk/0.3.45/vosk-0.3.45.jar", var1);
         downloadIfMissing("https://repo.maven.apache.org/maven2/net/java/dev/jna/jna/5.7.0/jna-5.7.0.jar", var2);
         if (!Files.exists(this.modelDir.resolve("conf/model.conf"))) {
            Path var3 = this.runtimeDir.resolve("vosk-model-small-en-us-0.15.zip");
            downloadIfMissing("https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip", var3);
            extractZipSafely(var3, this.runtimeDir);
         }

         this.classLoader = new URLClassLoader(new URL[]{var2.toUri().toURL(), var1.toUri().toURL()}, this.getClass().getClassLoader());
         Class var5 = this.classLoader.loadClass("org.vosk.Model");
         this.recognizerClass = this.classLoader.loadClass("org.vosk.Recognizer");
         this.model = var5.getConstructor(String.class).newInstance(this.modelDir.toString());
         this.ready.set(true);
         VexVoicePlugin.LOGGER.info("Offline English speech recognition is ready.");
      } catch (Throwable var4) {
         VexVoicePlugin.LOGGER
            .log(Level.SEVERE, "Could not initialize offline speech recognition. Check server internet access and config/vexvoice/runtime.", var4);
      }
   }

   Object newRecognizer() throws Exception {
      if (!this.ready.get()) {
         throw new IllegalStateException("Vosk is not ready");
      }

      Constructor var1 = this.recognizerClass.getConstructor(this.model.getClass(), float.class);
      return var1.newInstance(this.model, 16000.0F);
   }

   boolean acceptWaveForm(Object var1, byte[] var2) throws Exception {
      Method var3 = this.recognizerClass.getMethod("acceptWaveForm", byte[].class, int.class);
      return (Boolean)var3.invoke(var1, var2, var2.length);
   }

   String result(Object var1) throws Exception {
      String var2 = (String)this.recognizerClass.getMethod("getResult").invoke(var1);
      return jsonStringField(var2, "text");
   }

   String finish(Object var1) throws Exception {
      String var2 = (String)this.recognizerClass.getMethod("getFinalResult").invoke(var1);
      return jsonStringField(var2, "text");
   }

   void closeRecognizer(Object var1) {
      try {
         this.recognizerClass.getMethod("close").invoke(var1);
      } catch (Throwable var3) {
      }
   }

   private static void downloadIfMissing(String var0, Path var1) throws Exception {
      if (!Files.isRegularFile(var1) || Files.size(var1) <= 0L) {
         Files.createDirectories(var1.getParent());
         Path var2 = var1.resolveSibling(var1.getFileName() + ".part");
         VexVoicePlugin.LOGGER.info("Downloading " + var1.getFileName() + " for offline voice recognition...");
         HttpURLConnection var3 = (HttpURLConnection)new URL(var0).openConnection();
         var3.setConnectTimeout(15000);
         var3.setReadTimeout(60000);
         var3.setRequestProperty("User-Agent", "VexVoice-Commander/0.1.0");

         try (InputStream var4 = var3.getInputStream()) {
            Files.copy(var4, var2, StandardCopyOption.REPLACE_EXISTING);
         } finally {
            var3.disconnect();
         }

         if (Files.size(var2) < 1024L) {
            throw new IllegalStateException("Downloaded file was unexpectedly small: " + var1.getFileName());
         }

         Files.move(var2, var1, StandardCopyOption.REPLACE_EXISTING);
      }
   }

   private static void extractZipSafely(Path var0, Path var1) throws Exception {
      Path var2 = var1.toAbsolutePath().normalize();
      ZipInputStream var3 = new ZipInputStream(Files.newInputStream(var0));

      try {
         byte[] var5 = new byte[16384];

         ZipEntry var4;
         while ((var4 = var3.getNextEntry()) != null) {
            Path var6 = var2.resolve(var4.getName()).normalize();
            if (!var6.startsWith(var2)) {
               throw new SecurityException("Unsafe path in speech model archive");
            }

            if (var4.isDirectory()) {
               Files.createDirectories(var6);
            } else {
               Files.createDirectories(var6.getParent());

               int var8;
               try (OutputStream var7 = Files.newOutputStream(var6)) {
                  while ((var8 = var3.read(var5)) >= 0) {
                     if (var8 > 0) {
                        var7.write(var5, 0, var8);
                     }
                  }
               }
            }

            var3.closeEntry();
         }
      } catch (Throwable var13) {
         try {
            var3.close();
         } catch (Throwable var10) {
            var13.addSuppressed(var10);
         }

         throw var13;
      }

      var3.close();
      if (!Files.exists(var1.resolve("vosk-model-small-en-us-0.15/conf/model.conf"))) {
         throw new IllegalStateException("Speech model ZIP did not contain the expected English model folder");
      }
   }

   private static String jsonStringField(String var0, String var1) {
      String var2 = "\"" + var1 + "\"";
      int var3 = var0.indexOf(var2);
      if (var3 < 0) {
         return "";
      }

      int var4 = var0.indexOf(58, var3 + var2.length());
      int var5 = var4 < 0 ? -1 : var0.indexOf(34, var4 + 1);
      if (var5 < 0) {
         return "";
      }

      StringBuilder var6 = new StringBuilder();
      boolean var7 = false;

      for (int var8 = var5 + 1; var8 < var0.length(); var8++) {
         char var9 = var0.charAt(var8);
         if (var7) {
            switch (var9) {
               case '"':
               case '/':
               case '\\':
                  var6.append(var9);
                  break;
               case 'n':
                  var6.append('\n');
                  break;
               case 'r':
                  var6.append('\r');
                  break;
               case 't':
                  var6.append('\t');
                  break;
               case 'u':
                  if (var8 + 4 < var0.length()) {
                     var6.append((char)Integer.parseInt(var0.substring(var8 + 1, var8 + 5), 16));
                     var8 += 4;
                  }
                  break;
               default:
                  var6.append(var9);
            }

            var7 = false;
         } else if (var9 == '\\') {
            var7 = true;
         } else {
            if (var9 == '"') {
               break;
            }

            var6.append(var9);
         }
      }

      return var6.toString().trim();
   }
}
