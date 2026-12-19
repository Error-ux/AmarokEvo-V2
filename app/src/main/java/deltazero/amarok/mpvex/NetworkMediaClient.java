package deltazero.amarok.mpvex;

import androidx.annotation.NonNull;

import com.hierynomus.msdtyp.AccessMask;
import com.hierynomus.msfscc.FileAttributes;
import com.hierynomus.msfscc.fileinformation.FileIdBothDirectoryInformation;
import com.hierynomus.mssmb2.SMB2CreateDisposition;
import com.hierynomus.mssmb2.SMB2ShareAccess;
import com.hierynomus.smbj.SMBClient;
import com.hierynomus.smbj.auth.AuthenticationContext;
import com.hierynomus.smbj.connection.Connection;
import com.hierynomus.smbj.session.Session;
import com.hierynomus.smbj.share.DiskShare;

import org.apache.commons.net.ftp.FTP;
import org.apache.commons.net.ftp.FTPClient;
import org.apache.commons.net.ftp.FTPFile;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javax.xml.parsers.DocumentBuilderFactory;

import okhttp3.Credentials;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Unified remote media client supporting WebDAV (HTTP/HTTPS), FTP, and SMB2/3 directory listing
 * and seekable streaming into libmpv via LocalStreamProxy.
 */
public final class NetworkMediaClient {
    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build();

    public static class RemoteEntry {
        public final String name;
        public final String fullPath;
        public final boolean isDirectory;
        public final long size;

        public RemoteEntry(String name, String fullPath, boolean isDirectory, long size) {
            this.name = name;
            this.fullPath = fullPath;
            this.isDirectory = isDirectory;
            this.size = size;
        }
    }

    private NetworkMediaClient() {}

    @NonNull
    public static List<RemoteEntry> listDirectory(
            @NonNull MpvConfigStore.NetworkServer server,
            @NonNull String relativePath
    ) throws Exception {
        List<RemoteEntry> entries = switch (server.protocol.toUpperCase()) {
            case "FTP" -> listFtp(server, relativePath);
            case "SMB" -> listSmb(server, relativePath);
            default -> listWebDav(server, relativePath);
        };
        entries.sort(Comparator
                .comparing((RemoteEntry e) -> !e.isDirectory)
                .thenComparing(e -> e.name.toLowerCase()));
        return entries;
    }

    @NonNull
    public static String createPlayableStreamUrl(
            @NonNull MpvConfigStore.NetworkServer server,
            @NonNull RemoteEntry entry
    ) throws IOException {
        return switch (server.protocol.toUpperCase()) {
            case "FTP" -> createFtpStreamUrl(server, entry);
            case "SMB" -> createSmbStreamUrl(server, entry);
            default -> createWebDavStreamUrl(server, entry);
        };
    }

    // --- WebDAV ---

    public static String encodeWebDavPath(String rawPath) {
        String cleanPath = (rawPath == null || rawPath.isEmpty()) ? "/" : rawPath;
        if (!cleanPath.startsWith("/")) cleanPath = "/" + cleanPath;
        String[] segments = cleanPath.split("/", -1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < segments.length; i++) {
            if (i > 0) sb.append('/');
            String seg = segments[i];
            if (!seg.isEmpty()) {
                sb.append(encodePathSegment(seg));
            }
        }
        return sb.toString();
    }

