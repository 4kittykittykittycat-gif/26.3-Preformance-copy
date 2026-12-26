package incari.client.mission;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Where the army's far soldiers are ({@link Extras#tell}, {@link Throng#read}). */
public record ThrongPayload(byte[] data) implements CustomPacketPayload {

    public static final StreamCodec<FriendlyByteBuf, ThrongPayload> STREAM_CODEC =
            CustomPacketPayload.codec((payload, out) -> out.writeByteArray(payload.data), in -> new ThrongPayload(in.readByteArray(131072)));
    public static final CustomPacketPayload.Type<ThrongPayload> TYPE = CustomPacketPayload.createType("unstable_throng");

    @Override
    public CustomPacketPayload.Type<ThrongPayload> type() {
        return TYPE;
    }
}
