package data.scripts;

import com.fs.starfarer.api.GameState;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.ui.LabelAPI;
import com.fs.starfarer.api.ui.UIComponentAPI;
import com.fs.starfarer.api.ui.UIPanelAPI;
import org.apache.log4j.Logger;

import java.util.List;

/**
 * Undoes the weapon, wing and hullmod filters when a mission from the game or another mod is selected. The filters
 * change specs that all missions share, and the other missions don't tell us when they're selected. So this looks at the
 * "Mission: ..." title on the mission screen: if it changes without one of our missions setting the filters again,
 * it's not one of ours.
 * Registered in data/config/settings.json, so it also runs on the title screen, where the missions are.
 */
public class SCVE_FilterResetPlugin extends BaseEveryFrameCombatPlugin {

    private static final Logger log = Global.getLogger(SCVE_FilterResetPlugin.class);
    private static final String MISSION_TITLE_PREFIX = "Mission: "; // hardcoded in the game

    private static boolean filtersChanged = false;
    private static LabelAPI missionTitle = null;
    private static String filteredMission = null;

    /** Call when a mission from this mod changes the filters. */
    static void reportFiltersSet() {
        filtersChanged = true;
    }

    /** Call when the filters are undone. */
    static void reportFiltersRestored() {
        filtersChanged = false;
        missionTitle = null;
        filteredMission = null;
    }

    @Override
    public void advance(float amount, List<InputEventAPI> events) {
        if (Global.getCurrentState() != GameState.TITLE) {
            return;
        }
        if (filtersChanged) {
            // the game sets the title before it loads the mission
            missionTitle = findMissionTitle(Global.getSettings().getScreenPanel());
            filteredMission = (missionTitle == null) ? null : missionTitle.getText();
            filtersChanged = false;
        } else if (missionTitle != null && !filteredMission.equals(missionTitle.getText())) {
            log.info("Undoing the filters for " + missionTitle.getText());
            SCVE_FilterUtils.restoreOriginalData(true, true, true);
        }
    }

    private static LabelAPI findMissionTitle(UIComponentAPI component) {
        if (component instanceof LabelAPI) {
            String text = ((LabelAPI) component).getText();
            return text != null && text.startsWith(MISSION_TITLE_PREFIX) ? (LabelAPI) component : null;
        }
        if (component instanceof UIPanelAPI) {
            for (UIComponentAPI child : ((UIPanelAPI) component).getChildrenCopy2()) {
                LabelAPI title = findMissionTitle(child);
                if (title != null) {
                    return title;
                }
            }
        }
        return null;
    }
}
