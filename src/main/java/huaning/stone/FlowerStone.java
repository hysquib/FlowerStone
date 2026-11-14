package huaning.stone;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.core.Registry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
public final class FlowerStone implements ModInitializer {
  public static final String MOD_ID = "flowerstone";
  public static final Block MAGIC_STONE = new Block(BlockBehaviour.Properties.of().strength(2.0f, 6.0f).lightLevel(state -> 5));
  private static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
  @Override public void onInitialize() {
    var id = ResourceLocation.fromNamespaceAndPath(MOD_ID, "magic_stone");
    Registry.register(BuiltInRegistries.BLOCK, id, MAGIC_STONE);
    Registry.register(BuiltInRegistries.ITEM, id, new BlockItem(MAGIC_STONE, new Item.Properties()));
    ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.FUNCTIONAL_BLOCKS).register(entries -> entries.accept(MAGIC_STONE));
    LOGGER.info("FlowerStone development build: gameplay features are incomplete");
  }
}
