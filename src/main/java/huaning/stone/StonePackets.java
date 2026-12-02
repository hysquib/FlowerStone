package huaning.stone;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import io.netty.buffer.ByteBuf;

public final class StonePackets {
    private StonePackets() {}
    public record Menu(String json) implements CustomPacketPayload {
        public static final Type<Menu> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("flowerstone", "menu"));
        public static final StreamCodec<ByteBuf, Menu> CODEC = StreamCodec.composite(ByteBufCodecs.stringUtf8(262144), Menu::json, Menu::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
    public record Action(String value) implements CustomPacketPayload {
        public static final Type<Action> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("flowerstone", "action"));
        public static final StreamCodec<ByteBuf, Action> CODEC = StreamCodec.composite(ByteBufCodecs.stringUtf8(200), Action::value, Action::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
    public record Atlas(String json) implements CustomPacketPayload {
        public static final Type<Atlas> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("flowerstone", "atlas"));
        public static final StreamCodec<ByteBuf, Atlas> CODEC = StreamCodec.composite(ByteBufCodecs.stringUtf8(262144), Atlas::json, Atlas::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
    public record AtlasAction(String json) implements CustomPacketPayload {
        public static final Type<AtlasAction> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("flowerstone", "atlas_action"));
        public static final StreamCodec<ByteBuf, AtlasAction> CODEC = StreamCodec.composite(ByteBufCodecs.stringUtf8(512), AtlasAction::json, AtlasAction::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
    public record Ritual(String json) implements CustomPacketPayload {
        public static final Type<Ritual> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("flowerstone", "ritual"));
        public static final StreamCodec<ByteBuf, Ritual> CODEC = StreamCodec.composite(ByteBufCodecs.stringUtf8(200), Ritual::json, Ritual::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
    public record Covered(String json) implements CustomPacketPayload {
        public static final Type<Covered> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("flowerstone", "covered"));
        public static final StreamCodec<ByteBuf, Covered> CODEC = StreamCodec.composite(ByteBufCodecs.stringUtf8(200), Covered::json, Covered::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
    public record Place(String json) implements CustomPacketPayload {
        public static final Type<Place> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("flowerstone", "place"));
        public static final StreamCodec<ByteBuf, Place> CODEC = StreamCodec.composite(ByteBufCodecs.stringUtf8(22500), Place::json, Place::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
    public record PlaceReply(String json) implements CustomPacketPayload {
        public static final Type<PlaceReply> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("flowerstone", "placereply"));
        public static final StreamCodec<ByteBuf, PlaceReply> CODEC = StreamCodec.composite(ByteBufCodecs.stringUtf8(262144), PlaceReply::json, PlaceReply::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
}
