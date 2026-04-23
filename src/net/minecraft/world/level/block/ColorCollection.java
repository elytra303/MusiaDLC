package net.minecraft.world.level.block;

import com.google.common.collect.ImmutableList;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.apache.commons.lang3.function.TriFunction;

public record ColorCollection<T>(
   T white, T orange, T magenta, T lightBlue, T yellow, T lime, T pink, T gray, T lightGray, T cyan, T purple, T blue, T brown, T green, T red, T black
) {
   public static <T> ColorCollection<T> make(final Function<DyeColor, T> factory) {
      return new ColorCollection<>(
         (T)factory.apply(DyeColor.WHITE),
         (T)factory.apply(DyeColor.ORANGE),
         (T)factory.apply(DyeColor.MAGENTA),
         (T)factory.apply(DyeColor.LIGHT_BLUE),
         (T)factory.apply(DyeColor.YELLOW),
         (T)factory.apply(DyeColor.LIME),
         (T)factory.apply(DyeColor.PINK),
         (T)factory.apply(DyeColor.GRAY),
         (T)factory.apply(DyeColor.LIGHT_GRAY),
         (T)factory.apply(DyeColor.CYAN),
         (T)factory.apply(DyeColor.PURPLE),
         (T)factory.apply(DyeColor.BLUE),
         (T)factory.apply(DyeColor.BROWN),
         (T)factory.apply(DyeColor.GREEN),
         (T)factory.apply(DyeColor.RED),
         (T)factory.apply(DyeColor.BLACK)
      );
   }

   public static <T extends Block> ColorCollection<Block> registerBlocks(
      final String id,
      final TriFunction<String, Function<BlockBehaviour.Properties, Block>, BlockBehaviour.Properties, Block> register,
      final BiFunction<DyeColor, BlockBehaviour.Properties, T> colorBlockFactory,
      final Function<DyeColor, BlockBehaviour.Properties> propertiesSupplier
   ) {
      return make(
         color -> register.apply(
            color.getName() + "_" + id, p -> colorBlockFactory.apply(color, p), propertiesSupplier.apply(color)
         )
      );
   }

   public static ColorCollection<Item> registerItems(final ColorCollection<Block> blocks, final BiFunction<Block, DyeColor, Item> itemFactory) {
      return make(color -> (Item)itemFactory.apply(blocks.pick(color), color));
   }

   public static ColorCollection<Item> registerItems(final String id, final BiFunction<String, DyeColor, Item> itemFactory) {
      return make(color -> (Item)itemFactory.apply(color.getName() + "_" + id, color));
   }

   public ImmutableList<T> asList() {
      return (ImmutableList<T>) ImmutableList.of(
         this.white,
         this.orange,
         this.magenta,
         this.lightBlue,
         this.yellow,
         this.lime,
         this.pink,
         this.gray,
         this.lightGray,
         this.cyan,
         this.purple,
         this.blue,
         new Object[]{this.brown, this.green, this.red, this.black}
      );
   }

   public void forEach(final Consumer<T> consumer) {
      consumer.accept(this.white);
      consumer.accept(this.orange);
      consumer.accept(this.magenta);
      consumer.accept(this.lightBlue);
      consumer.accept(this.yellow);
      consumer.accept(this.lime);
      consumer.accept(this.pink);
      consumer.accept(this.gray);
      consumer.accept(this.lightGray);
      consumer.accept(this.cyan);
      consumer.accept(this.purple);
      consumer.accept(this.blue);
      consumer.accept(this.brown);
      consumer.accept(this.green);
      consumer.accept(this.red);
      consumer.accept(this.black);
   }

   public T pick(final DyeColor dyeColor) {
      return (T)(switch (dyeColor) {
         case WHITE -> this.white;
         case ORANGE -> this.orange;
         case MAGENTA -> this.magenta;
         case LIGHT_BLUE -> this.lightBlue;
         case YELLOW -> this.yellow;
         case LIME -> this.lime;
         case PINK -> this.pink;
         case GRAY -> this.gray;
         case LIGHT_GRAY -> this.lightGray;
         case CYAN -> this.cyan;
         case PURPLE -> this.purple;
         case BLUE -> this.blue;
         case BROWN -> this.brown;
         case GREEN -> this.green;
         case RED -> this.red;
         case BLACK -> this.black;
      });
   }

   public static <T, U> void zipApply(final BiConsumer<T, U> consumer, final ColorCollection<T> first, final ColorCollection<U> second) {
      consumer.accept(first.white(), second.white());
      consumer.accept(first.orange(), second.orange());
      consumer.accept(first.magenta(), second.magenta());
      consumer.accept(first.lightBlue(), second.lightBlue());
      consumer.accept(first.yellow(), second.yellow());
      consumer.accept(first.lime(), second.lime());
      consumer.accept(first.pink(), second.pink());
      consumer.accept(first.gray(), second.gray());
      consumer.accept(first.lightGray(), second.lightGray());
      consumer.accept(first.cyan(), second.cyan());
      consumer.accept(first.purple(), second.purple());
      consumer.accept(first.blue(), second.blue());
      consumer.accept(first.brown(), second.brown());
      consumer.accept(first.green(), second.green());
      consumer.accept(first.red(), second.red());
      consumer.accept(first.black(), second.black());
   }
}
