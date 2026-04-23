package net.minecraft.world.level.chunk.storage;

import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StreamTagVisitor;
import net.minecraft.util.ExceptionCollector;
import net.minecraft.util.FileUtil;
import net.minecraft.world.level.ChunkPos;
import org.jspecify.annotations.Nullable;

public final class RegionFileStorage implements AutoCloseable {
   public static final String ANVIL_EXTENSION = ".mca";
   private static final int MAX_CACHE_SIZE = 256;
   private final Long2ObjectLinkedOpenHashMap<RegionFile> regionCache = new Long2ObjectLinkedOpenHashMap();
   private final RegionStorageInfo info;
   private final Path folder;
   private final boolean sync;

   RegionFileStorage(final RegionStorageInfo info, final Path folder, final boolean sync) {
      this.folder = folder;
      this.sync = sync;
      this.info = info;
   }

   private RegionFile getRegionFile(final ChunkPos pos) throws IOException {
      long key = ChunkPos.pack(pos.getRegionX(), pos.getRegionZ());
      RegionFile region = (RegionFile)this.regionCache.getAndMoveToFirst(key);
      if (region != null) {
         return region;
      } else {
         if (this.regionCache.size() >= 256) {
            ((RegionFile)this.regionCache.removeLast()).close();
         }

         FileUtil.createDirectoriesSafe(this.folder);
         Path file = this.folder.resolve("r." + pos.getRegionX() + "." + pos.getRegionZ() + ".mca");
         RegionFile newRegion = new RegionFile(this.info, file, this.folder, this.sync);
         this.regionCache.putAndMoveToFirst(key, newRegion);
         return newRegion;
      }
   }

   public @Nullable CompoundTag read(final ChunkPos pos) throws IOException {
      RegionFile region = this.getRegionFile(pos);
      DataInputStream regionChunkInputStream = region.getChunkDataInputStream(pos);

      CompoundTag local8;
      label43: {
         try {
            if (regionChunkInputStream == null) {
               local8 = null;
               break label43;
            }

            local8 = NbtIo.read(regionChunkInputStream);
         } catch (Throwable local7) {
            if (regionChunkInputStream != null) {
               try {
                  regionChunkInputStream.close();
               } catch (Throwable local6) {
                  local7.addSuppressed(local6);
               }
            }

            throw local7;
         }

         if (regionChunkInputStream != null) {
            regionChunkInputStream.close();
         }

         return local8;
      }

      if (regionChunkInputStream != null) {
         regionChunkInputStream.close();
      }

      return local8;
   }

   public void scanChunk(final ChunkPos pos, final StreamTagVisitor scanner) throws IOException {
      RegionFile region = this.getRegionFile(pos);
      DataInputStream regionChunkInputStream = region.getChunkDataInputStream(pos);

      try {
         if (regionChunkInputStream != null) {
            NbtIo.parse(regionChunkInputStream, scanner, NbtAccounter.unlimitedHeap());
         }
      } catch (Throwable local8) {
         if (regionChunkInputStream != null) {
            try {
               regionChunkInputStream.close();
            } catch (Throwable local7) {
               local8.addSuppressed(local7);
            }
         }

         throw local8;
      }

      if (regionChunkInputStream != null) {
         regionChunkInputStream.close();
      }
   }

   protected void write(final ChunkPos pos, final @Nullable CompoundTag value) throws IOException {
      if (!SharedConstants.DEBUG_DONT_SAVE_WORLD) {
         RegionFile region = this.getRegionFile(pos);
         if (value == null) {
            region.clear(pos);
         } else {
            DataOutputStream output = region.getChunkDataOutputStream(pos);

            try {
               NbtIo.write(value, output);
            } catch (Throwable local8) {
               if (output != null) {
                  try {
                     output.close();
                  } catch (Throwable local7) {
                     local8.addSuppressed(local7);
                  }
               }

               throw local8;
            }

            if (output != null) {
               output.close();
            }
         }
      }
   }

   public void close() throws IOException {
      ExceptionCollector<IOException> exception = new ExceptionCollector();
      ObjectIterator local2 = this.regionCache.values().iterator();

      while (local2.hasNext()) {
         RegionFile regionFile = (RegionFile)local2.next();

         try {
            regionFile.close();
         } catch (IOException local5) {
            exception.add(local5);
         }
      }

      exception.throwIfPresent();
   }

   public void flush() throws IOException {
      ObjectIterator local1 = this.regionCache.values().iterator();

      while (local1.hasNext()) {
         RegionFile regionFile = (RegionFile)local1.next();
         regionFile.flush();
      }
   }

   public RegionStorageInfo info() {
      return this.info;
   }
}
