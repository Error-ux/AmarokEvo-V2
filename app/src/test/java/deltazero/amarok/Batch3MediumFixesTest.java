package deltazero.amarok;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import deltazero.amarok.applock.AppLockManager;
import deltazero.amarok.filehider.BaseFileHider;
import deltazero.amarok.filehider.ObfuscateFileHider;
import deltazero.amarok.mpvex.LocalStreamProxy;
import deltazero.amarok.mpvex.NetworkStreamBrowserActivity;
import deltazero.amarok.ui.AddFolderActivity;
import deltazero.amarok.ui.FileListAdapter;
import deltazero.amarok.utils.FileTreeHelper;
import deltazero.amarok.utils.UpdateUtil;

@RunWith(RobolectricTestRunner.class)
public class Batch3MediumFixesTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private Context context;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        PrefMgr.init(context);
        PrefMgr.getPrefs().edit().clear().commit();
        AppLockManager.clearAllUnlocks();
    }

    @Test
    public void testM01_appLockTransientPackagesAndHomeDismissal() {
        assertTrue(AppLockManager.isTransientOverlayPackage("com.android.systemui"));
        assertTrue(AppLockManager.isTransientOverlayPackage("com.google.android.inputmethod.latin"));
        assertFalse(AppLockManager.isTransientOverlayPackage("com.example.launcher"));
        assertFalse(AppLockManager.isTransientOverlayPackage("com.example.secretapp"));
        assertFalse(AppLockManager.isTransientOverlayPackage(null));

        Set<String> locked = Collections.singleton("com.example.secretapp");
        // First entry triggers prompt
        assertTrue(AppLockManager.evaluateForegroundPackage(
                "deltazero.amarok", "com.example.secretapp", locked,
                PrefMgr.APPLOCK_RELOCK_IMMEDIATE, 1000L));
        // Duplicate poll while prompt pending does not re-trigger
        assertFalse(AppLockManager.evaluateForegroundPackage(
                "deltazero.amarok", "com.example.secretapp", locked,
                PrefMgr.APPLOCK_RELOCK_IMMEDIATE, 1100L));
        // Transient overlay (IME / SystemUI) does not trigger or cancel pending
        assertFalse(AppLockManager.evaluateForegroundPackage(
                "deltazero.amarok", "com.android.systemui", locked,
                PrefMgr.APPLOCK_RELOCK_IMMEDIATE, 1200L));
        // Dismissing prompt to Home clears pending so reopening prompts again
        AppLockManager.onPromptDismissedHome();
        assertTrue(AppLockManager.evaluateForegroundPackage(
                "deltazero.amarok", "com.example.secretapp", locked,
                PrefMgr.APPLOCK_RELOCK_IMMEDIATE, 1300L));
    }

    @Test
    public void testM06_obfuscateFilenameByteLimitAndCollisionAvoidance() throws Exception {
        String ok = "a".repeat(255);
        String tooLong = "a".repeat(256);
        String multiByteOver = "é".repeat(128); // 256 UTF-8 bytes
        assertTrue(ObfuscateFileHider.isValidFilenameLength(ok));
        assertFalse(ObfuscateFileHider.isValidFilenameLength(tooLong));
        assertFalse(ObfuscateFileHider.isValidFilenameLength(multiByteOver));
        assertFalse(ObfuscateFileHider.isValidFilenameLength(""));
        assertFalse(ObfuscateFileHider.isValidFilenameLength(null));

        File dir = tempFolder.newFolder("collision");
        File original = new File(dir, "report.txt");
        Files.write(original.toPath(), "new".getBytes(StandardCharsets.UTF_8));
        // Pre-create encoded destination with "existing"
        String encodedName = "." + android.util.Base64.encodeToString(
                "report.txt".getBytes(StandardCharsets.UTF_8),
                ObfuscateFileHider.BASE64_TAG) + ObfuscateFileHider.FILENAME_NO_PROCESS_MARK;
        File existingDest = new File(dir, encodedName);
        Files.write(existingDest.toPath(), "existing".getBytes(StandardCharsets.UTF_8));

        Path moved = ObfuscateFileHider.processFilename(
                original.toPath(),
                BaseFileHider.ProcessMethod.HIDE,
                ObfuscateFileHider.FILENAME_NO_PROCESS_MARK
        );
        assertNull("Should skip rename when destination already exists", moved);
        assertEquals("existing", Files.readString(existingDest.toPath(), StandardCharsets.UTF_8));
        assertEquals("new", Files.readString(original.toPath(), StandardCharsets.UTF_8));
    }

    @Test
    public void testM07_filterVideosKeepsAudioOnlyDirsAndPlaylistStashIsOneShot() throws Exception {
        File dir = tempFolder.newFolder("music");
        File mp3 = new File(dir, "track.mp3");
        Files.write(mp3.toPath(), new byte[]{1, 2, 3});

        FileTreeHelper.FileTreeNode dirNode = new FileTreeHelper.FileTreeNode(dir, "music", true, false, 0);
        FileTreeHelper.FileTreeNode audioNode = new FileTreeHelper.FileTreeNode(mp3, "track.mp3", false, false, 1);
        dirNode.children.add(audioNode);
        dirNode.recursiveAudioCount = 1;
        dirNode.isExpanded = true;

        List<FileTreeHelper.FileTreeNode> flattened = FileTreeHelper.flattenTree(
                Collections.singletonList(dirNode), FileTreeHelper.FILTER_VIDEOS);
        assertEquals(2, flattened.size());

        ArrayList<String> paths = new ArrayList<>(Arrays.asList("/a.mp4", "/b.mp4"));
        ArrayList<String> titles = new ArrayList<>(Arrays.asList("A", "B"));
        String token = FileTreeHelper.stashPlaylist(paths, titles);
        FileTreeHelper.PlaylistPayload payload = FileTreeHelper.consumePlaylist(token);
        assertNotNull(payload);
        assertEquals(paths, payload.paths());
        assertEquals(titles, payload.titles());
        assertNull("Playlist token must be consumed on first read", FileTreeHelper.consumePlaylist(token));
    }

    @Test
    public void testM07_validateManualPathRejectsInvalidAndOverlappingPaths() throws Exception {
        File root = tempFolder.newFolder("vault_root");
        File child = new File(root, "sub");
        assertTrue(child.mkdirs());
        File other = tempFolder.newFolder("other_dir");

        Set<String> existing = new HashSet<>(Collections.singletonList(root.getAbsolutePath()));

        assertNull(FileListAdapter.validateManualPath(null, existing));
        assertNull(FileListAdapter.validateManualPath("   ", existing));
        assertNull(FileListAdapter.validateManualPath("relative/path", existing));
        assertNull(FileListAdapter.validateManualPath(new File(other, "missing").getAbsolutePath(), existing));
        assertNull(FileListAdapter.validateManualPath(root.getAbsolutePath(), existing));
        assertNull(FileListAdapter.validateManualPath(child.getAbsolutePath(), existing));

        String valid = FileListAdapter.validateManualPath(other.getAbsolutePath() + "/.", Collections.emptySet());
        assertEquals(other.toPath().normalize().toString(), valid);
    }

    @Test
    public void testM10_localStreamProxyTokenAndByteRanges() {
        assertEquals("abc-123", LocalStreamProxy.extractToken("http://127.0.0.1:4567/abc-123?foo=bar#frag"));
        assertEquals("abc-123", LocalStreamProxy.extractToken("/abc-123?x=1"));
        assertEquals("abc-123", LocalStreamProxy.extractToken("abc-123"));

        assertArrayEquals(new long[]{10, 20}, LocalStreamProxy.parseByteRange("bytes=10-20", 100));
        assertArrayEquals(new long[]{50, 99}, LocalStreamProxy.parseByteRange("bytes=50-", 100));
        assertArrayEquals(new long[]{80, 99}, LocalStreamProxy.parseByteRange("bytes=-20", 100));
        assertArrayEquals(new long[]{100, -2}, LocalStreamProxy.parseByteRange("bytes=100-150", 100));
        assertArrayEquals(new long[]{10, 99}, LocalStreamProxy.parseByteRange("bytes=10-500", 100));
        assertNull(LocalStreamProxy.parseByteRange("bytes=50-10", 100));
        assertNull(LocalStreamProxy.parseByteRange("items=0-5", 100));
        assertNull(LocalStreamProxy.parseByteRange(null, 100));
    }

    @Test
    public void testM11_networkStreamUrlValidation() {
        assertTrue(NetworkStreamBrowserActivity.isValidStreamUrl("https://example.com/video.mp4"));
        assertTrue(NetworkStreamBrowserActivity.isValidStreamUrl("http://192.168.1.2:8080/live.m3u8"));
        assertTrue(NetworkStreamBrowserActivity.isValidStreamUrl("rtsp://cam.local/stream1"));
        assertTrue(NetworkStreamBrowserActivity.isValidStreamUrl("rtmp://live.example.com/app/key"));
        assertTrue(NetworkStreamBrowserActivity.isValidStreamUrl("mms://media.example.com/feed"));

        assertFalse(NetworkStreamBrowserActivity.isValidStreamUrl(null));
        assertFalse(NetworkStreamBrowserActivity.isValidStreamUrl(""));
        assertFalse(NetworkStreamBrowserActivity.isValidStreamUrl("foo://bar"));
        assertFalse(NetworkStreamBrowserActivity.isValidStreamUrl("http://"));
        assertFalse(NetworkStreamBrowserActivity.isValidStreamUrl("http:// bad"));
    }

    @Test
    public void testM15_addFolderNormalizeAndColonSplit() {
        assertEquals("/storage/emulated/0/DCIM",
                AddFolderActivity.normalizeAbsolutePath("/storage/emulated/0/./DCIM/Camera/..").toString());
        assertNull(AddFolderActivity.normalizeAbsolutePath("   "));
        assertNull(AddFolderActivity.normalizeAbsolutePath(null));

        String[] split = AddFolderActivity.splitDocumentTreeUriPath("/tree/primary:Movies/2026: Best");
        assertNotNull(split);
        assertEquals(2, split.length);
        assertEquals("/tree/primary", split[0]);
        assertEquals("Movies/2026: Best", split[1]);
        assertNull(AddFolderActivity.splitDocumentTreeUriPath("/tree/no_colon"));
        assertNull(AddFolderActivity.splitDocumentTreeUriPath(null));
    }

    @Test
    public void testM16_updateUtilVersionComparison() {
        assertTrue(UpdateUtil.isNewerVersion("1.2.3", "v1.2.4"));
        assertTrue(UpdateUtil.isNewerVersion("v1.9.0", "2.0.0"));
        assertFalse(UpdateUtil.isNewerVersion("v2.0.0", "2.0.0"));
        assertFalse(UpdateUtil.isNewerVersion("2.1.0", "v2.0.9"));
    }
}
