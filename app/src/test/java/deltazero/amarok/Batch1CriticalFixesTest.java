package deltazero.amarok;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;
import android.content.pm.ApplicationInfo;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.xml.sax.SAXParseException;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import javax.xml.parsers.DocumentBuilderFactory;

import deltazero.amarok.mpvex.NetworkMediaClient;
import deltazero.amarok.ui.SecurityAuthActivity;
import deltazero.amarok.ui.SecurityAuthForQSActivity;
import deltazero.amarok.utils.HashUtil;
import deltazero.amarok.utils.SecurityUtil;

@RunWith(RobolectricTestRunner.class)
public class Batch1CriticalFixesTest {

    private Context context;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        PrefMgr.init(context);
        PrefMgr.getPrefs().edit().clear().commit();
        Hider.init();
    }

    @Test
    public void testC01_hasAnyVaultLockConfigured_detectsPatternAndPinOnly() {
        assertFalse(PrefMgr.hasAnyVaultLockConfigured());

        PrefMgr.setAmarokPatternHash(HashUtil.calculateHash("0-1-2-3"));
        assertTrue(PrefMgr.hasAnyVaultLockConfigured());

        PrefMgr.setAmarokPatternHash(null);
        assertFalse(PrefMgr.hasAnyVaultLockConfigured());

        PrefMgr.setAmarokPassword(HashUtil.calculateHash("123456"));
        assertTrue(PrefMgr.hasAnyVaultLockConfigured());

        PrefMgr.setAmarokPassword(null);
        PrefMgr.setDecoyPasscode(HashUtil.calculateHash("654321"));
        assertTrue(PrefMgr.hasAnyVaultLockConfigured());
    }

    @Test
    public void testC03_qsUnhide_onlyAllowedForMasterNonDecoyOutcome() {
        assertTrue(SecurityAuthForQSActivity.shouldUnhideForOutcome(
                SecurityAuthActivity.AuthOutcome.MASTER, false));
        assertFalse(SecurityAuthForQSActivity.shouldUnhideForOutcome(
                SecurityAuthActivity.AuthOutcome.MASTER, true));
        assertFalse(SecurityAuthForQSActivity.shouldUnhideForOutcome(
                SecurityAuthActivity.AuthOutcome.DECOY, false));
        assertFalse(SecurityAuthForQSActivity.shouldUnhideForOutcome(
                SecurityAuthActivity.AuthOutcome.DECOY, true));
        assertFalse(SecurityAuthForQSActivity.shouldUnhideForOutcome(
                SecurityAuthActivity.AuthOutcome.DURESS, false));
    }

    @Test
    public void testC04_saltedPbkdf2HashesRequireVerifyHashNotEquals() {
        String hash1 = HashUtil.calculateHash("1234");
        String hash2 = HashUtil.calculateHash("1234");
        assertFalse("Salted PBKDF2 hashes must differ", hash1.equals(hash2));
        assertTrue(HashUtil.verifyHash("1234", hash1));
        assertTrue(HashUtil.verifyHash("1234", hash2));
        assertFalse(HashUtil.verifyHash("9999", hash1));
    }

    @Test
    public void testC05_hiderHide_doesNotUnlockSecurityWhenDisableOnUnhiddenEnabled() {
        PrefMgr.setAmarokPassword(HashUtil.calculateHash("1234"));
        PrefMgr.setDisableSecurityWhenUnhidden(true);
        SecurityUtil.lockAndDisguise();

        // Hide with no apps/files returns early without modifying security state
        Hider.hide(context, false, false);
        assertTrue("Vault must remain locked during hide", SecurityUtil.isUnlockRequired());
    }

    @Test
    public void testC09_webDavXmlFactory_rejectsDoctypeXxePayload() throws Exception {
        String xxePayload = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<!DOCTYPE foo [ <!ENTITY xxe SYSTEM \"file:///etc/passwd\"> ]>"
                + "<multistatus xmlns=\"DAV:\"><response><href>&xxe;</href></response></multistatus>";
        DocumentBuilderFactory factory = NetworkMediaClient.createSafeXmlFactory();
        try {
            factory.newDocumentBuilder().parse(
                    new ByteArrayInputStream(xxePayload.getBytes(StandardCharsets.UTF_8)));
            fail("Expected SAXParseException rejecting DOCTYPE/XXE payload");
        } catch (SAXParseException expected) {
            // Pass
        }
    }

    @Test
    public void testC10_manifestDisablesAllowBackup() {
        ApplicationInfo info = context.getApplicationInfo();
        assertFalse("allowBackup must be disabled for vault privacy",
                (info.flags & ApplicationInfo.FLAG_ALLOW_BACKUP) != 0);
    }
}
