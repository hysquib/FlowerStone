package huaning.stone;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class FlowerStone implements ModInitializer {
    public static final String MOD_ID = "flowerstone";
    public static final Block MAGIC_STONE = new MagicStoneBlock(BlockBehaviour.Properties.of().noOcclusion().strength(2.0f, 6.0f).lightLevel(state -> 5));
    private static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
    @Override public void onInitialize() {
        var id = ResourceLocation.fromNamespaceAndPath(MOD_ID, "magic_stone");
        Registry.register(BuiltInRegistries.BLOCK, id, MAGIC_STONE);
        Registry.register(BuiltInRegistries.ITEM, id, new BlockItem(MAGIC_STONE, new Item.Properties()));
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.FUNCTIONAL_BLOCKS).register(entries -> entries.accept(MAGIC_STONE));
        FlowerConfig.init();
        StoneNetwork.init();
        AtlasServer.init();
        StoneAccess.init();
        net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback.EVENT.register((dispatcher, access, env) ->
                dispatcher.register(net.minecraft.commands.Commands.literal("flowerback").executes(ctx -> {
                    var player = ctx.getSource().getPlayerOrException();
                    player.displayClientMessage(Component.literal(StoneActions.back(player)), false);
                    return 1;
                })));
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof net.minecraft.server.level.ServerPlayer player) TravelBook.recordDeath(player);
        });
        ServerLifecycleEvents.SERVER_STARTING.register(server -> { StoneStorage.start(server); StoneAccess.start(server); });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> { StoneStorage.stop(server); StoneAccess.stop(server); });
        net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents.BEFORE.register((world, player, pos, state, blockEntity) -> {
            if (!state.is(MAGIC_STONE) || !(world instanceof ServerLevel serverWorld)) return true;
            if (!FlowerConfig.get().protectStonesFromNonOwners) return true;
            var stone = StoneStorage.get(serverWorld.getServer()).at(StoneStorage.location(serverWorld, pos));
            if (stone.isPresent() && !stone.get().owner().equals(player.getUUID()) && !player.hasPermissions(2)) {
                player.displayClientMessage(Component.literal("这块魔法石属于其他玩家，只有主人或管理员可以破坏。"), true);
                return false;
            }
            return true;
        });
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            if (!world.getBlockState(hit.getBlockPos()).is(MAGIC_STONE) || player.isSpectator()) return InteractionResult.PASS;
            if (!(world instanceof ServerLevel serverWorld)) return InteractionResult.SUCCESS;
            var registry = StoneStorage.get(serverWorld.getServer());
            var stone = registry.at(StoneStorage.location(serverWorld, hit.getBlockPos()));
            if (stone.isEmpty()) {
                player.displayClientMessage(Component.literal("这块魔法石没有主人信息，无法激活。"), true);
                return InteractionResult.SUCCESS;
            }
            if(player instanceof net.minecraft.server.level.ServerPlayer sp && !StoneAccess.allowed(sp,stone.get())) {
                player.displayClientMessage(Component.literal("这块魔法石仅限受邀玩家使用。"),true);return InteractionResult.SUCCESS;
            }
            var idValue = stone.get().id();
            if (registry.personal(player.getUUID()).stream().noneMatch(s -> s.id().equals(idValue))) {
                registry.activate(player.getUUID(), idValue);
                StoneStorage.save(serverWorld.getServer());
                MagicEffects.burst(serverWorld, hit.getBlockPos());
                player.displayClientMessage(Component.literal("✦ 已激活魔法石：" + stone.get().name()), true);
            } else {
                player.displayClientMessage(Component.literal("✦ 魔法石已激活"), true);
            }
            if (player instanceof net.minecraft.server.level.ServerPlayer serverPlayer) StoneNetwork.open(serverPlayer, hit.getBlockPos());
            return InteractionResult.SUCCESS;
        });
        LOGGER.info("FlowerStone initialized");
    }
}
