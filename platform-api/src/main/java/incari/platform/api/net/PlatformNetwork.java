package incari.platform.api.net;

import java.io.IOException;

/**
 * The network this client uses: small files by HTTP GET ({@link #fetch}). It joins no servers.
 */
public interface PlatformNetwork {

    /**
     * The body of an HTTP GET of {@code url}: public files such as player skins. Blocks the calling
     * thread until the whole body has arrived, so call it from a background thread, never the
     * render thread. The bytes are the caller's. No headers beyond the platform's own are sent.
     *
     * <p>In a browser the server must allow the page's origin (CORS), and an {@code https} page
     * can't fetch {@code http} URLs.
     *
     * @param url an absolute {@code http} or {@code https} URL
     * @param maxBytes the largest body accepted; a bigger one fails, before it's all downloaded
     *     when the server gives its length
     * @throws IOException if it can't be fetched, the answer isn't a 2xx, or the body is too big
     */
    default byte[] fetch(String url, int maxBytes) throws IOException {
        throw new IOException("This platform can't fetch " + url);
    }

    /**
     * Whether the game's "Open to LAN" may listen on a TCP port. A page can't listen for
     * connections.
     */
    default boolean canAcceptConnections() {
        return true;
    }
}
