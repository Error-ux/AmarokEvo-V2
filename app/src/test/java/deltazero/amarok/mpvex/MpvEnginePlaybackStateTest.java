package deltazero.amarok.mpvex;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class MpvEnginePlaybackStateTest {

    @Test
    public void testEndFileIgnoredDuringTrackSwitchAndStop() {
        MpvEngine engine = MpvEngine.getInstance();

        // When switching tracks (loadfile replace / stop), END_FILE must never trigger auto-next
        engine.beginMediaSwitch();
        assertFalse(engine.handleNativeEndFileEvent());
        assertFalse(engine.handleEofReachedProperty(true));

        // Even while file is active, an early END_FILE far from duration must not cascade
        engine.setPlaybackStateForTest(true, false, 12.0, 120.0);
        assertFalse(engine.handleNativeEndFileEvent());
    }

    @Test
    public void testNaturalEofTriggersOnceWithKeepOpen() {
        MpvEngine engine = MpvEngine.getInstance();

        engine.beginMediaSwitch();
        engine.markMediaLoaded();

        assertFalse(engine.handleEofReachedProperty(false));
        assertTrue(engine.handleEofReachedProperty(true));
        // Duplicate EOF notifications must be suppressed
        assertFalse(engine.handleEofReachedProperty(true));
        assertFalse(engine.handleNativeEndFileEvent());
    }

    @Test
    public void testNativeEndFileNearDurationTriggersOnce() {
        MpvEngine engine = MpvEngine.getInstance();

        engine.setPlaybackStateForTest(true, false, 119.5, 120.0);
        assertTrue(engine.handleNativeEndFileEvent());
        assertFalse(engine.handleNativeEndFileEvent());
    }
}
