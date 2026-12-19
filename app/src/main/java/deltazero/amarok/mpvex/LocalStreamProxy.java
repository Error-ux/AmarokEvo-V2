package deltazero.amarok.mpvex;

import android.util.Log;

import androidx.annotation.NonNull;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import deltazero.amarok.utils.AppExecutors;

/**
 * Lightweight localhost-only HTTP range proxy allowing libmpv to seek and stream smoothly from
 * authenticated SMB2/3, FTP, and WebDAV shares without exposing credentials in player logs.
 */
public final class LocalStreamProxy {
    private static final String TAG = "LocalStreamProxy";

    public interface StreamSource {
        long getContentLength();
        String getMimeType();
        InputStream openStream(long byteOffset) throws IOException;
    }

    private static final int MAX_ROUTES = 32;
    private static final LocalStreamProxy INSTANCE = new LocalStreamProxy();
    private final Map<String, StreamSource> routes = new java.util.LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, StreamSource> eldest) {
            return size() > MAX_ROUTES;
        }
    };
    private ServerSocket serverSocket;
    private volatile boolean running = false;
    private int port = -1;

    private LocalStreamProxy() {}

    public static LocalStreamProxy getInstance() {
        return INSTANCE;
    }

    public synchronized String registerSource(@NonNull StreamSource source) throws IOException {
        ensureStarted();
        String token = UUID.randomUUID().toString();
        routes.put(token, source);
        return String.format(Locale.US, "http://127.0.0.1:%d/%s", port, token);
    }

    public synchronized void removeSource(@androidx.annotation.Nullable String proxyUrlOrToken) {
        if (proxyUrlOrToken == null || proxyUrlOrToken.isEmpty()) return;
        String token = extractToken(proxyUrlOrToken);
        if (token != null) {
            routes.remove(token);
        }
    }

    public synchronized void clearRoutes() {
        routes.clear();
    }

    public synchronized void stop() {
        running = false;
        routes.clear();
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {}
            serverSocket = null;
        }
        port = -1;
    }

    public static String extractToken(@NonNull String requestTargetOrUrl) {
        String path = requestTargetOrUrl;
        int schemeIdx = path.indexOf("://");
        if (schemeIdx >= 0) {
            int slash = path.indexOf('/', schemeIdx + 3);
            path = slash >= 0 ? path.substring(slash) : "";
        }
        int q = path.indexOf('?');
        if (q >= 0) path = path.substring(0, q);
        int hash = path.indexOf('#');
        if (hash >= 0) path = path.substring(0, hash);
        if (path.startsWith("/")) path = path.substring(1);
        return path;
    }

    /**
     * Parses a single HTTP byte-range header value such as {@code bytes=100-200} or {@code bytes=100-}.
     * Returns {@code {start, endInclusive}} where {@code endInclusive == -1} means through EOF.
     */
    @androidx.annotation.Nullable
    public static long[] parseByteRange(@androidx.annotation.Nullable String headerValue, long totalLength) {
        if (headerValue == null) return null;
        String lower = headerValue.toLowerCase(Locale.ROOT);
        int prefixIdx = lower.indexOf("bytes=");
        if (prefixIdx < 0) return null;
        String spec = headerValue.substring(prefixIdx + "bytes=".length()).trim();
        int comma = spec.indexOf(',');
        if (comma >= 0) spec = spec.substring(0, comma).trim();
        int dash = spec.indexOf('-');
        if (dash < 0) return null;
        String startStr = spec.substring(0, dash).trim();
        String endStr = spec.substring(dash + 1).trim();
        try {
            if (startStr.isEmpty() && !endStr.isEmpty() && totalLength > 0) {
                long suffix = Long.parseLong(endStr);
                if (suffix <= 0) return null;
                long start = Math.max(0, totalLength - suffix);
                return new long[]{start, totalLength - 1};
            }
            if (startStr.isEmpty()) return null;
            long start = Long.parseLong(startStr);
            if (start < 0) return null;
            long end = -1;
            if (!endStr.isEmpty()) {
                end = Long.parseLong(endStr);
                if (end < start) return null;
            }
            if (totalLength > 0) {
                if (start >= totalLength) return new long[]{start, -2}; // unsatisfiable
                end = (end < 0) ? totalLength - 1 : Math.min(end, totalLength - 1);
            }
            return new long[]{start, end};
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private synchronized void ensureStarted() throws IOException {
        if (running && serverSocket != null && !serverSocket.isClosed()) return;
        serverSocket = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
        port = serverSocket.getLocalPort();
        running = true;
        AppExecutors.io().execute(this::acceptLoop);
    }

    private void acceptLoop() {
        while (running && serverSocket != null && !serverSocket.isClosed()) {
            try {
                Socket client = serverSocket.accept();
                AppExecutors.io().execute(() -> handleClient(client));
            } catch (IOException e) {
                if (running) Log.w(TAG, "Proxy accept error", e);
                break;
            }
        }
    }

    private void handleClient(Socket socket) {
        try (Socket s = socket;
             BufferedReader reader = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII));
             OutputStream out = s.getOutputStream()) {

            String requestLine = reader.readLine();
            if (requestLine == null) return;
            String[] parts = requestLine.split(" ");
            if (parts.length < 2) return;

            String token = extractToken(parts[1]);
            String rangeHeader = null;

            String header;
            while ((header = reader.readLine()) != null && !header.isEmpty()) {
                if (header.toLowerCase(Locale.ROOT).startsWith("range:")) {
                    rangeHeader = header.substring("range:".length()).trim();
                }
            }

            StreamSource source;
            synchronized (this) {
                source = routes.get(token);
            }
            if (source == null) {
                out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                return;
            }

            long total = source.getContentLength();
            long[] range = parseByteRange(rangeHeader, total);
            long rangeStart = 0;
            long rangeEnd = -1;
            boolean hasRange = false;
            if (range != null) {
                if (range[1] == -2) {
                    String resp = "HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */"
                            + total + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n";
                    out.write(resp.getBytes(StandardCharsets.US_ASCII));
                    return;
                }
                rangeStart = range[0];
                rangeEnd = range[1];
                hasRange = true;
            }

            String mime = source.getMimeType() != null ? source.getMimeType() : "application/octet-stream";

            try (InputStream in = source.openStream(rangeStart)) {
                StringBuilder resp = new StringBuilder();
                long bytesRemaining = -1;
                if (hasRange && (rangeEnd >= rangeStart || total > 0)) {
                    long effectiveEnd = rangeEnd >= rangeStart ? rangeEnd : total - 1;
                    long len = effectiveEnd - rangeStart + 1;
                    bytesRemaining = len;
                    resp.append("HTTP/1.1 206 Partial Content\r\n");
                    if (total > 0) {
                        resp.append("Content-Range: bytes ").append(rangeStart).append("-")
                                .append(effectiveEnd).append("/").append(total).append("\r\n");
                    } else {
                        resp.append("Content-Range: bytes ").append(rangeStart).append("-")
                                .append(effectiveEnd).append("/*\r\n");
                    }
                    resp.append("Content-Length: ").append(len).append("\r\n");
                } else {
                    resp.append("HTTP/1.1 200 OK\r\n");
                    if (total > 0) {
                        resp.append("Content-Length: ").append(total).append("\r\n");
                    }
                }
                resp.append("Accept-Ranges: bytes\r\n");
                resp.append("Content-Type: ").append(mime).append("\r\n");
                resp.append("Connection: close\r\n\r\n");
                out.write(resp.toString().getBytes(StandardCharsets.US_ASCII));

                byte[] buf = new byte[64 * 1024];
                while (running) {
                    int maxRead = buf.length;
                    if (bytesRemaining == 0) break;
                    if (bytesRemaining > 0 && bytesRemaining < maxRead) {
                        maxRead = (int) bytesRemaining;
                    }
                    int read = in.read(buf, 0, maxRead);
                    if (read == -1) break;
                    out.write(buf, 0, read);
                    if (bytesRemaining > 0) bytesRemaining -= read;
                }
                out.flush();
            }
        } catch (IOException ignored) {
            // Client disconnected during seek/close — normal for media streaming
        }
    }
}
