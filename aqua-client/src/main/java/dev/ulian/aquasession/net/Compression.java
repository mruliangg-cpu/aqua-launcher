package dev.ulian.aquasession.net;
//#if MC >= 1.21.11

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.MessageToByteEncoder;
import io.netty.handler.codec.MessageToMessageDecoder;

import java.util.List;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/** Vanilla-compatible zlib packet compression (used after LoginCompression). */
public final class Compression {
    private Compression() {}

    public static final int THRESHOLD = 256;

    private static int readVarInt(ByteBuf buf) {
        int value = 0;
        int shift = 0;
        for (int i = 0; i < 5; i++) {
            byte b = buf.readByte();
            value |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) return value;
            shift += 7;
        }
        throw new DecoderException("VarInt too big");
    }

    public static final class Compressor extends MessageToByteEncoder<ByteBuf> {
        private final Deflater deflater = new Deflater();
        private final byte[] chunk = new byte[8192];

        @Override
        protected void encode(ChannelHandlerContext ctx, ByteBuf msg, ByteBuf out) {
            int len = msg.readableBytes();
            if (len < THRESHOLD) {
                Frames.writeVarInt(out, 0);
                out.writeBytes(msg);
                return;
            }
            byte[] input = new byte[len];
            msg.readBytes(input);
            Frames.writeVarInt(out, len);
            deflater.setInput(input, 0, len);
            deflater.finish();
            while (!deflater.finished()) {
                int n = deflater.deflate(chunk);
                out.writeBytes(chunk, 0, n);
            }
            deflater.reset();
        }

        @Override
        public void handlerRemoved(ChannelHandlerContext ctx) {
            deflater.end();
        }
    }

    public static final class Decompressor extends MessageToMessageDecoder<ByteBuf> {
        private final Inflater inflater = new Inflater();

        @Override
        protected void decode(ChannelHandlerContext ctx, ByteBuf msg, List<Object> out) throws DataFormatException {
            int dataLength = readVarInt(msg);
            if (dataLength == 0) {
                out.add(msg.readRetainedSlice(msg.readableBytes()));
                return;
            }
            if (dataLength > Frames.MAX_FRAME) throw new DecoderException("Packet too big: " + dataLength);
            byte[] input = new byte[msg.readableBytes()];
            msg.readBytes(input);
            inflater.setInput(input);
            byte[] result = new byte[dataLength];
            int done = 0;
            while (done < dataLength) {
                int n = inflater.inflate(result, done, dataLength - done);
                if (n == 0 && (inflater.finished() || inflater.needsInput())) break;
                done += n;
            }
            inflater.reset();
            if (done != dataLength) throw new DecoderException("Bad compressed packet length");
            out.add(ctx.alloc().buffer(dataLength).writeBytes(result));
        }

        @Override
        public void handlerRemoved(ChannelHandlerContext ctx) {
            inflater.end();
        }
    }
}

//#endif