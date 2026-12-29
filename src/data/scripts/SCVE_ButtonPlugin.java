package data.scripts;

import com.fs.starfarer.api.GameState;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.input.InputEventAPI;
import org.apache.log4j.Logger;

import java.util.List;

/**
 * Keeps the officer and save buttons on the mission refit screen and the custom filters button on the mission screen.
 * They need MagicLib, but MagicLib is optional: every reference to it is in SCVE_OfficerButton and SCVE_FilterButton,
 * which are only loaded when MagicLib is enabled.
 * Registered in data/config/settings.json, so it also runs on the title screen, where the missions are.
 */
public class SCVE_ButtonPlugin extends BaseEveryFrameCombatPlugin {

    private static final Logger log = Global.getLogger(SCVE_ButtonPlugin.class);
    private static final String MAGICLIB_ID = "MagicLib";
    private static final float CHECK_INTERVAL = 0.1f;

    private static final String ALL_MISSIONS_SETTING = "SCVE_officerButtonInAllMissions";

    private static Boolean available = null;
    private float timer = 0f;

    /** Whether MagicLib is enabled and has what the buttons need. */
    public static boolean isAvailable() {
        if (available == null) {
            available = false;
            if (Global.getSettings().getModManager().isModEnabled(MAGICLIB_ID)) {
                try {
                    available = SCVE_OfficerButton.isSupported();
                } catch (Throwable t) { // a version of MagicLib without the classes we need
                    log.warn("This version of MagicLib can't be used for the officer, save and filter buttons", t);
                }
            }
        }
        return available;
    }

    /** Whether the selected mission's refit screen has the officer and save buttons. */
    public static boolean isShownInSelectedMission() {
        return Global.getCurrentState() == GameState.TITLE
                && isAvailable()
                && (SCVE_FilterResetPlugin.isOwnMissionSelected() || Global.getSettings().getBoolean(ALL_MISSIONS_SETTING));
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
            SCVE_FilterButton.update();
            if (isShownInSelectedMission()) {
                SCVE_OfficerButton.update();
            } else {
                SCVE_OfficerButton.remove();
            }
        } catch (Throwable t) { // reflection into the game's UI: never crash the title screen over it
            available = false;
            log.error("Turning off the officer, save and filter buttons until the game is restarted", t);
        }
    }
}
