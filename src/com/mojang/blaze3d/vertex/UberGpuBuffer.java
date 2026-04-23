package com.mojang.blaze3d.vertex;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.datafixers.util.Pair;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import net.minecraft.util.VisibleForDebug;
import net.minecraft.util.profiling.Profiler;
import net.minecraft.util.profiling.Zone;
import org.jspecify.annotations.Nullable;

public class UberGpuBuffer<T> implements AutoCloseable {
   @GpuBuffer.Usage
   private final int bufferUsage;
   private final int heapSize;
   private final int alignSize;
   private final String name;
   private final List<Pair<TlsfAllocator, UberGpuBuffer.UberGpuBufferHeap>> nodes = new ArrayList();
   private final StagingBuffer stagingBuffer;
   private final Object2ObjectOpenHashMap<T, UberGpuBuffer.StagedAllocationEntry<? extends T>> stagedAllocations = new Object2ObjectOpenHashMap(32);
   private final ObjectOpenHashSet<T> skippedStagedAllocations = new ObjectOpenHashSet(32);
   private final Map<T, TlsfAllocator.Allocation> allocationMap = new HashMap(256);

   public UberGpuBuffer(final String name, @GpuBuffer.Usage final int bufferUsage, final int heapSize, final int alignSize, final StagingBuffer stagingBuffer) {
      this.name = "UberBuffer " + name;
      this.bufferUsage = bufferUsage;
      this.heapSize = heapSize;
      this.alignSize = alignSize;
      this.stagingBuffer = stagingBuffer;
   }

   public <U extends T> boolean addAllocation(final U allocationKey, final UberGpuBuffer.UploadCallback<U> callback, final ByteBuffer buffer) {
      StagingBuffer.BufferHandle handle = this.stagingBuffer.tryAppend(buffer);
      if (handle == null) {
         return false;
      } else {
         UberGpuBuffer.StagedAllocationEntry<U> entry = new UberGpuBuffer.StagedAllocationEntry<>(handle, callback);
         UberGpuBuffer.StagedAllocationEntry<? extends T> oldEntry = (UberGpuBuffer.StagedAllocationEntry<? extends T>)this.stagedAllocations
            .put(allocationKey, entry);
         if (oldEntry != null) {
            oldEntry.close();
         }

         return true;
      }
   }

   public boolean uploadStagedAllocations(final GpuDevice gpuDevice, final StagingBuffer.Uploader uploader) {
      uploader.checkValidFor(this.stagingBuffer);
      ObjectIterator newHeapCreatedOrDestroyed = this.stagedAllocations.keySet().iterator();

      while (newHeapCreatedOrDestroyed.hasNext()) {
         T key = (T)newHeapCreatedOrDestroyed.next();
         this.freeAllocation(key);
      }

      boolean newHeapCreatedOrDestroyedx = false;

      try (Zone local22 = Profiler.get().zone("Upload staged allocations")) {
         ObjectIterator node = this.stagedAllocations.entrySet().iterator();

         while (node.hasNext()) {
            Entry<T, UberGpuBuffer.StagedAllocationEntry<? extends T>> entry = (Entry<T, UberGpuBuffer.StagedAllocationEntry<? extends T>>)node.next();

            try (UberGpuBuffer.StagedAllocationEntry<? extends T> staged = (UberGpuBuffer.StagedAllocationEntry<? extends T>)entry.getValue()) {
               long allocationSize = staged.buffer.size();
               if (!this.skippedStagedAllocations.contains(entry.getKey())) {
                  TlsfAllocator.Allocation allocation = null;

                  for (Pair<TlsfAllocator, UberGpuBuffer.UberGpuBufferHeap> nodex : this.nodes) {
                     allocation = ((TlsfAllocator)nodex.getFirst()).allocate(allocationSize, this.alignSize);
                     if (allocation != null) {
                        break;
                     }
                  }

                  if (allocation == null) {
                     try (Zone local25 = Profiler.get().zone("Create new heap")) {
                        assert allocationSize <= (long)this.heapSize;

                        String heapName = String.format(Locale.ROOT, "%s %d", this.name, this.nodes.size());
                        UberGpuBuffer.UberGpuBufferHeap newHeap = new UberGpuBuffer.UberGpuBufferHeap(this.heapSize, gpuDevice, this.bufferUsage, heapName);
                        TlsfAllocator newTlsfAllocator = new TlsfAllocator(newHeap);
                        this.nodes.add(new Pair(newTlsfAllocator, newHeap));
                        allocation = newTlsfAllocator.allocate(allocationSize, this.alignSize);
                        newHeapCreatedOrDestroyedx = true;
                     }
                  }

                  if (allocation != null) {
                     TlsfAllocator.Heap allocationHeap = allocation.getHeap();
                     GpuBuffer allocationDestBuffer = ((UberGpuBuffer.UberGpuBufferHeap)allocationHeap).gpuBuffer;
                     uploader.copyTo(staged.buffer, allocationDestBuffer, allocation.getOffsetFromHeap());
                     this.allocationMap.put(entry.getKey(), allocation);
                     runCallbackUnchecked(entry.getKey(), (UberGpuBuffer.StagedAllocationEntry)entry.getValue());
                  }
               }
            }
         }

         this.stagedAllocations.clear();
         this.skippedStagedAllocations.clear();
      }

      Iterator<Pair<TlsfAllocator, UberGpuBuffer.UberGpuBufferHeap>> iterator = this.nodes.iterator();

      while (iterator.hasNext()) {
         Pair<TlsfAllocator, UberGpuBuffer.UberGpuBufferHeap> nodex = (Pair<TlsfAllocator, UberGpuBuffer.UberGpuBufferHeap>)iterator.next();
         if (((TlsfAllocator)nodex.getFirst()).isCompletelyFree()) {
            ((UberGpuBuffer.UberGpuBufferHeap)nodex.getSecond()).gpuBuffer.close();
            iterator.remove();
            newHeapCreatedOrDestroyedx = true;
            break;
         }
      }

      return newHeapCreatedOrDestroyedx;
   }

