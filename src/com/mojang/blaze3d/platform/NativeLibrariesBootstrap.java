package com.mojang.blaze3d.platform;

import com.google.common.base.Stopwatch;
import com.google.common.primitives.Ints;
import com.mojang.datafixers.util.Pair;
import com.mojang.logging.LogUtils;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import net.minecraft.CrashReport;
import net.minecraft.CrashReportCategory;
import net.minecraft.CrashReportDetail;
import net.minecraft.ReportedException;
import net.minecraft.SharedConstants;
import net.minecraft.SuppressForbidden;
import net.minecraft.util.NativeModuleLister;
import net.minecraft.util.RandomSource;
import org.apache.commons.io.output.TeeOutputStream;
import org.jspecify.annotations.Nullable;
import org.lwjgl.Version;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.openal.ALC;
import org.lwjgl.opengl.GL;
import org.lwjgl.stb.STBImage;
import org.lwjgl.system.Configuration;
import org.lwjgl.system.Library;
import org.lwjgl.system.Platform;
import org.lwjgl.util.freetype.FreeType;
import org.lwjgl.util.shaderc.Shaderc;
import org.lwjgl.util.spvc.Spvc;
import org.lwjgl.util.tinyfd.TinyFileDialogs;
import org.lwjgl.util.vma.Vma;
import org.lwjgl.vulkan.VK;
import org.slf4j.Logger;

public class NativeLibrariesBootstrap {
   private static final Logger LOGGER = LogUtils.getLogger();
   private static final HexFormat HEX_FORMAT = HexFormat.of().withUpperCase();

   public static void loadLibraries() throws IOException {
      Stopwatch stopwatch = Stopwatch.createStarted();
      configureLWJGLLibraryPath();
      createAndCheckDirectory((String)Configuration.SHARED_LIBRARY_EXTRACT_PATH.get(""));
      createAndCheckDirectory(System.getProperty("jna.tmpdir", ""));
      createAndCheckDirectory(System.getProperty("io.netty.native.workdir", ""));
      Boolean originalDebugLoader = (Boolean)Configuration.DEBUG_LOADER.get();
      Configuration.DEBUG_LOADER.set(true);
      Supplier<String> stopCapturing = setupLWJGLCapture();

      try {
         if (SharedConstants.DEBUG_SIMULATE_LIBRARY_LOAD_FAILURE) {
            throw new UnsatisfiedLinkError("Simulated debug crash");
         }

         loadLibrary(stopCapturing, "LWJGL system", NativeLibrariesBootstrap::loadLWJGLSystem);
         loadLibrary(stopCapturing, "GLFW", NativeLibrariesBootstrap::loadGlfw);
         loadLibrary(stopCapturing, "OpenGL", NativeLibrariesBootstrap::loadOpenGL);
         loadLibrary(stopCapturing, "OpenAL", NativeLibrariesBootstrap::loadOpenAL);
         loadLibrary(stopCapturing, "STB", NativeLibrariesBootstrap::loadSTB);
         loadLibrary(stopCapturing, "tinyfd", NativeLibrariesBootstrap::loadTinyFD);
         loadLibrary(stopCapturing, "freetype", NativeLibrariesBootstrap::loadFreeType);
         loadLibrary(stopCapturing, "Vulkan", NativeLibrariesBootstrap::loadVulkan);
         loadLibrary(stopCapturing, "shaderc", NativeLibrariesBootstrap::loadShaderc);
         loadLibrary(stopCapturing, "spvc", NativeLibrariesBootstrap::loadSpvc);
         loadLibrary(stopCapturing, "vma", NativeLibrariesBootstrap::loadVma);
      } finally {
         stopCapturing.get();
         Configuration.DEBUG_LOADER.set(originalDebugLoader);
      }

      long elapsed = stopwatch.stop().elapsed(TimeUnit.MILLISECONDS);
      LOGGER.debug("Library load time: {} ms", elapsed);
   }

