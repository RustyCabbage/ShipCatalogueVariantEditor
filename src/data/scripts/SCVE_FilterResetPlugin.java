package data.scripts;

import com.fs.starfarer.api.GameState;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.listeners.CodexEventListener;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.ui.LabelAPI;
import com.fs.starfarer.api.ui.UIComponentAPI;
import com.fs.starfarer.api.ui.UIPanelAPI;
import org.apache.log4j.Logger;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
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
    private static boolean paused = false; // the filters are off because the main menu is shown
    private static boolean pausedForCodex = false; // or because the codex is open on top of the mission or refit screen

    private static final float CHECK_INTERVAL = 0.1f;
    private static boolean canCheckScreen = true;
    private float timer = 0f;

    /** Call when a mission from this mod changes the filters. */
    static void reportFiltersSet() {
        filtersChanged = true;
        paused = false;
        pausedForCodex = false;
    }

    static boolean isPausedForCodex() {
        return pausedForCodex;
    }

    /** Whether the selected mission is from this mod. Only for the main menu. */
    static boolean isOwnMissionSelected() {
        return missionTitle != null && missionTitle.getText().equals(filteredMission);
    }

    /** Call when the filters are undone. */
    static void reportFiltersRestored() {
        filtersChanged = false;
        missionTitle = null;
        filteredMission = null;
        paused = false;
        pausedForCodex = false;
    }

    @Override
    public void advance(float amount, List<InputEventAPI> events) {
        if (pausedForCodex) { // also in battles, where the codex can be opened too
            if (Global.getSettings().isShowingCodex()) {
                return;
            }
            pausedForCodex = false;
            SCVE_FilterUtils.resumeFiltersAfterCodex();
        }
        if (Global.getCurrentState() != GameState.TITLE) {
            return;
        }
        SCVE_MissionLoadouts.saveChanges();
        if (filtersChanged) {
            // the game sets the title before it loads the mission
            missionTitle = findLabel(getMissionDetail(), MISSION_TITLE_PREFIX);
            filteredMission = (missionTitle == null) ? null : missionTitle.getText();
            filtersChanged = false;
            if (missionTitle == null) {
                log.warn("Could not find the mission's title. The filters will stay on in other missions");
            }
        } else if (missionTitle != null && !filteredMission.equals(missionTitle.getText())) {
            log.info("Undoing the filters for " + missionTitle.getText());
            SCVE_FilterUtils.restoreOriginalData();
        } else if (missionTitle != null && canCheckScreen) {
            timer -= amount;
            if (timer <= 0f) {
                timer = CHECK_INTERVAL;
                addCodexListener();
                checkScreen();
            }
        }
    }

    // F2 opens the codex on top of any screen, and it looks up the costs as soon as it's open. Listeners are called right
    // before that. They belong to the campaign, and the title screen has an empty one that the game sometimes replaces
    private static void addCodexListener() {
        SectorAPI sector = Global.getSector();
        if (sector != null && !sector.getListenerManager().hasListenerOfClass(CodexListener.class)) {
            sector.getListenerManager().addListener(new CodexListener(), true);
        }
    }

    private static class CodexListener implements CodexEventListener {
        @Override
        public void reportAboutToOpenCodex() {
            if (SCVE_FilterUtils.pauseFiltersForCodex()) {
                pausedForCodex = true;
            }
        }

        // the codex is still fading out, so advance() waits until it's gone
        @Override
        public void reportClosedCodex() {
        }
    }

    // the codex, new games and saved games are opened from the main menu, and the filters would change those too. The
    // selected mission stays selected, and the game doesn't load it again when the player goes back to it
    private static void checkScreen() {
        boolean menuShown = false, missionsShown = false;
        try {
            for (UIComponentAPI child : Global.getSettings().getScreenPanel().getChildrenCopy2()) {
                if (callIfPresent(child, "getMainMenu") != null) {
                    menuShown = isShown(child);
                }
                Object detail = callIfPresent(child, "getMissionDetail");
                if (detail instanceof UIPanelAPI) {
                    missionsShown = isShown(child);
                    // the game makes a new mission screen after every battle
                    LabelAPI title = findLabel((UIPanelAPI) detail, MISSION_TITLE_PREFIX);
                    if (title != null) {
                        missionTitle = title; // if it's another mission, the filters are undone in the next frame
                    }
                }
            }
        } catch (Throwable t) {
            canCheckScreen = false;
            log.warn("Could not look up what is shown. The filters will stay on in the main menu", t);
            return;
        }
        if (menuShown && !paused) {
            SCVE_FilterUtils.pauseFilters();
            paused = true;
        } else if (paused && missionsShown && !menuShown) {
            SCVE_FilterUtils.resumeFilters();
            paused = false;
        }
    }

    private static boolean isShown(UIComponentAPI component) throws Throwable {
        Object fader = callIfPresent(component, "getFader");
        return !Boolean.TRUE.equals(callIfPresent(fader, "isFadingOut"))
                && (Boolean.TRUE.equals(callIfPresent(fader, "isFadingIn")) || (Float) callIfPresent(fader, "getBrightness") > 0f);
    }

    // the panel with the selected mission's title and fleet. It's inside a frame that the API can't look into, so this
    // calls the mission screen's own function by name. If a game update changes it, the filters just aren't undone
    static UIPanelAPI getMissionDetail() {
        try {
            for (UIComponentAPI child : Global.getSettings().getScreenPanel().getChildrenCopy2()) {
                Object detail = callIfPresent(child, "getMissionDetail");
                if (detail instanceof UIPanelAPI) {
                    return (UIPanelAPI) detail;
                }
            }
        } catch (Throwable t) {
            log.warn("Could not look up the selected mission", t);
        }
        return null;
    }

    // calls the public method with this name and no parameters. null if there isn't one
    private static Object callIfPresent(Object object, String name) throws Throwable {
        // the game doesn't let mods use this class by name
        Class<?> methodClass = Class.forName("java.lang.reflect.Method", false, Class.class.getClassLoader());
        MethodHandle getMethod = MethodHandles.lookup().findVirtual(Class.class, "getMethod",
                MethodType.methodType(methodClass, String.class, Class[].class));
        Object method;
        try {
            method = getMethod.invoke(object.getClass(), name, new Class<?>[0]);
        } catch (NoSuchMethodException e) {
            return null;
        }
        MethodHandle invoke = MethodHandles.lookup().findVirtual(methodClass, "invoke",
                MethodType.methodType(Object.class, Object.class, Object[].class));
        return invoke.invoke(method, object, new Object[0]);
    }

    /** Shows the filters in the selected mission's briefing after they changed without loading it again. */
    static void updateBriefing() {
        String prefix = "- " + SCVE_Utils.getString("filterBriefingS"); // the game adds the dash
        LabelAPI briefing = findLabel(getMissionDetail(), prefix);
        if (briefing != null) {
            briefing.setText("- " + SCVE_FilterUtils.getFilterBriefing());
        }
    }

    private static LabelAPI findLabel(UIComponentAPI component, String prefix) {
        if (component instanceof LabelAPI) {
            String text = ((LabelAPI) component).getText();
            return text != null && text.startsWith(prefix) ? (LabelAPI) component : null;
        }
        if (component instanceof UIPanelAPI) {
            for (UIComponentAPI child : ((UIPanelAPI) component).getChildrenCopy2()) {
                LabelAPI label = findLabel(child, prefix);
                if (label != null) {
                    return label;
                }
            }
        }
        return null;
    }
}
