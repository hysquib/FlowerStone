package huaning.stone;
import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
public final class FlowerStone implements ModInitializer {
  public static final String MOD_ID = "flowerstone";
  private static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
  @Override public void onInitialize() { LOGGER.info("FlowerStone development skeleton loaded; gameplay not implemented"); }
}