   private static void createAndCheckDirectory(final String libraryDir) throws IOException {
      if (!libraryDir.isEmpty()) {
         Path libraryDirPath = Path.of(libraryDir);
         Files.createDirectories(libraryDirPath);
         RandomSource randomSource = RandomSource.createThreadLocalInstance();
         String trollFileName = System.mapLibraryName("VeryImportant" + randomSource.nextInt(9999));
         Path probeFile = libraryDirPath.resolve(trollFileName);
         byte[] expectedBytes = Ints.toByteArray(randomSource.nextInt());
         Files.write(probeFile, expectedBytes, new OpenOption[0]);

         try {
            FileChannel fc = FileChannel.open(probeFile);

            try {
               FileLock lock = tryLock(fc);

               try {
                  if (lock == null) {
                     throw new IOException("Failed to lock " + probeFile);
                  }

                  byte[] readBytes = Channels.newInputStream(fc).readAllBytes();
                  if (!Arrays.equals(expectedBytes, readBytes)) {
                     throw new IOException(
                        "Unexpected probe file contents, expected '"
                           + HEX_FORMAT.formatHex(expectedBytes)
                           + "', but got '"
                           + HEX_FORMAT.formatHex(readBytes)
                           + "'"
                     );
                  }
               } catch (Throwable local18) {
                  if (lock != null) {
                     try {
                        lock.close();
                     } catch (Throwable local17) {
                        local18.addSuppressed(local17);
                     }
                  }

                  throw local18;
               }

               if (lock != null) {
                  lock.close();
               }
            } catch (Throwable local19) {
               if (fc != null) {
                  try {
                     fc.close();
                  } catch (Throwable local16) {
                     local19.addSuppressed(local16);
                  }
               }

               throw local19;
            }

            if (fc != null) {
               fc.close();
            }
         } finally {
            Files.delete(probeFile);
         }
      }
   }

   private static @Nullable FileLock tryLock(final FileChannel fc) throws IOException {
      for (int i = 0; i < 5; i++) {
         FileLock lock = fc.tryLock(0L, Long.MAX_VALUE, true);
         if (lock != null) {
            return lock;
         }

         try {
            Thread.sleep(10L);
         } catch (InterruptedException local4) {
            break;
         }
      }

      return null;
   }

   private static void configureLWJGLLibraryPath() {
      String libraryPathString = (String)Configuration.SHARED_LIBRARY_EXTRACT_PATH.get();
      if (libraryPathString != null) {
         String version = Version.getVersion().replace(' ', '-');
         String arch = Platform.getArchitecture().name().toLowerCase(Locale.ROOT);
         Path newLibraryDir = Path.of(libraryPathString).resolve(version, new String[]{arch});
         Configuration.SHARED_LIBRARY_EXTRACT_PATH.set(newLibraryDir.toString());
      }
   }

   @SuppressForbidden(reason = "System.out needed before bootstrap")
   private static Supplier<String> setupLWJGLCapture() {
      if (Configuration.DEBUG_STREAM.get() == null && !(Boolean)Configuration.DEBUG.get(false)) {
         NativeLibrariesBootstrap.CapturingPrintStream capturingPrintStream = new NativeLibrariesBootstrap.CapturingPrintStream(System.out);
         Configuration.DEBUG_STREAM.set(capturingPrintStream);
         capturingPrintStream.startCapturing();
         return capturingPrintStream::stopCapturing;
      } else {
         return () -> "<LWJGL debug enabled, not capturing>";
      }
   }

   private static void loadLibrary(final Supplier<String> debugCapture, final String name, final Runnable loader) {
      try {
         LOGGER.debug("Loading {}", name);
         loader.run();
      } catch (Throwable local11) {
         CrashReport crashReport = CrashReport.forThrowable(local11, "Loading library " + name);
         CrashReportCategory libraryInfoCategory = crashReport.addCategory("Library directory contents");
         String systemPropertyDir = System.getProperty("java.library.path", "");
         String lwjglPropertyDir = (String)Objects.requireNonNull((String)Configuration.LIBRARY_PATH.get(), "");
         if (systemPropertyDir.equals(lwjglPropertyDir)) {
            libraryInfoCategory.setDetail("Contents of shared library directory", (CrashReportDetail<String>)(() -> listLibrariesDirectory(systemPropertyDir)));
         } else {
            libraryInfoCategory.setDetail("Contents of java.library.path ", (CrashReportDetail<String>)(() -> listLibrariesDirectory(systemPropertyDir)));
            libraryInfoCategory.setDetail("Contents of org.lwjgl.librarypath", (CrashReportDetail<String>)(() -> listLibrariesDirectory(lwjglPropertyDir)));
         }

         CrashReportCategory lwjglDebugLog = crashReport.addCategory("LWJGL debug log");

         try {
            lwjglDebugLog.setDetail("Log", debugCapture.get());
         } catch (Throwable local10) {
            lwjglDebugLog.setDetail("Log", local10);
         }

         throw new ReportedException(crashReport);
      }
   }

