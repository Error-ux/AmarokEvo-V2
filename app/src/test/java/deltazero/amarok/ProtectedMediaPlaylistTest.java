package deltazero.amarok;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.util.Base64;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.Arrays;

import deltazero.amarok.filehider.ObfuscateFileHider;
import deltazero.amarok.utils.ProtectedMediaManager;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ProtectedMediaPlaylistTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private Context context;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        ProtectedMediaManager.restoreAll(context, true);
    }

    private File createHeaderHiddenFile(String cleanName, byte[] cleanBytes) throws Exception {
        String encoded = "."
                + Base64.encodeToString(cleanName.getBytes(UTF_8), ObfuscateFileHider.BASE64_TAG)
                + ObfuscateFileHider.FILENAME_HEADER_PROCESS_MARK;
        File hidden = new File(tempFolder.getRoot(), encoded);
        try (FileOutputStream fos = new FileOutputStream(hidden)) {
            fos.write(cleanBytes);
        }
        assertTrue(ObfuscateFileHider.processFileHeader(hidden.toPath()));
        return hidden;
    }

    @Test
    public void testSequentialHiddenPlaylistPrepareAndRestore() throws Exception {
        byte[] content1 = "ftypmp42_clip_one_payload_bytes".getBytes(UTF_8);
        byte[] content2 = "ftypmp42_clip_two_payload_bytes".getBytes(UTF_8);
        byte[] content3 = "ftypmp42_clip_three_payload_bytes".getBytes(UTF_8);

        File h1 = createHeaderHiddenFile("clip1.mp4", content1);
        File h2 = createHeaderHiddenFile("clip2.mp4", content2);
        File h3 = createHeaderHiddenFile("clip3.mp4", content3);

        // Track 1
        File p1 = ProtectedMediaManager.prepareOrResolveForPlayback(context, h1);
        assertTrue(p1.exists());
        assertFalse(ProtectedMediaManager.isProtected(p1));
        assertEquals("clip1.mp4", p1.getName());
        assertArrayEquals(content1, Files.readAllBytes(p1.toPath()));

        // While Track 1 is decoded, re-resolving its original hidden path returns p1
        File p1Again = ProtectedMediaManager.prepareOrResolveForPlayback(context, h1);
        assertEquals(p1.getAbsolutePath(), p1Again.getAbsolutePath());
        assertTrue(ProtectedMediaManager.isSameTarget(context, p1, h1));
        assertFalse(ProtectedMediaManager.isSameTarget(context, p1, h2));

        // Next -> Track 2: restore Track 1, prepare Track 2
        ProtectedMediaManager.finishPlayback(context, p1);
        assertTrue(h1.exists());
        assertFalse(p1.exists());
        assertFalse(Arrays.equals(content1, Files.readAllBytes(h1.toPath())));

        File p2 = ProtectedMediaManager.prepareOrResolveForPlayback(context, h2);
        assertTrue(p2.exists());
        assertFalse(ProtectedMediaManager.isProtected(p2));
        assertEquals("clip2.mp4", p2.getName());
        assertArrayEquals(content2, Files.readAllBytes(p2.toPath()));

        // Next -> Track 3: restore Track 2, prepare Track 3
        ProtectedMediaManager.finishPlayback(context, p2);
        assertTrue(h2.exists());
        assertFalse(p2.exists());

        File p3 = ProtectedMediaManager.prepareOrResolveForPlayback(context, h3);
        assertTrue(p3.exists());
        assertFalse(ProtectedMediaManager.isProtected(p3));
        assertEquals("clip3.mp4", p3.getName());
        assertArrayEquals(content3, Files.readAllBytes(p3.toPath()));

        // Exit -> restore Track 3
        ProtectedMediaManager.finishPlayback(context, p3);
        assertTrue(h3.exists());
        assertFalse(p3.exists());
        assertFalse(Arrays.equals(content3, Files.readAllBytes(h3.toPath())));
    }

    @Test
    public void testCleanFilenameCollisionUsesAlternateNameAndRestoresSafely() throws Exception {
        byte[] unrelatedBytes = "unrelated_visible_video".getBytes(UTF_8);
        File unrelated = new File(tempFolder.getRoot(), "video.mp4");
        try (FileOutputStream fos = new FileOutputStream(unrelated)) {
            fos.write(unrelatedBytes);
        }

        byte[] hiddenBytes = "hidden_secret_video_bytes".getBytes(UTF_8);
        File hidden = createHeaderHiddenFile("video.mp4", hiddenBytes);

        File prepared = ProtectedMediaManager.prepareOrResolveForPlayback(context, hidden);
        assertTrue(prepared.exists());
        assertNotEquals(unrelated.getAbsolutePath(), prepared.getAbsolutePath());
        assertTrue(prepared.getName().endsWith(".mp4"));
        assertArrayEquals(hiddenBytes, Files.readAllBytes(prepared.toPath()));
        assertArrayEquals(unrelatedBytes, Files.readAllBytes(unrelated.toPath()));

        assertNotNull(ProtectedMediaManager.findActiveCleanFile(context, hidden));

        ProtectedMediaManager.finishPlayback(context, prepared);
        assertTrue(hidden.exists());
        assertFalse(prepared.exists());
        assertArrayEquals(unrelatedBytes, Files.readAllBytes(unrelated.toPath()));
    }
}
