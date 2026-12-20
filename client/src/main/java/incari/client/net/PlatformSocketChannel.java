package incari.client.net;

import incari.client.singleplayer.ChannelLink;
import incari.platform.api.net.NetConnection;
import java.net.InetSocketAddress;

/**
 * The game's client channel: the connection to singleplayer's server in a worker (ADR 0039). This
 * client is singleplayer only, so there is nothing else to connect to.
 */
public final class PlatformSocketChannel extends NetConnectionChannel {

    public PlatformSocketChannel() {}

    @Override
    protected NetConnection open(final InetSocketAddress remote, final NetConnection.Listener listener) {
        if (remote instanceof ChannelLink.Address link) {
            return link.open(listener);
        }
        throw new UnsupportedOperationException("Multiplayer isn't part of this client: " + remote);
    }
}
