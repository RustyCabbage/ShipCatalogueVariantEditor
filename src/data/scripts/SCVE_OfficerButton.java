package data.scripts;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.BaseCustomUIPanelPlugin;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.ui.ButtonAPI;
import com.fs.starfarer.api.ui.CustomPanelAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.ui.UIPanelAPI;
import com.fs.starfarer.api.util.Misc;
import org.magiclib.ReflectionUtils;
import org.magiclib.util.reflection.UIFinder;
import org.magiclib.util.reflection.boxed.BoxedRefitTab;

import static data.scripts.SCVE_Utils.getString;

/**
 * The officer portrait and button on the mission refit screen, in the spot where the campaign shows the captain. Next to
 * it is a button to save the ship, which replaces the {Save Variant} hullmod.
 * The only class that uses MagicLib. Don't touch it without checking SCVE_OfficerPlugin.isAvailable() first.
 */
class SCVE_OfficerButton extends BaseCustomUIPanelPlugin {

    // same place and size as the captain's portrait in the campaign
    private static final float X = 4f, Y = 56f, OFFICER_WIDTH = 245f, SAVE_WIDTH = 110f, PORTRAIT_SIZE = 99f, BUTTON_HEIGHT = 25f;

    private enum Action {OFFICER, SAVE, GOAL_VARIANT}

    private static boolean saveAsGoalVariant = false; // until the game is closed

    private static CustomPanelAPI current = null;
    private static UIPanelAPI currentParent = null;
    private static FleetMemberAPI currentMember = null;
    private static PersonAPI currentCaptain = null;

    static boolean isSupported() {
        return BoxedRefitTab.class.getName() != null && UIFinder.class.getName() != null && ReflectionUtils.class.getName() != null;
    }

    static void update() {
        UIPanelAPI refitTab = UIFinder.getRefitTab();
        BoxedRefitTab refit = (refitTab == null) ? null : BoxedRefitTab.get(refitTab);
        FleetMemberAPI member = (refit == null) ? null : refit.getCurrentMember();
        if (member == null
                || member.isFighterWing()
                || ReflectionUtils.invoke(refitTab, "getParentData") != null // a module; the officer belongs to the main ship
                || isStockVariantEditor(refitTab)) {
            remove();
            return;
        }
        // the refit screen clears this panel whenever another ship is picked
        UIPanelAPI parent = (UIPanelAPI) ReflectionUtils.invoke(refit.getRefitPanel(), "getOfficerAndCRDisplay");
        if (parent == null) {
            remove();
            return;
        }
        if (current != null
                && parent == currentParent
                && member == currentMember
                && member.getCaptain() == currentCaptain
                && parent.getChildrenCopy2().contains(current)) {
            return;
        }
        remove();
        add(parent, member);
    }

    // the dev mode variant editor has its own personality picker in the same place
    private static boolean isStockVariantEditor(UIPanelAPI refitTab) {
        Object plugin = ReflectionUtils.invoke(refitTab, "getPlugin");
        return plugin != null && Boolean.TRUE.equals(ReflectionUtils.invoke(plugin, "isStockVariantEditor"));
    }

    static void remove() {
        if (current != null && currentParent != null) {
            currentParent.removeComponent(current);
        }
        current = null;
        currentParent = null;
        currentMember = null;
        currentCaptain = null;
    }

    private static void add(UIPanelAPI parent, FleetMemberAPI member) {
        PersonAPI captain = member.getCaptain();
        boolean hasOfficer = SCVE_OfficerWindow.hasOfficer(member);

        CustomPanelAPI panel = Global.getSettings().createCustom(OFFICER_WIDTH + SAVE_WIDTH, PORTRAIT_SIZE, new SCVE_OfficerButton());

        String portrait = hasOfficer ? captain.getPortraitSprite() : Global.getSettings().getSpriteName("misc", "default_portrait");
        TooltipMakerAPI image = panel.createUIElement(PORTRAIT_SIZE, PORTRAIT_SIZE, false);
        image.addImage(portrait, PORTRAIT_SIZE, PORTRAIT_SIZE, 0f);
        panel.addUIElement(image).inTL(0f, 0f);

        float textWidth = OFFICER_WIDTH - PORTRAIT_SIZE - 10f;
        TooltipMakerAPI text = panel.createUIElement(textWidth, PORTRAIT_SIZE, false);
        if (hasOfficer) {
            text.addPara(captain.getNameString(), Misc.getBasePlayerColor(), 0f);
            text.addPara(String.format(getString("officerSummary"), captain.getStats().getLevel(), captain.getPersonalityAPI().getDisplayName()), 3f);
        } else {
            text.addPara(getString("officerNone"), Misc.getGrayColor(), 0f);
        }
        text.addButton(getString(hasOfficer ? "officerEdit" : "officerAdd"), Action.OFFICER, textWidth - 10f, BUTTON_HEIGHT, 10f);
        panel.addUIElement(text).inTL(PORTRAIT_SIZE + 5f, 0f);

        TooltipMakerAPI save = panel.createUIElement(SAVE_WIDTH, PORTRAIT_SIZE, false);
        save.addButton(getString("saveButton"), Action.SAVE, SAVE_WIDTH - 5f, BUTTON_HEIGHT, 0f);
        ButtonAPI goalVariant = save.addAreaCheckbox(getString("saveGoalVariant"), Action.GOAL_VARIANT,
                                                     Misc.getBasePlayerColor(), Misc.getDarkPlayerColor(), Misc.getBrightPlayerColor(),
                                                     SAVE_WIDTH - 5f, BUTTON_HEIGHT, 5f);
        goalVariant.setChecked(saveAsGoalVariant);
        panel.addUIElement(save).inTL(OFFICER_WIDTH, 0f);

        parent.addComponent(panel).inTL(X, Y);
        current = panel;
        currentParent = parent;
        currentMember = member;
        currentCaptain = captain;
    }

    @Override
    public void buttonPressed(Object buttonId) {
        if (buttonId == Action.GOAL_VARIANT) { // the checkbox toggles itself
            saveAsGoalVariant = !saveAsGoalVariant;
            return;
        }
        final FleetMemberAPI member = currentMember;
        if (member == null) {
            return;
        }
        if (buttonId == Action.SAVE) {
            BoxedRefitTab refit = BoxedRefitTab.get();
            if (refit != null && refit.getCurrentVariant() != null) {
                SCVE_SavedVariants.saveAndReport(refit.getCurrentVariant(), saveAsGoalVariant);
            }
            return;
        }
        SCVE_OfficerWindow.show(member, new SCVE_OfficerWindow.Listener() {
            @Override
            public void officerChanged(PersonAPI officer) {
                setOfficer(member, officer);
            }
        });
    }

    // only changes the fleet member's captain: nothing is written to the variant
    private static void setOfficer(FleetMemberAPI member, PersonAPI officer) {
        member.setCaptain(officer);
        member.updateStats();

        BoxedRefitTab refit = BoxedRefitTab.get();
        if (refit == null || refit.getCurrentMember() != member) {
            return;
        }
        // redraws the ship and its stats with the new officer. This marks the variant as edited, so put that back after
        boolean edited = Boolean.TRUE.equals(ReflectionUtils.invoke(refit.getRefitPanel(), "isEditedSinceSave"));
        refit.syncWithCurrentVariant();
        refit.setEditedSinceSave(edited);
    }
}
