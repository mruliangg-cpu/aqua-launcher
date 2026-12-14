package dev.ulian.aquasession.net;
//#if MC >= 1.21.11

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.ByteToMessageDecoder;
import io.netty.handler.codec.CorruptedFrameException;
import io.netty.handler.codec.MessageToByteEncoder;

import java.util.List;

/** Minecraft frame format: VarInt length + payload. */
public final class Frames {
    private Frames() {}

    public static final int MAX_FRAME = 8 * 1024 * 1024;

    public static int varIntSize(int value) {
        for (int i = 1; i < 5; i++) {
            if ((value & (-1 << (i * 7))) == 0) return i;
        }
        return 5;
    }

    public static void writeVarInt(ByteBuf buf, int value) {
        while ((value & ~0x7F) != 0) {
            buf.writeByte((value & 0x7F) | 0x80);
            value >>>= 7;
        }
        buf.writeByte(value);
    }

    /** Splits the incoming stream into frames. */
    public static final class Splitter extends ByteToMessageDecoder {
        @Override
        protected void decode(ChannelHandlerContext ctx, ByteBuf in, List<Object> out) {
            while (true) {
                in.markReaderIndex();
                int length = 0;
                int shift = 0;
                boolean complete = false;
                for (int i = 0; i < 3; i++) {
                    if (!in.isReadable()) {
                        in.resetReaderIndex();
                        return;
                    }
                    byte b = in.readByte();
                    length |= (b & 0x7F) << shift;
                    shift += 7;
                    if ((b & 0x80) == 0) {
                        complete = true;
                        break;
                    }
                }
                if (!complete) throw new CorruptedFrameException("length wider than 21-bit");
                if (length < 0 || length > MAX_FRAME) throw new CorruptedFrameException("bad frame length " + length);
                if (in.readableBytes() < length) {
                    in.resetReaderIndex();
                    return;
                }
                out.add(in.readRetainedSlice(length));
            }
        }
    }

    /** Adds the VarInt length prefix to outgoing frames. */
    public static final class Prepender extends MessageToByteEncoder<ByteBuf> {
        @Override
        protected void encode(ChannelHandlerContext ctx, ByteBuf msg, ByteBuf out) {
            int len = msg.readableBytes();
            out.ensureWritable(varIntSize(len) + len);
            writeVarInt(out, len);
            out.writeBytes(msg, msg.readerIndex(), len);
        }
    }
}

//#endif