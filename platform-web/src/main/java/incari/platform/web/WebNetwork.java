package incari.platform.web;

import incari.platform.api.net.PlatformNetwork;
import java.io.IOException;

/**
 * The browser's network: HTTP GETs through {@code fetch} ({@link WebFetch}), for skins and the
 * game's assets. A page can't listen for connections, and this client joins no servers.
 */
final class WebNetwork implements PlatformNetwork {

    @Override
    public boolean canAcceptConnections() {
        return false;
    }

    @Override
    public byte[] fetch(String url, int maxBytes) throws IOException {
        return WebFetch.get(url, maxBytes);
    }
}
