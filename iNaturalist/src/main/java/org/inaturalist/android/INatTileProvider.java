package org.inaturalist.android;
import com.google.android.gms.maps.model.Tile;
import com.google.android.gms.maps.model.TileProvider;

import org.tinylog.Logger;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

// Custom Tile Provider that uses the app's user agent and installation ID
public abstract class INatTileProvider implements TileProvider {
    private static final String TAG = "INatTileProvider";
    private static final int TIMEOUT_MS = 20 * 1000;
    private static final int HTTP_TOO_MANY_REQUESTS = 429;

    private INaturalistApp mApp;
    private int mWidth, mHeight;

    public INatTileProvider(INaturalistApp app, int width, int height) {
        mApp = app;
        mWidth = width;
        mHeight = height;
    }

    // Returns null if there is no tile to show at these coordinates
    public abstract URL getTileUrl(int x, int y, int zoom);

    @Override
    public Tile getTile(int x, int y, int zoom) {
        URL url = getTileUrl(x, y, zoom);
        // NO_TILE tells the map not to ask for this tile again (an exception makes it retry over and over)
        if (url == null) return NO_TILE;

        try {
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setRequestProperty("User-Agent", INaturalistServiceImplementation.getUserAgent(mApp));
            connection.setRequestProperty("X-Installation-ID", mApp.getInstallationID());

            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) {
                Logger.tag(TAG).warn("Tile request failed with status " + status);
                connection.disconnect();
                // Throttled or server error - null means the map may try again later
                return ((status == HTTP_TOO_MANY_REQUESTS) || (status >= 500)) ? null : NO_TILE;
            }

            ByteArrayOutputStream byteStream = new ByteArrayOutputStream();
            try (InputStream inputStream = connection.getInputStream()) {
                byte[] buffer = new byte[8192];
                int len;
                while ((len = inputStream.read(buffer)) != -1) {
                    byteStream.write(buffer, 0, len);
                }
            }

            return new Tile(mWidth, mHeight, byteStream.toByteArray());
        } catch (IOException e) {
            Logger.tag(TAG).warn("Tile request failed: " + e);
            return null; // Network error - the map may try again later
        }
    }
}
