package dev.ulian.aquasession.net;
//#if MC >= 1.21.11

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.MessageToByteEncoder;
import io.netty.handler.codec.MessageToMessageDecoder;
import net.minecraft.network.state.NetworkState;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.c2s.handshake.HandshakeC2SPacket;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.config.ReadyC2SPacket;
import net.minecraft.network.packet.c2s.login.EnterConfigurationC2SPacket;
import net.minecraft.network.packet.c2s.play.AcknowledgeReconfigurationC2SPacket;

import java.util.List;

/** Packet (de)serialization for the guest connection, using vanilla network states. */
public final class PacketCodecs {
    private PacketCodecs() {}

    /** An outgoing packet with the state it must be encoded in. */
    public record Out(Packet<?> packet, NetworkState<?> state) {}

    public static final class Encoder extends MessageToByteEncoder<Out> {
        @Override
        @SuppressWarnings({"unchecked", "rawtypes"})
        protected void encode(ChannelHandlerContext ctx, Out msg, ByteBuf out) {
            PacketCodec codec = msg.state().codec();
            codec.encode(out, msg.packet());
        }
    }

    /**
     * Decodes serverbound packets. Switches its own state right after a packet that changes the
     * protocol phase, so the following frames are always read with the right codec.
     */
    public static final class Decoder extends MessageToMessageDecoder<ByteBuf> {
        private volatile NetworkState<?> state = Protocols.handshakeC2S();

        @Override
        @SuppressWarnings({"unchecked", "rawtypes"})
        protected void decode(ChannelHandlerContext ctx, ByteBuf msg, List<Object> out) {
            NetworkState<?> current = state;
            PacketCodec codec = current.codec();
            Object packet = codec.decode(msg);
            if (msg.isReadable()) {
                throw new DecoderException("Packet " + packet.getClass().getSimpleName() + " was larger than expected ("
                        + msg.readableBytes() + " extra bytes)");
            }
            if (packet instanceof HandshakeC2SPacket hs) {
                state = switch (hs.intendedState()) {
                    case STATUS -> Protocols.queryC2S();
                    default -> Protocols.loginC2S();
                };
            } else if (packet instanceof EnterConfigurationC2SPacket || packet instanceof AcknowledgeReconfigurationC2SPacket) {
                state = Protocols.configC2S();
            } else if (packet instanceof ReadyC2SPacket) {
                state = Protocols.playC2S();
            }
            out.add(packet);
        }
    }
}

//#endif