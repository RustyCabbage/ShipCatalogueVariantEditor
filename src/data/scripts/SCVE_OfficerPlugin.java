package data.scripts;

import com.fs.starfarer.api.GameState;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.input.InputEventAPI;
import org.apache.log4j.Logger;

import java.util.List;

/**
 * Keeps the officer button on the mission refit screen. Needs MagicLib, but MagicLib is optional: every reference to it
 * is in SCVE_OfficerButton, which is only loaded when MagicLib is enabled.
 * Registered in data/config/settings.json, so it also runs on the title screen, where the missions are.
 */
public class SCVE_OfficerPlugin extends BaseEveryFrameCombatPlugin {

    private static final Logger log = Global.getLogger(SCVE_OfficerPlugin.class);
    private static final String MAGICLIB_ID = "MagicLib";
    private static final float CHECK_INTERVAL = 0.1f;

    private static Boolean available = null;
    private float timer = 0f;

    /** Whether the officer button is used instead of the officer hullmods. */
    public static boolean isAvailable() {
        if (available == null) {
            available = false;
            if (Global.getSettings().getModManager().isModEnabled(MAGICLIB_ID)) {
                try {
                    available = SCVE_OfficerButton.isSupported();
                } catch (Throwable t) { // a version of MagicLib without the classes we need
                    log.warn("This version of MagicLib can't be used for the officer button", t);
                }
            }
        }
        return available;
    }

    @Override
    public void advance(float amount, List<InputEventAPI> events) {
        if (Global.getCurrentState() != GameState.TITLE || !isAvailable()) {
            return;
        }
        timer -= amount;
        if (timer > 0f) {
            return;
        }
        timer = CHECK_INTERVAL;
        try {
            SCVE_OfficerButton.update();
        } catch (Throwable t) { // reflection into the game's UI: never crash the title screen over it
            available = false;
            log.error("Turning off the officer button until the game is restarted", t);
        }
    }
}
