package dev.ulian.aquasession.net;
//#if MC >= 1.21.11

import dev.ulian.aquasession.session.GuestConnection;
import dev.ulian.aquasession.session.SessionManager;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.timeout.ReadTimeoutHandler;
import net.minecraft.client.MinecraftClient;
import net.minecraft.network.packet.Packet;

import java.net.InetSocketAddress;

/** Small Minecraft "server" that guests connect to. */
public final class SessionServer {
    private EventLoopGroup boss;
    private EventLoopGroup workers;
    private Channel serverChannel;
    private int port;

    @SuppressWarnings("deprecation")
    public int start(int preferredPort, int fallbackPort) throws InterruptedException {
        boss = new NioEventLoopGroup(1);
        workers = new NioEventLoopGroup(2);
        ServerBootstrap bootstrap = new ServerBootstrap()
                .group(boss, workers)
                .channel(NioServerSocketChannel.class)
                .childOption(ChannelOption.TCP_NODELAY, true)
                .childHandler(new ChannelInitializer<SocketChannel>() {
                    @Override
                    protected void initChannel(SocketChannel ch) {
                        GuestConnection guest = new GuestConnection(ch);
                        ch.pipeline()
                                .addLast("timeout", new ReadTimeoutHandler(60))
                                .addLast("splitter", new Frames.Splitter())
                                .addLast("decoder", new PacketCodecs.Decoder())
                                .addLast("prepender", new Frames.Prepender())
                                .addLast("encoder", new PacketCodecs.Encoder())
                                .addLast("handler", new Inbound(guest));
                    }
                });
        ChannelFuture future = null;
        for (int attempt = 0; attempt < 20; attempt++) {
            int tryPort = attempt == 0 ? preferredPort : fallbackPort + attempt - 1;
            try {
                future = bootstrap.bind(new InetSocketAddress(tryPort)).syncUninterruptibly();
                port = tryPort;
                break;
            } catch (Exception e) {
                future = null;
            }
        }
        if (future == null) {
            future = bootstrap.bind(new InetSocketAddress(0)).syncUninterruptibly();
            port = ((InetSocketAddress) future.channel().localAddress()).getPort();
        }
        serverChannel = future.channel();
        return port;
    }

    public int port() {
        return port;
    }

    public void stop() {
        try {
            if (serverChannel != null) serverChannel.close();
        } finally {
            if (boss != null) boss.shutdownGracefully();
            if (workers != null) workers.shutdownGracefully();
        }
    }

    /** Hands decoded packets to the guest logic on the game's main thread. */
    private static final class Inbound extends SimpleChannelInboundHandler<Packet<?>> {
        private final GuestConnection guest;

        Inbound(GuestConnection guest) {
            this.guest = guest;
        }

        @Override
        protected void channelRead0(ChannelHandlerContext ctx, Packet<?> packet) {
            MinecraftClient.getInstance().execute(() -> {
                try {
                    guest.handle(packet);
                } catch (Throwable t) {
                    SessionManager.LOGGER.warn("[AquaSession] error handling guest packet {}", packet.getClass().getSimpleName(), t);
                }
            });
        }

        @Override
        public void channelInactive(ChannelHandlerContext ctx) {
            MinecraftClient.getInstance().execute(guest::onClosed);
        }

        @Override
        public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
            SessionManager.LOGGER.info("[AquaSession] guest connection error: {}", cause.toString());
            ctx.close();
        }
    }
}

//#endif