package incari.client.resources;

import com.google.common.hash.HashCode;
import com.google.common.hash.HashFunction;
import java.net.Proxy;
import java.net.URL;
import java.nio.file.Path;
import java.util.Map;
import net.minecraft.util.HttpUtil;
import org.jspecify.annotations.Nullable;

/**
 * Server resource packs, for the game's {@code DownloadQueue}. This client is singleplayer only,
 * so there are none to download. The hook stays so the game's own download (a {@code
 * URLConnection}, which the browser build doesn't have) is never compiled in.
 */
public final class PackDownloads {

    private PackDownloads() {}

    /** Hook ({@code DownloadQueue}): {@code HttpUtil.downloadFile}'s arguments and contract. */
    public static Path download(
            Path targetDir,
            URL url,
            Map<String, String> headers,
            HashFunction hashing,
            @Nullable HashCode wanted,
            int maxSize,
            Proxy proxy,
            HttpUtil.DownloadProgressListener listener) {
        listener.requestStart();
        listener.requestFinished(false);
        throw new IllegalStateException("Server resource packs aren't part of this singleplayer-only client: " + url);
    }
}
