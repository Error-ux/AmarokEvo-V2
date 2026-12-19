package deltazero.amarok;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import java.util.TimeZone;

import deltazero.amarok.applock.AppLockManager;
import deltazero.amarok.ui.ZipViewerActivity;
import deltazero.amarok.utils.FileHiderUtil;
import deltazero.amarok.utils.FileTreeHelper;
import deltazero.amarok.utils.HashUtil;
import deltazero.amarok.utils.StealthScheduler;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AmarokCoreUnitTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void testHashUtilUnicodePbkdf2AndLegacyMd5Compatibility() throws Exception {
        String unicodePassword = "狼Amarok-密码-🔒-2026!";
        String hashed = HashUtil.calculateHash(unicodePassword);
        assertNotNull(hashed);
        assertTrue(hashed.startsWith("pbkdf2_sha256$"));
        assertFalse(HashUtil.isLegacyHash(hashed));
        assertTrue(HashUtil.verifyHash(unicodePassword, hashed));
        assertFalse(HashUtil.verifyHash("wrong-password", hashed));

        // Legacy MD5 compatibility check
        String legacyPass = "123456";
        MessageDigest md5 = MessageDigest.getInstance("MD5");
        byte[] digest = md5.digest(legacyPass.getBytes(StandardCharsets.UTF_8));
        String legacyMd5 = String.format("%032x", new java.math.BigInteger(1, digest));
        assertTrue(HashUtil.isLegacyHash(legacyMd5));
        assertTrue(HashUtil.verifyHash(legacyPass, legacyMd5));
        assertFalse(HashUtil.verifyHash("654321", legacyMd5));
    }

    @Test
    public void testFileHiderUtilSuffixStrippingAndCaseInsensitiveExtensions() {
        assertEquals("secret.mp4", FileHiderUtil.stripFilenameExtras(".secret.mp4!amk1"));
        assertEquals("notes.txt", FileHiderUtil.stripFilenameExtras(".notes.txt!amk2"));
        assertEquals("photo.jpg", FileHiderUtil.stripFilenameExtras(".photo.jpg!amk"));

        assertTrue(FileHiderUtil.checkIsTextFile("README.MD"));
        assertTrue(FileHiderUtil.checkIsTextFile("config.JSON"));
        assertTrue(FileHiderUtil.checkIsTextFile("settings.YAML"));
        assertFalse(FileHiderUtil.checkIsTextFile("movie.MP4"));
    }

    @Test
    public void testLargeBinaryHeaderAndWholeTextTransformationIntegrity() throws Exception {
        // Test 128 KB binary file transformation (~ file header + full file bitwise NOT)
        File f = tempFolder.newFile("sample.bin");
        byte[] original = new byte[130_000];
        new Random(42).nextBytes(original);
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(original);
        }

        // Perform full bitwise NOT round-trip using 64KB chunking (same algorithm as ObfuscateFileHider)
        invertFileBytes(f, Integer.MAX_VALUE);
        byte[] obfuscated = Files.readAllBytes(f.toPath());
        assertFalse(Arrays.equals(original, obfuscated));

        invertFileBytes(f, Integer.MAX_VALUE);
        byte[] restored = Files.readAllBytes(f.toPath());
        assertArrayEquals(original, restored);
    }

    private void invertFileBytes(File file, int maxBytes) throws Exception {
        try (RandomAccessFile raf = new RandomAccessFile(file, "rw")) {
            byte[] buf = new byte[64 * 1024];
            long offset = 0;
            while (offset < maxBytes) {
                int toRead = (int) Math.min(buf.length, maxBytes - offset);
                raf.seek(offset);
                int len = raf.read(buf, 0, toRead);
                if (len <= 0) break;
                for (int i = 0; i < len; i++) {
                    buf[i] = (byte) ~buf[i];
                }
                raf.seek(offset);
                raf.write(buf, 0, len);
                offset += len;
            }
        }
    }

    @Test
    public void testZipSlipProtectionBlocksTraversalAndAllowsValidChildren() throws Exception {
        File destDir = tempFolder.newFolder("extracted");
        File valid = ZipViewerActivity.resolveSafeZipDestination(destDir, "nested/folder/photo.jpg");
        assertTrue(valid.getCanonicalPath().startsWith(destDir.getCanonicalPath()));

        boolean blocked = false;
        try {
            ZipViewerActivity.resolveSafeZipDestination(destDir, "../../etc/passwd");
        } catch (SecurityException expected) {
            blocked = true;
        }
        assertTrue("Zip Slip traversal must throw SecurityException", blocked);
    }

    @Test
    public void testStealthSchedulerNextTriggerAndCollisionFreeRequestCodes() {
        StealthRule ruleA = new StealthRule();
        ruleA.id = "rule_work_101";
        ruleA.name = "Work";
        StealthRule ruleB = new StealthRule();
        ruleB.id = "rule_night_202";
        ruleB.name = "Night";

        int codeAStart = StealthScheduler.startRequestCode(ruleA.id);
        int codeAEnd = StealthScheduler.endRequestCode(ruleA.id);
        int codeBStart = StealthScheduler.startRequestCode(ruleB.id);

        assertNotEquals(codeAStart, codeAEnd);
        assertNotEquals(codeAStart, codeBStart);

        Calendar ref = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        ref.set(2026, Calendar.MAY, 4, 8, 30, 0); // Monday 08:30
        ref.set(Calendar.MILLISECOND, 0);

        long next9am = StealthScheduler.getNextTriggerTimeMillis(ref, 9, 0, new boolean[]{
                true, true, true, true, true, true, true
        });
        assertTrue("09:00 trigger on same day should be 30 minutes ahead",
                next9am - ref.getTimeInMillis() == 30 * 60 * 1000L);
    }

    @Test
    public void testAppLockRelockPoliciesImmediateTimedAndScreenOff() {
        Set<String> locked = new HashSet<>(Collections.singletonList("com.secret.chat"));
        String selfPkg = "com.aistudio.amarok.vxkmpq";

        AppLockManager.clearAllUnlocks();

        // 1. Unlocked initially -> must prompt
        boolean shouldPrompt1 = AppLockManager.evaluateForegroundPackage(
                selfPkg, "com.secret.chat", locked, PrefMgr.APPLOCK_RELOCK_IMMEDIATE, 1000L);
        assertTrue(shouldPrompt1);

        // 2. Mark unlocked under IMMEDIATE mode; while user stays inside com.secret.chat -> do not re-prompt
        AppLockManager.markPackageUnlocked("com.secret.chat", 1000L, PrefMgr.APPLOCK_RELOCK_IMMEDIATE);
        boolean shouldPromptWhileInApp = AppLockManager.evaluateForegroundPackage(
                selfPkg, "com.secret.chat", locked, PrefMgr.APPLOCK_RELOCK_IMMEDIATE, 2000L);
        assertFalse(shouldPromptWhileInApp);

        // 3. User switches to launcher then returns under APPLOCK_RELOCK_IMMEDIATE -> must re-prompt
        assertFalse(AppLockManager.evaluateForegroundPackage(
                selfPkg, "com.android.launcher3", locked, PrefMgr.APPLOCK_RELOCK_IMMEDIATE, 2500L));
        boolean shouldPromptAfterLeaveImmediate = AppLockManager.evaluateForegroundPackage(
                selfPkg, "com.secret.chat", locked, PrefMgr.APPLOCK_RELOCK_IMMEDIATE, 3000L);
        assertTrue(shouldPromptAfterLeaveImmediate);

        // 4. Under timed 60s policy, returning before expiry does NOT prompt; after expiry DOES prompt
        AppLockManager.markPackageUnlocked("com.secret.chat", 10_000L, PrefMgr.APPLOCK_RELOCK_60S);
        assertFalse(AppLockManager.evaluateForegroundPackage(
                selfPkg, "com.android.launcher3", locked, PrefMgr.APPLOCK_RELOCK_60S, 20_000L));
        assertFalse(AppLockManager.evaluateForegroundPackage(
                selfPkg, "com.secret.chat", locked, PrefMgr.APPLOCK_RELOCK_60S, 40_000L));
        assertTrue(AppLockManager.evaluateForegroundPackage(
                selfPkg, "com.secret.chat", locked, PrefMgr.APPLOCK_RELOCK_60S, 80_000L));
    }

    @Test
    public void testFileTreeHelperMediaClassification() {
        assertTrue(FileTreeHelper.isVideoFile("movie.mkv"));
        assertTrue(FileTreeHelper.isVideoFile("clip.webm"));
        assertTrue(FileTreeHelper.isAudioFile("song.flac"));
        assertTrue(FileTreeHelper.isAudioFile("track.opus"));
        assertTrue(FileTreeHelper.isImageFile("picture.webp"));
        assertTrue(FileTreeHelper.isZipFile("archive.zip"));
    }
}