   private static <T, U extends T> void runCallbackUnchecked(final T key, final UberGpuBuffer.StagedAllocationEntry<U> value) {
      if (value.callback != null) {
         value.callback.bufferHasBeenUploaded((U)key);
      }
   }

   public TlsfAllocator.@Nullable Allocation getAllocation(final T allocationKey) {
      return (TlsfAllocator.Allocation)this.allocationMap.get(allocationKey);
   }

   public void removeAllocation(final T allocationKey) {
      this.skippedStagedAllocations.add(allocationKey);
      this.freeAllocation(allocationKey);
   }

   private void freeAllocation(final T allocationKey) {
      TlsfAllocator.Allocation allocation = (TlsfAllocator.Allocation)this.allocationMap.remove(allocationKey);
      if (allocation != null) {
         for (Pair<TlsfAllocator, UberGpuBuffer.UberGpuBufferHeap> node : this.nodes) {
            if (node.getSecond() == allocation.getHeap()) {
               ((TlsfAllocator)node.getFirst()).free(allocation);
               break;
            }
         }
      }
   }

   public GpuBuffer getGpuBuffer(final TlsfAllocator.Allocation allocation) {
      return ((UberGpuBuffer.UberGpuBufferHeap)allocation.getHeap()).gpuBuffer;
   }

   @VisibleForDebug
   public void printStatistics() {
      for (int i = 0; i < this.nodes.size(); i++) {
         Pair<TlsfAllocator, UberGpuBuffer.UberGpuBufferHeap> node = (Pair<TlsfAllocator, UberGpuBuffer.UberGpuBufferHeap>)this.nodes.get(i);
         String heapName = String.format(Locale.ROOT, "%s %d", this.name, i);
         ((TlsfAllocator)node.getFirst()).printAllocatorStatistics(heapName);
      }
   }

   public void close() {
      this.stagedAllocations.values().forEach(UberGpuBuffer.StagedAllocationEntry::close);
      this.stagedAllocations.clear();
      this.allocationMap.clear();

      for (Pair<TlsfAllocator, UberGpuBuffer.UberGpuBufferHeap> node : this.nodes) {
         ((UberGpuBuffer.UberGpuBufferHeap)node.getSecond()).gpuBuffer.close();
      }

      this.nodes.clear();
   }

   private record StagedAllocationEntry<T>(StagingBuffer.BufferHandle buffer, UberGpuBuffer.@Nullable UploadCallback<T> callback) implements AutoCloseable {
      public void close() {
         this.buffer.close();
      }
   }

   public static class UberGpuBufferHeap extends TlsfAllocator.Heap {
      GpuBuffer gpuBuffer;

      UberGpuBufferHeap(final long size, final GpuDevice gpuDevice, @GpuBuffer.Usage final int usage, final String name) {
         super(size);
         this.gpuBuffer = gpuDevice.createBuffer(() -> name, usage | 8 | 16, size);
      }
   }

   public interface UploadCallback<T> {
      void bufferHasBeenUploaded(T key);
   }
}
