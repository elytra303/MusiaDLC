package net.minecraft.util;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

public class DirectoryLock implements AutoCloseable {
   public static final String LOCK_FILE = "session.lock";
   private final FileChannel lockFile;
   private final FileLock lock;
   private static final ByteBuffer DUMMY;

   public static DirectoryLock create(final Path dir) throws IOException {
      Path lockPath = dir.resolve("session.lock");
      FileUtil.createDirectoriesSafe(dir);
      FileChannel lockFile = FileChannel.open(lockPath, StandardOpenOption.CREATE, StandardOpenOption.WRITE);

      try {
         lockFile.write(DUMMY.duplicate());
         lockFile.force(true);
         FileLock lock = lockFile.tryLock();
         if (lock == null) {
            throw DirectoryLock.LockException.alreadyLocked(lockPath);
         } else {
            return new DirectoryLock(lockFile, lock);
         }
      } catch (IOException local6) {
         try {
            lockFile.close();
         } catch (IOException local5) {
            local6.addSuppressed(local5);
         }

         throw local6;
      }
   }

   private DirectoryLock(final FileChannel lockFile, final FileLock lock) {
      this.lockFile = lockFile;
      this.lock = lock;
   }

   public void close() throws IOException {
      try {
         if (this.lock.isValid()) {
            this.lock.release();
         }
      } finally {
         if (this.lockFile.isOpen()) {
            this.lockFile.close();
         }
      }
   }

   public boolean isValid() {
      return this.lock.isValid();
   }

   public static boolean isLocked(final Path dir) throws IOException {
      Path lockPath = dir.resolve("session.lock");

      try {
         FileChannel lockFile = FileChannel.open(lockPath, StandardOpenOption.WRITE);

         boolean local4;
         try {
            FileLock maybeLock = lockFile.tryLock();

            try {
               local4 = maybeLock == null;
            } catch (Throwable local8) {
               if (maybeLock != null) {
                  try {
                     maybeLock.close();
                  } catch (Throwable local7) {
                     local8.addSuppressed(local7);
                  }
               }

               throw local8;
            }

            if (maybeLock != null) {
               maybeLock.close();
            }
         } catch (Throwable local9) {
            if (lockFile != null) {
               try {
                  lockFile.close();
               } catch (Throwable local6) {
                  local9.addSuppressed(local6);
               }
            }

            throw local9;
         }

         if (lockFile != null) {
            lockFile.close();
         }

         return local4;
      } catch (AccessDeniedException local10) {
         return true;
      } catch (NoSuchFileException local11) {
         return false;
      }
   }

   static {
      byte[] chars = "☃".getBytes(StandardCharsets.UTF_8);
      DUMMY = ByteBuffer.allocateDirect(chars.length);
      DUMMY.put(chars);
      DUMMY.flip();
   }

   public static class LockException extends IOException {
      private LockException(final Path path, final String message) {
         super(path.toAbsolutePath() + ": " + message);
      }

      public static DirectoryLock.LockException alreadyLocked(final Path path) {
         return new DirectoryLock.LockException(path, "already locked (possibly by other Minecraft instance?)");
      }
   }
}