    private static String encodePathSegment(String segment) {
        byte[] bytes = segment.getBytes(StandardCharsets.UTF_8);
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            int c = b & 0xFF;
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '_' || c == '.' || c == '~') {
                out.append((char) c);
            } else {
                out.append('%');
                out.append(Character.toUpperCase(Character.forDigit((c >> 4) & 0xF, 16)));
                out.append(Character.toUpperCase(Character.forDigit(c & 0xF, 16)));
            }
        }
        return out.toString();
    }

    public static String extractWebDavHrefPath(String href) {
        if (href == null || href.isEmpty()) return "";
        String candidate = href.trim();
        if (candidate.startsWith("http://") || candidate.startsWith("https://")) {
            try {
                java.net.URI uri = java.net.URI.create(candidate);
                String rawPath = uri.getRawPath();
                return rawPath != null ? rawPath : "/";
            } catch (Exception ignored) {
                int schemeEnd = candidate.indexOf("://");
                int pathStart = schemeEnd >= 0 ? candidate.indexOf('/', schemeEnd + 3) : -1;
                return pathStart >= 0 ? candidate.substring(pathStart) : "/";
            }
        }
        return candidate.startsWith("/") ? candidate : "/" + candidate;
    }

    private static String buildWebDavUrl(MpvConfigStore.NetworkServer s, String path) {
        String scheme = s.useHttps ? "https" : "http";
        int port = s.port > 0 ? s.port : (s.useHttps ? 443 : 80);
        return scheme + "://" + s.host + ":" + port + encodeWebDavPath(path);
    }

    private static List<RemoteEntry> listWebDav(MpvConfigStore.NetworkServer s, String path) throws Exception {
        String normalizedPath = (path == null || path.isEmpty()) ? "/" : path;
        String url = buildWebDavUrl(s, normalizedPath);
        if (!url.endsWith("/")) url += "/";
        String bodyXml = "<?xml version=\"1.0\" encoding=\"utf-8\"?><propfind xmlns=\"DAV:\"><allprop/></propfind>";
        Request.Builder rb = new Request.Builder()
                .url(url)
                .method("PROPFIND", RequestBody.create(bodyXml, MediaType.parse("application/xml")))
                .header("Depth", "1");
        if (s.username != null && !s.username.isEmpty()) {
            rb.header("Authorization", Credentials.basic(s.username, s.password == null ? "" : s.password));
        }

        List<RemoteEntry> list = new ArrayList<>();
        try (Response resp = HTTP.newCall(rb.build()).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) {
                throw new IOException("WebDAV error HTTP " + resp.code());
            }
            byte[] xmlBytes = resp.body().bytes();
            DocumentBuilderFactory factory = createSafeXmlFactory();
            Document doc = factory.newDocumentBuilder().parse(new ByteArrayInputStream(xmlBytes));
            NodeList responses = doc.getElementsByTagNameNS("*", "response");

            String normalizedSelf = normalizedPath.endsWith("/") ? normalizedPath : normalizedPath + "/";
            for (int i = 0; i < responses.getLength(); i++) {
                Element el = (Element) responses.item(i);
                String href = firstTagText(el, "href");
                if (href == null || href.isEmpty()) continue;
                String rawHrefPath = extractWebDavHrefPath(href);
                // Decode %XX without corrupting literal '+' signs in filenames
                String decodedHref = URLDecoder.decode(rawHrefPath.replace("+", "%2B"), StandardCharsets.UTF_8.name());
                String normHref = decodedHref.endsWith("/") ? decodedHref : decodedHref + "/";
                if (normHref.equals(normalizedSelf)) continue;

                boolean isDir = el.getElementsByTagNameNS("*", "collection").getLength() > 0 || decodedHref.endsWith("/");
                String trimmed = decodedHref.endsWith("/") ? decodedHref.substring(0, decodedHref.length() - 1) : decodedHref;
                int slash = trimmed.lastIndexOf('/');
                String name = slash >= 0 ? trimmed.substring(slash + 1) : trimmed;
                if (name.isEmpty()) continue;

                long size = 0;
                String lenStr = firstTagText(el, "getcontentlength");
                if (lenStr != null && !lenStr.isEmpty()) {
                    try { size = Long.parseLong(lenStr.trim()); } catch (NumberFormatException ignored) {}
                }
                list.add(new RemoteEntry(name, decodedHref, isDir, size));
            }
        }
        return list;
    }

    private static String firstTagText(Element parent, String localName) {
        NodeList nl = parent.getElementsByTagNameNS("*", localName);
        if (nl.getLength() > 0) return nl.item(0).getTextContent();
        return null;
    }

    @NonNull
    public static DocumentBuilderFactory createSafeXmlFactory() {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        try { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true); } catch (Exception ignored) {}
        try { factory.setFeature("http://xml.org/sax/features/external-general-entities", false); } catch (Exception ignored) {}
        try { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false); } catch (Exception ignored) {}
        try { factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false); } catch (Exception ignored) {}
        return factory;
    }

    private static String createWebDavStreamUrl(MpvConfigStore.NetworkServer s, RemoteEntry entry) throws IOException {
        String targetUrl = buildWebDavUrl(s, entry.fullPath);
        return LocalStreamProxy.getInstance().registerSource(new LocalStreamProxy.StreamSource() {
            @Override public long getContentLength() { return entry.size; }
            @Override public String getMimeType() { return "application/octet-stream"; }
            @Override
            public InputStream openStream(long byteOffset) throws IOException {
                Request.Builder rb = new Request.Builder().url(targetUrl);
                if (s.username != null && !s.username.isEmpty()) {
                    rb.header("Authorization", Credentials.basic(s.username, s.password == null ? "" : s.password));
                }
                if (byteOffset > 0) {
                    rb.header("Range", "bytes=" + byteOffset + "-");
                }
                Response resp = HTTP.newCall(rb.build()).execute();
                if (!resp.isSuccessful() || resp.body() == null) {
                    resp.close();
                    throw new IOException("WebDAV stream failed HTTP " + resp.code());
                }
                return new FilterInputStream(resp.body().byteStream()) {
                    @Override
                    public void close() throws IOException {
                        try { super.close(); } finally { resp.close(); }
                    }
                };
            }
        });
    }

    // --- FTP ---

    private static FTPClient connectFtp(MpvConfigStore.NetworkServer s) throws IOException {
        FTPClient ftp = new FTPClient();
        ftp.setConnectTimeout(12_000);
        int port = s.port > 0 ? s.port : 21;
        ftp.connect(s.host, port);
        String user = (s.username == null || s.username.isEmpty()) ? "anonymous" : s.username;
        String pass = s.password == null ? "" : s.password;
        if (!ftp.login(user, pass)) {
            ftp.disconnect();
            throw new IOException("FTP login failed");
        }
        ftp.enterLocalPassiveMode();
        ftp.setFileType(FTP.BINARY_FILE_TYPE);
        return ftp;
    }

    private static List<RemoteEntry> listFtp(MpvConfigStore.NetworkServer s, String path) throws IOException {
        FTPClient ftp = connectFtp(s);
        List<RemoteEntry> list = new ArrayList<>();
        try {
            String dir = (path == null || path.isEmpty()) ? "/" : path;
            FTPFile[] files = ftp.listFiles(dir);
            if (files != null) {
                for (FTPFile f : files) {
                    if (f == null || ".".equals(f.getName()) || "..".equals(f.getName())) continue;
                    String childPath = dir.endsWith("/") ? (dir + f.getName()) : (dir + "/" + f.getName());
                    list.add(new RemoteEntry(f.getName(), childPath, f.isDirectory(), f.getSize()));
                }
            }
        } finally {
            try { ftp.logout(); } catch (Exception ignored) {}
            try { ftp.disconnect(); } catch (Exception ignored) {}
        }
        return list;
    }

    private static String createFtpStreamUrl(MpvConfigStore.NetworkServer s, RemoteEntry entry) throws IOException {
        return LocalStreamProxy.getInstance().registerSource(new LocalStreamProxy.StreamSource() {
            @Override public long getContentLength() { return entry.size; }
            @Override public String getMimeType() { return "application/octet-stream"; }
            @Override
            public InputStream openStream(long byteOffset) throws IOException {
                FTPClient ftp = connectFtp(s);
                if (byteOffset > 0) {
                    ftp.setRestartOffset(byteOffset);
                }
                InputStream is = ftp.retrieveFileStream(entry.fullPath);
                if (is == null) {
                    ftp.disconnect();
                    throw new IOException("FTP retrieve failed: " + ftp.getReplyString());
                }
                return new FilterInputStream(is) {
                    @Override
                    public void close() throws IOException {
                        try { super.close(); } finally {
                            try { ftp.completePendingCommand(); } catch (Exception ignored) {}
                            try { ftp.disconnect(); } catch (Exception ignored) {}
                        }
                    }
                };
            }
        });
    }

    // --- SMB2/3 ---

    private static List<RemoteEntry> listSmb(MpvConfigStore.NetworkServer s, String path) throws IOException {
        List<RemoteEntry> list = new ArrayList<>();
        String shareName = extractSmbShare(s.shareOrPath);
        String subPath = normalizeSmbSubPath(shareName, path);
        try (SMBClient client = new SMBClient();
             Connection conn = client.connect(s.host, s.port > 0 ? s.port : 445)) {
            AuthenticationContext auth = (s.username == null || s.username.isEmpty())
                    ? AuthenticationContext.anonymous()
                    : new AuthenticationContext(s.username, (s.password == null ? "" : s.password).toCharArray(), "");
            try (Session session = conn.authenticate(auth);
                 DiskShare share = (DiskShare) session.connectShare(shareName)) {
                for (FileIdBothDirectoryInformation info : share.list(subPath)) {
                    String name = info.getFileName();
                    if (".".equals(name) || "..".equals(name)) continue;
                    boolean isDir = (info.getFileAttributes() & FileAttributes.FILE_ATTRIBUTE_DIRECTORY.getValue()) != 0;
                    String child = subPath.isEmpty() ? name : (subPath + "\\" + name);
                    list.add(new RemoteEntry(name, child, isDir, info.getEndOfFile()));
                }
            }
        }
        return list;
    }

    private static String createSmbStreamUrl(MpvConfigStore.NetworkServer s, RemoteEntry entry) throws IOException {
        String shareName = extractSmbShare(s.shareOrPath);
        String smbPath = normalizeSmbSubPath(shareName, entry.fullPath);
        return LocalStreamProxy.getInstance().registerSource(new LocalStreamProxy.StreamSource() {
            @Override public long getContentLength() { return entry.size; }
            @Override public String getMimeType() { return "application/octet-stream"; }
            @Override
            public InputStream openStream(long byteOffset) throws IOException {
                SMBClient client = null;
                Connection conn = null;
                Session session = null;
                DiskShare share = null;
                com.hierynomus.smbj.share.File smbFile = null;
                try {
                    client = new SMBClient();
                    conn = client.connect(s.host, s.port > 0 ? s.port : 445);
                    AuthenticationContext auth = (s.username == null || s.username.isEmpty())
                            ? AuthenticationContext.anonymous()
                            : new AuthenticationContext(s.username, (s.password == null ? "" : s.password).toCharArray(), "");
                    session = conn.authenticate(auth);
                    share = (DiskShare) session.connectShare(shareName);
                    smbFile = share.openFile(
                            smbPath,
                            EnumSet.of(AccessMask.GENERIC_READ),
                            null,
                            SMB2ShareAccess.ALL,
                            SMB2CreateDisposition.FILE_OPEN,
                            null
                    );
                } catch (Exception e) {
                    closeQuietly(smbFile, share, session, conn, client);
                    if (e instanceof IOException io) throw io;
                    throw new IOException("SMB open failed", e);
                }

                final SMBClient fClient = client;
                final Connection fConn = conn;
                final Session fSession = session;
                final DiskShare fShare = share;
                final com.hierynomus.smbj.share.File fFile = smbFile;
                final long startOffset = Math.max(0L, byteOffset);

                return new InputStream() {
                    private long position = startOffset;
                    private final byte[] single = new byte[1];

                    @Override
                    public int read() throws IOException {
                        int n = read(single, 0, 1);
                        return n == -1 ? -1 : (single[0] & 0xFF);
                    }

                    @Override
                    public int read(@NonNull byte[] b, int off, int len) throws IOException {
                        if (len == 0) return 0;
                        int read = fFile.read(b, position, off, len);
                        if (read > 0) {
                            position += read;
                            return read;
                        }
                        return -1;
                    }

                    @Override
                    public void close() {
                        closeQuietly(fFile, fShare, fSession, fConn, fClient);
                    }
                };
            }
        });
    }

    private static void closeQuietly(AutoCloseable... resources) {
        if (resources == null) return;
        for (AutoCloseable r : resources) {
            if (r != null) {
                try { r.close(); } catch (Exception ignored) {}
            }
        }
    }

    public static String extractSmbShare(String shareOrPath) {
        String clean = stripLeadingSlashes(shareOrPath == null ? "" : shareOrPath);
        int slash = clean.indexOf('/');
        int backslash = clean.indexOf('\\');
        int sep;
        if (slash < 0) sep = backslash;
        else if (backslash < 0) sep = slash;
        else sep = Math.min(slash, backslash);
        return sep > 0 ? clean.substring(0, sep) : clean;
    }

    public static String normalizeSmbSubPath(String shareName, String rawPath) {
        String clean = stripLeadingSlashes(rawPath == null ? "" : rawPath).replace('/', '\\');
        if (shareName != null && !shareName.isEmpty()) {
            if (clean.equalsIgnoreCase(shareName)) {
                return "";
            }
            if (clean.length() > shareName.length()
                    && clean.regionMatches(true, 0, shareName, 0, shareName.length())
                    && clean.charAt(shareName.length()) == '\\') {
                clean = clean.substring(shareName.length() + 1);
            }
        }
        return clean;
    }

    private static String stripLeadingSlashes(String s) {
        if (s == null) return "";
        int i = 0;
        while (i < s.length() && (s.charAt(i) == '/' || s.charAt(i) == '\\')) i++;
        return s.substring(i);
    }
}