   private static String listLibrariesDirectory(final @Nullable String libraryDirProperty) throws IOException {
      if (libraryDirProperty == null || libraryDirProperty.isEmpty()) {
         return "<not set>";
      } else if (libraryDirProperty.contains(";")) {
         return "<multiple directories>";
      } else {
         Path libraryDirPath = Path.of(libraryDirProperty);
         if (!Files.isDirectory(libraryDirPath, new LinkOption[0])) {
            return "<not a directory>";
         } else {
            List<Pair<Path, String>> contents = new ArrayList();
            DirectoryStream<Path> libraryDir = Files.newDirectoryStream(libraryDirPath);

            try {
               for (Path dirEntry : libraryDir) {
                  contents.add(Pair.of(dirEntry, identifyFileContents(dirEntry)));
               }
            } catch (Throwable local7) {
               if (libraryDir != null) {
                  try {
                     libraryDir.close();
                  } catch (Throwable local6) {
                     local7.addSuppressed(local6);
                  }
               }

               throw local7;
            }

            if (libraryDir != null) {
               libraryDir.close();
            }

            return contents.isEmpty()
               ? "<empty>"
               : "\n"
                  + (String)contents.stream()
                     .map(s -> "\t\t" + ((Path)s.getFirst()).getFileName() + ": " + (String)s.getSecond())
                     .collect(Collectors.joining("\n"));
         }
      }
   }

   private static String identifyFileContents(final Path path) {
      try {
         if (Files.isRegularFile(path, new LinkOption[0])) {
            if (path.getFileName().toString().endsWith(".dll")) {
               Optional<String> detailedModuleInfo = NativeModuleLister.tryGetModuleVersion(path.toString())
                  .map(NativeModuleLister.NativeModuleVersion::toString);
               if (detailedModuleInfo.isPresent()) {
                  return "module: " + (String)detailedModuleInfo.get();
               }
            }

            return (String)Objects.requireNonNullElse(Files.probeContentType(path), "unknown type");
         } else {
            return "not a file";
         }
      } catch (Throwable local2) {
         LOGGER.warn("Failed to get details of file {}", path, local2);
         return "error: " + local2.getMessage();
      }
   }

   private static void loadLWJGLSystem() {
      Library.initialize();
   }

   private static void loadGlfw() {
      Objects.requireNonNull(GLFW.getLibrary());
   }

   private static void loadOpenGL() {
      Objects.requireNonNull(GL.getFunctionProvider());
   }

   private static void loadOpenAL() {
      Objects.requireNonNull(ALC.getFunctionProvider());
   }

   private static void loadSTB() {
      String lastStbError = STBImage.stbi_failure_reason();
      if (lastStbError != null) {
         throw new IllegalStateException("No error expected, but got " + lastStbError);
      }
   }

   private static void loadVulkan() {
      Objects.requireNonNull(VK.getFunctionProvider());
   }

   private static void loadShaderc() {
      Objects.requireNonNull(Shaderc.getLibrary());
   }

   private static void loadSpvc() {
      Objects.requireNonNull(Spvc.getLibrary());
   }

   private static void loadVma() {
      try {
         Vma.class.getFields();
      } catch (Exception local1) {
      }
   }

   private static void loadTinyFD() {
      Objects.requireNonNull(TinyFileDialogs.tinyfd_getGlobalChar("tinyfd_version"));
   }

   private static void loadFreeType() {
      Objects.requireNonNull(FreeType.getLibrary());
   }

   private static class CapturingPrintStream extends PrintStream {
      private final NativeLibrariesBootstrap.CapturingStream collector;

      public CapturingPrintStream(final OutputStream out) {
         NativeLibrariesBootstrap.CapturingStream logStream = new NativeLibrariesBootstrap.CapturingStream();
         super(new TeeOutputStream(out, logStream), false, StandardCharsets.UTF_8);
         this.collector = logStream;
      }

      public synchronized void startCapturing() {
         this.collector.buffer = new ByteArrayOutputStream();
      }

      public synchronized String stopCapturing() {
         ByteArrayOutputStream buffer = this.collector.buffer;
         this.collector.buffer = null;
         return buffer != null ? buffer.toString(StandardCharsets.UTF_8) : "";
      }
   }

   private static class CapturingStream extends OutputStream {
      private @Nullable ByteArrayOutputStream buffer;

      public void write(final byte[] b, final int off, final int len) {
         if (this.buffer != null) {
            this.buffer.write(b, off, len);
         }
      }

      public void write(final int b) {
         if (this.buffer != null) {
            this.buffer.write(b);
         }
      }
   }
}
