package net.minecraft.client.resources;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.io.InputStream;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

public class LegacyStuffWrapper {
   @Deprecated
   public static int[] getPixels(final ResourceManager resourceManager, final Identifier location) throws IOException {
      InputStream resource = resourceManager.open(location);

      int[] local4;
      try (NativeImage image = NativeImage.read(resource)) {
         local4 = image.makePixelArray();
      } catch (Throwable local9) {
         if (resource != null) {
            try {
               resource.close();
            } catch (Throwable local6) {
               local9.addSuppressed(local6);
            }
         }

         throw local9;
      }

      if (resource != null) {
         resource.close();
      }

      return local4;
   }
}
