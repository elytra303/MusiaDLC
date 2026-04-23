package net.minecraft.client;

import com.mojang.logging.LogUtils;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Collection;
import net.minecraft.util.ArrayListDeque;
import org.slf4j.Logger;

public class CommandHistory {
   private static final Logger LOGGER = LogUtils.getLogger();
   private static final int MAX_PERSISTED_COMMAND_HISTORY = 50;
   private static final String PERSISTED_COMMANDS_FILE_NAME = "command_history.txt";
   private final Path commandsPath;
   private final ArrayListDeque<String> lastCommands = new ArrayListDeque<>(50);

   public CommandHistory(final Path gameFolder) {
      this.commandsPath = gameFolder.resolve("command_history.txt");
      if (Files.exists(this.commandsPath, new LinkOption[0])) {
         try {
            BufferedReader reader = Files.newBufferedReader(this.commandsPath, StandardCharsets.UTF_8);

            try {
               this.lastCommands.addAll(reader.lines().toList());
            } catch (Throwable local6) {
               if (reader != null) {
                  try {
                     reader.close();
                  } catch (Throwable local5) {
                     local6.addSuppressed(local5);
                  }
               }

               throw local6;
            }

            if (reader != null) {
               reader.close();
            }
         } catch (Exception local7) {
            LOGGER.error("Failed to read {}, command history will be missing", "command_history.txt", local7);
         }
      }
   }

   public void addCommand(final String command) {
      if (!command.equals(this.lastCommands.peekLast())) {
         if (this.lastCommands.size() >= 50) {
            this.lastCommands.removeFirst();
         }

         this.lastCommands.addLast(command);
         this.save();
      }
   }

   private void save() {
      try {
         BufferedWriter writer = Files.newBufferedWriter(this.commandsPath, StandardCharsets.UTF_8);

         try {
            for (String command : this.lastCommands) {
               writer.write(command);
               writer.newLine();
            }
         } catch (Throwable local5) {
            if (writer != null) {
               try {
                  writer.close();
               } catch (Throwable local4) {
                  local5.addSuppressed(local4);
               }
            }

            throw local5;
         }

         if (writer != null) {
            writer.close();
         }
      } catch (IOException local6) {
         LOGGER.error("Failed to write {}, command history will be missing", "command_history.txt", local6);
      }
   }

   public Collection<String> history() {
      return this.lastCommands;
   }
}
