package deltazero.amarok;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.lang.reflect.Modifier;

import deltazero.amarok.ui.SetPasswordFragment;
import deltazero.amarok.ui.views.HexPatternView;
import deltazero.amarok.utils.HashUtil;
import deltazero.amarok.utils.SecurityUtil;
import deltazero.amarok.utils.StealthScheduler;

@RunWith(RobolectricTestRunner.class)
public class Batch4LowFixesTest {

    private Context context;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        PrefMgr.init(context);
        PrefMgr.getPrefs().edit().clear().commit();
        Hider.init();
    }

    @Test
    public void testL01_securityUtilFlagsAreVolatile() throws Exception {
        for (String fieldName : new String[]{"locked", "disguised", "decoyMode", "manualLock"}) {
            int modifiers = SecurityUtil.class.getDeclaredField(fieldName).getModifiers();
            assertTrue(fieldName + " must be volatile", Modifier.isVolatile(modifiers));
        }

        SecurityUtil.lockAndDisguise();
        PrefMgr.setAmarokPassword(HashUtil.calculateHash("1234"));
        assertTrue(SecurityUtil.isUnlockRequired());
        SecurityUtil.setDecoyMode(true);
        assertTrue(SecurityUtil.isDecoyMode());
        SecurityUtil.lock();
        assertFalse("lock() must clear decoy mode", SecurityUtil.isDecoyMode());
    }

    @Test
    public void testL02_setPinSixDigitValidation() {
        assertFalse(SetPasswordFragment.isValidSixDigitPin(null));
        assertFalse(SetPasswordFragment.isValidSixDigitPin(""));
        assertFalse(SetPasswordFragment.isValidSixDigitPin("12345"));
        assertFalse(SetPasswordFragment.isValidSixDigitPin("1234567"));
        assertFalse(SetPasswordFragment.isValidSixDigitPin("12ab56"));
        assertTrue(SetPasswordFragment.isValidSixDigitPin("000000"));
        assertTrue(SetPasswordFragment.isValidSixDigitPin("123456"));
    }

    @Test
    public void testL13_hexPatternInterpolatesCenterNodeForOppositeVertices() {
        assertEquals(6, HexPatternView.getIntermediateNode(0, 3));
        assertEquals(6, HexPatternView.getIntermediateNode(3, 0));
        assertEquals(6, HexPatternView.getIntermediateNode(1, 4));
        assertEquals(6, HexPatternView.getIntermediateNode(4, 1));
        assertEquals(6, HexPatternView.getIntermediateNode(2, 5));
        assertEquals(6, HexPatternView.getIntermediateNode(5, 2));

        assertEquals(-1, HexPatternView.getIntermediateNode(0, 1));
        assertEquals(-1, HexPatternView.getIntermediateNode(0, 2));
        assertEquals(-1, HexPatternView.getIntermediateNode(0, 6));
        assertEquals(-1, HexPatternView.getIntermediateNode(6, 3));
    }

    @Test
    public void testL13_stealthSchedulerRequestCodesAreDeterministicAndDisjoint() {
        int s1 = StealthScheduler.startRequestCode("rule-alpha");
        int e1 = StealthScheduler.endRequestCode("rule-alpha");
        int s2 = StealthScheduler.startRequestCode("rule-beta");
        int e2 = StealthScheduler.endRequestCode("rule-beta");

        assertTrue(s1 >= 0 && e1 >= 0 && s2 >= 0 && e2 >= 0);
        assertEquals(s1, StealthScheduler.startRequestCode("rule-alpha"));
        assertEquals(e1, StealthScheduler.endRequestCode("rule-alpha"));
        assertEquals(0, s1 % 2);
        assertEquals(1, e1 % 2);
        assertNotEquals(s1, e1);
        assertNotEquals(s1, s2);
        assertNotEquals(e1, e2);
    }
}
