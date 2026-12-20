package net.minecraft.client.multiplayer.resolver;

import com.google.common.net.HostAndPort;
import com.mojang.logging.LogUtils;
import java.net.IDN;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Incari's replacement for the game's server address (patches/classes.txt): {@code host[:port]},
 * as in vanilla. The game's API is unchanged. It's replaced only so that an ASCII host never
 * reaches {@link IDN}, which isn't in the browser build. Multiplayer is gone from this client, so
 * nothing joins one; the game's own code still builds addresses.
 */
public final class ServerAddress {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int DEFAULT_PORT = 25565;
    private static final ServerAddress INVALID = new ServerAddress("server.invalid", DEFAULT_PORT);

    private final HostAndPort hostAndPort;

    public ServerAddress(final String host, final int port) {
        this(HostAndPort.fromParts(host, port));
    }

    private ServerAddress(final HostAndPort hostAndPort) {
        this.hostAndPort = hostAndPort;
    }

    /** The host in ASCII form (IDNA applied), or "" if it can't be. */
    public String getHost() {
        String host = this.hostAndPort.getHost();
        if (isAscii(host)) {
            // What IDNA would return for it anyway; and java.net.IDN isn't in the browser build.
            return host;
        }
        try {
            return IDN.toASCII(host);
        } catch (IllegalArgumentException e) {
            return "";
        }
    }

    public int getPort() {
        return this.hostAndPort.getPort();
    }

    /** Reads an address as typed; an address that can't be read becomes a harmless invalid one. */
    public static ServerAddress parseString(final @Nullable String input) {
        if (input == null) {
            return INVALID;
        }
        try {
            HostAndPort parsed = HostAndPort.fromString(input).withDefaultPort(DEFAULT_PORT);
            if (parsed.getHost().isEmpty()) {
                return INVALID;
            }
            return new ServerAddress(parsed);
        } catch (IllegalArgumentException e) {
            LOGGER.info("Failed to parse URL {}", input, e);
            return INVALID;
        }
    }

    /** Whether {@code input} reads as an address. */
    public static boolean isValidAddress(final String input) {
        try {
            String host = HostAndPort.fromString(input).getHost();
            if (host.isEmpty()) {
                return false;
            }
            if (!isAscii(host)) {
                IDN.toASCII(host);
            }
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** A port number as typed, or the default port if it isn't one. */
    public static int parsePort(final String str) {
        try {
            return Integer.parseInt(str.trim());
        } catch (NumberFormatException e) {
            return DEFAULT_PORT;
        }
    }

    private static boolean isAscii(final String text) {
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) > 0x7F) {
                return false;
            }
        }
        return true;
    }

    @Override
    public String toString() {
        return this.hostAndPort.toString();
    }

    @Override
    public boolean equals(final @Nullable Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof ServerAddress that && this.hostAndPort.equals(that.hostAndPort);
    }

    @Override
    public int hashCode() {
        return this.hostAndPort.hashCode();
    }
}
