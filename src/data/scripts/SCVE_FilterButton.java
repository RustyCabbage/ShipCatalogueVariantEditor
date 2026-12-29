package data.scripts;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.BaseCustomUIPanelPlugin;
import com.fs.starfarer.api.ui.CustomPanelAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.ui.UIPanelAPI;
import org.magiclib.ReflectionUtils;

import static data.scripts.SCVE_Utils.getString;

/**
 * The button on the mission screen that opens the filters.
 * Uses MagicLib. Don't touch it without checking SCVE_ButtonPlugin.isAvailable() first.
 */
class SCVE_FilterButton extends BaseCustomUIPanelPlugin {

    private static final float WIDTH = 150f, HEIGHT = 25f, X = 17f, Y = 10f; // right of the mission's title

    private static CustomPanelAPI current = null;
    private static UIPanelAPI currentParent = null;

    static void update() {
        UIPanelAPI missionDetail = SCVE_FilterResetPlugin.isOwnMissionSelected() ? SCVE_FilterResetPlugin.getMissionDetail() : null;
        if (current != null && missionDetail == currentParent && missionDetail.getChildrenCopy2().contains(current)) {
            return;
        }
        if (current != null) {
            currentParent.removeComponent(current);
            current = null;
            currentParent = null;
        }
        if (missionDetail == null) {
            return;
        }
        CustomPanelAPI panel = Global.getSettings().createCustom(WIDTH, HEIGHT, new SCVE_FilterButton());
        TooltipMakerAPI element = panel.createUIElement(WIDTH, HEIGHT, false);
        element.addButton(getString("filterButton"), "open", WIDTH, HEIGHT, 0f);
        panel.addUIElement(element).inTL(-5f, 0f);
        missionDetail.addComponent(panel).inTR(X, Y);
        current = panel;
        currentParent = missionDetail;
    }

    @Override
    public void buttonPressed(Object buttonId) {
        SCVE_FilterWindow.show(SCVE_FilterUtils.isShipFilterUsed(), SCVE_FilterButton::reloadMission);
    }

    // the same as clicking on the mission again
    private static void reloadMission() {
        UIPanelAPI missionDetail = SCVE_FilterResetPlugin.getMissionDetail();
        if (missionDetail != null) {
            Object preview = ReflectionUtils.invoke(missionDetail, "getPreview");
            SCVE_FilterUtils.setKeysIgnored(true);
            try {
                ReflectionUtils.invoke(missionDetail, "setMission", ReflectionUtils.invoke(preview, "getSpec"));
            } finally {
                SCVE_FilterUtils.setKeysIgnored(false);
            }
        }
    }
}
