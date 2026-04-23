package net.minecraft.network.protocol.game;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketType;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.gamerules.GameRule;

public record ClientboundGameRuleValuesPacket(Map<ResourceKey<GameRule<?>>, String> values) implements Packet<ClientGamePacketListener> {
   private static final StreamCodec<FriendlyByteBuf, HashMap<ResourceKey<GameRule<?>>, String>> VALUES_STREAM_CODEC = ByteBufCodecs.map(
         size -> new HashMap<ResourceKey<GameRule<?>>, String>(size), ResourceKey.streamCodec(Registries.GAME_RULE), ByteBufCodecs.STRING_UTF8
      );
   public static final StreamCodec<FriendlyByteBuf, ClientboundGameRuleValuesPacket> STREAM_CODEC = VALUES_STREAM_CODEC.map(
      ClientboundGameRuleValuesPacket::new, packet -> new HashMap<>(packet.values())
   );

   @Override
   public PacketType<ClientboundGameRuleValuesPacket> type() {
      return GamePacketTypes.CLIENTBOUND_GAME_RULE_VALUES;
   }

   public void handle(final ClientGamePacketListener listener) {
      listener.handleGameRuleValues(this);
   }
}
