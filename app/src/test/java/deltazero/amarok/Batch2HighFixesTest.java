package deltazero.amarok;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import deltazero.amarok.filehider.ObfuscateFileHider;
import deltazero.amarok.mpvex.NetworkMediaClient;
import deltazero.amarok.receivers.ScreenStatusReceiver;
import deltazero.amarok.utils.FileHiderUtil;
import deltazero.amarok.utils.FileTreeHelper;
import deltazero.amarok.utils.HashUtil;
import deltazero.amarok.utils.ProtectedMediaManager;
import deltazero.amarok.utils.StealthScheduler;

@RunWith(RobolectricTestRunner.class)
public class Batch2HighFixesTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private Context context;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        PrefMgr.init(context);
        PrefMgr.getPrefs().edit().clear().commit();
        Hider.init();
    }

    @Test
    public void testH03_autoRelockCheckRecognizesPatternPinAndDecoyLocks() {
        assertFalse(PrefMgr.hasAnyVaultLockConfigured());
        PrefMgr.setAmarokPatternHash(HashUtil.calculateHash("0-1-3-4"));
        assertTrue(PrefMgr.hasAnyVaultLockConfigured());
        PrefMgr.setAmarokPatternHash(null);
        PrefMgr.setAmarokPassword(HashUtil.calculateHash("123456"));
        assertTrue(PrefMgr.hasAnyVaultLockConfigured());
        PrefMgr.setAmarokPassword(null);
        PrefMgr.setDecoyPasscode(HashUtil.calculateHash("654321"));
        assertTrue(PrefMgr.hasAnyVaultLockConfigured());
    }

    @Test
    public void testH06_fileHiderUtil_rejectsSmallBinaryUnknownExtensionAsText() throws Exception {
        File binary = tempFolder.newFile("mystery.binx");
        try (FileOutputStream fos = new FileOutputStream(binary)) {
            fos.write(new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x01});
        }
        assertFalse("Small binary file with NUL bytes must not be treated as text",
                FileHiderUtil.isLikelyPlainTextContent(binary.toPath()));

        File plain = tempFolder.newFile("notes.custom");
        Files.write(plain.toPath(), "Hello Amarok\nLine 2\n".getBytes(StandardCharsets.UTF_8));
        assertTrue("Printable plain text file should be recognized",
                FileHiderUtil.isLikelyPlainTextContent(plain.toPath()));
    }

    @Test
    public void testH07_resolveSingleFileHideMark_respectsToggleAndMode() throws Exception {
        File txt = tempFolder.newFile("note.txt");
        Files.write(txt.toPath(), "secret notes".getBytes(StandardCharsets.UTF_8));
        assertEquals(ObfuscateFileHider.FILENAME_NO_PROCESS_MARK,
                FileTreeHelper.resolveSingleFileHideMark(txt.toPath(), false, true, true));
        assertEquals(ObfuscateFileHider.FILENAME_HEADER_PROCESS_MARK,
                FileTreeHelper.resolveSingleFileHideMark(txt.toPath(), true, false, false));
        assertEquals(ObfuscateFileHider.FILENAME_FULL_PROCESS_MARK,
                FileTreeHelper.resolveSingleFileHideMark(txt.toPath(), true, true, false));
    }

    @Test
    public void testH09_hiderStateIntersectionAndPartialOps() {
        Set<String> configured = new HashSet<>(Arrays.asList("/a", "/b"));
        Set<String> hiddenWithStale = new HashSet<>(Arrays.asList("/a", "/deleted"));
        Set<String> intersected = Hider.intersectWithConfiguredPaths(hiddenWithStale, configured);
        assertEquals(Collections.singleton("/a"), intersected);

        assertFalse("Files-only hide should not mark global HIDDEN when apps are configured",
                Hider.shouldMarkGlobalHidden(false, true, 2, 2, configured));
        assertTrue("Files-only hide marks global HIDDEN when no apps are configured",
                Hider.shouldMarkGlobalHidden(false, true, 0, 2, configured));
        assertTrue("Apps+files hide marks global HIDDEN",
                Hider.shouldMarkGlobalHidden(true, true, 2, 2, configured));
    }

    @Test
    public void testH12_protectedMediaManager_preservesZipPreviewWhenLeased() throws Exception {
        File previewDir = new File(context.getCacheDir(), "zip_preview");
        previewDir.mkdirs();
        File previewFile = new File(previewDir, "nested/sample.txt");
        previewFile.getParentFile().mkdirs();
        Files.write(previewFile.toPath(), "preview".getBytes(StandardCharsets.UTF_8));

        ProtectedMediaManager.acquireLease();
        try {
            ProtectedMediaManager.restoreAll(context, false);
            assertTrue("Non-forced restoreAll must keep zip_preview while lease is active",
                    previewFile.exists());
        } finally {
            ProtectedMediaManager.releaseLease();
        }

        ProtectedMediaManager.restoreAll(context, false);
        assertFalse("Non-forced restoreAll clears zip_preview once no lease is active",
                previewFile.exists());
    }

    @Test
    public void testH13_webDavEncodingAndSmbNormalization() {
        String encoded = NetworkMediaClient.encodeWebDavPath("/My Folder/a#b?c%20é.mp4");
        assertEquals("/My%20Folder/a%23b%3Fc%2520%C3%A9.mp4", encoded);

        assertEquals("/dir/file.mp4",
                NetworkMediaClient.extractWebDavHrefPath("https://nas.local:8443/dir/file.mp4"));
        assertEquals("Media", NetworkMediaClient.extractSmbShare("Media\\Movies"));
        assertEquals("Media", NetworkMediaClient.extractSmbShare("/Media\\Movies"));
        assertEquals("Movies\\clip.mp4", NetworkMediaClient.normalizeSmbSubPath("Media", "Media/Movies/clip.mp4"));
        assertEquals("", NetworkMediaClient.normalizeSmbSubPath("Media", "/Media"));
    }

    @Test
    public void testH15_stealthSchedulerOvernightRangeShiftsEndWeekdays() {
        // Mon–Fri = indices 1..5
        boolean[] monFri = {false, true, true, true, true, true, false};
        boolean[] endDays = StealthScheduler.getEffectiveEndWeekdays(22, 0, 7, 0, monFri);
        boolean[] tueSat = {false, false, true, true, true, true, true};
        assertArrayEquals(tueSat, endDays);

        boolean[] sameDay = StealthScheduler.getEffectiveEndWeekdays(9, 0, 17, 0, monFri);
        assertArrayEquals(monFri, sameDay);
    }

    @Test
    public void testH16_screenOffRuleWorkNamesAreDistinctPerRule() {
        String w1 = ScreenStatusReceiver.ruleWorkName("rule-1");
        String w2 = ScreenStatusReceiver.ruleWorkName("rule-2");
        assertFalse("Per-rule WorkManager names must not collide", w1.equals(w2));
    }
}
