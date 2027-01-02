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
 * The buttons on the refit screen to save the ship, which replace the {Save Variant} hullmod. They're in the same place in
 * missions and the campaign. In missions they can come with an officer portrait and button above them, in the spot where
 * the campaign shows the captain, and in this mod's missions with a button for the filters next to them.
 * Uses MagicLib. Don't touch it without checking SCVE_ButtonPlugin.isAvailable() first.
 */
class SCVE_RefitButtons extends BaseCustomUIPanelPlugin {

    // same place and size as the captain's portrait in the campaign
    private static final float X = 4f, Y = 56f, OFFICER_WIDTH = 245f, SAVE_WIDTH = 110f, PORTRAIT_SIZE = 99f, BUTTON_HEIGHT = 25f, SAVE_Y = Y + PORTRAIT_SIZE + 5f;

    private enum Action {OFFICER, SAVE, GOAL_VARIANT, FILTERS}

    private static boolean saveAsGoalVariant = false; // until the game is closed

    private static CustomPanelAPI current = null;
    private static UIPanelAPI currentParent = null;
    private static FleetMemberAPI currentMember = null;
    private static PersonAPI currentCaptain = null;
    private static boolean currentWithOfficer = false, currentWithFilters = false;
    private static FleetMemberAPI filteredMember = null; // the last ship that the filters were adjusted to

    static boolean isSupported() {
        return BoxedRefitTab.class.getName() != null && UIFinder.class.getName() != null && ReflectionUtils.class.getName() != null;
    }

    static void update(boolean withOfficer, boolean withFilters) {
        UIPanelAPI refitTab = UIFinder.getRefitTab();
        BoxedRefitTab refit = (refitTab == null) ? null : BoxedRefitTab.get(refitTab);
        FleetMemberAPI member = (refit == null) ? null : refit.getCurrentMember();
        if (member == null) {
            filteredMember = null; // the filters can be turned off and on again before the same ship is opened again
        }
        if (member == null
                || member.isFighterWing()
                || ReflectionUtils.invoke(refitTab, "getParentData") != null // a module; the main ship is saved with all of them
                || isStockVariantEditor(refitTab)) {
            remove();
            return;
        }
        if (!withFilters) {
            filteredMember = null;
        } else if (member != filteredMember && !SCVE_FilterResetPlugin.isPausedForCodex() && refit.getCurrentVariant() != null) {
            filteredMember = member;
            if (SCVE_FilterUtils.updateLoadoutInRefit(refit.getCurrentVariant())) {
                redraw(refit);
            }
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
                && withOfficer == currentWithOfficer
                && withFilters == currentWithFilters
                && member.getCaptain() == currentCaptain
                && parent.getChildrenCopy2().contains(current)) {
            return;
        }
        remove();
        add(parent, member, withOfficer, withFilters);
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

    private static void add(UIPanelAPI parent, FleetMemberAPI member, boolean withOfficer, boolean withFilters) {
        float buttonsWidth = (withFilters ? 3f : 2f) * SAVE_WIDTH;
        CustomPanelAPI panel = Global.getSettings().createCustom(withOfficer ? Math.max(OFFICER_WIDTH, buttonsWidth) : buttonsWidth,
                                                                 withOfficer ? SAVE_Y - Y + BUTTON_HEIGHT : BUTTON_HEIGHT,
                                                                 new SCVE_RefitButtons());
        if (withOfficer) {
            addOfficer(panel, member);
        }
        addSaveButtons(panel, withOfficer ? SAVE_Y - Y : 0f);
        if (withFilters) {
            TooltipMakerAPI filters = panel.createUIElement(SAVE_WIDTH, BUTTON_HEIGHT, false);
            filters.addButton(getString("filterButton"), Action.FILTERS, SAVE_WIDTH - 5f, BUTTON_HEIGHT, 0f);
            panel.addUIElement(filters).inTL(2f * SAVE_WIDTH - 5f, withOfficer ? SAVE_Y - Y : 0f);
        }

        parent.addComponent(panel).inTL(X, withOfficer ? Y : SAVE_Y);
        current = panel;
        currentParent = parent;
        currentMember = member;
        currentCaptain = member.getCaptain();
        currentWithOfficer = withOfficer;
        currentWithFilters = withFilters;
    }

    private static void addSaveButtons(CustomPanelAPI panel, float y) {
        TooltipMakerAPI save = panel.createUIElement(SAVE_WIDTH, BUTTON_HEIGHT, false);
        save.addButton(getString("saveButton"), Action.SAVE, SAVE_WIDTH - 5f, BUTTON_HEIGHT, 0f);
        panel.addUIElement(save).inTL(-5f, y); // elements put their contents 5 to the right

        TooltipMakerAPI toggle = panel.createUIElement(SAVE_WIDTH, BUTTON_HEIGHT, false);
        ButtonAPI goalVariant = toggle.addAreaCheckbox(getString("saveGoalVariant"), Action.GOAL_VARIANT,
                                                       Misc.getBasePlayerColor(), Misc.getDarkPlayerColor(), Misc.getBrightPlayerColor(),
                                                       SAVE_WIDTH - 5f, BUTTON_HEIGHT, 0f);
        goalVariant.setChecked(saveAsGoalVariant);
        panel.addUIElement(toggle).inTL(SAVE_WIDTH - 5f, y);
    }

    private static void addOfficer(CustomPanelAPI panel, FleetMemberAPI member) {
        PersonAPI captain = member.getCaptain();
        boolean hasOfficer = SCVE_OfficerWindow.hasOfficer(member);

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
        if (buttonId == Action.FILTERS) {
            SCVE_FilterWindow.showInRefit(SCVE_RefitButtons::applyFilters);
            return;
        }
        SCVE_OfficerWindow.show(member, new SCVE_OfficerWindow.Listener() {
            @Override
            public void officerChanged(PersonAPI officer) {
                setOfficer(member, officer);
            }
        });
    }

    // the lists of weapons, wings and hullmods are made when they're opened, so they need no update
    private static void applyFilters() {
        BoxedRefitTab refit = BoxedRefitTab.get();
        if (refit == null || refit.getCurrentVariant() == null) {
            return;
        }
        SCVE_FilterUtils.applyInRefit(refit.getCurrentVariant());
        redraw(refit);
        SCVE_FilterResetPlugin.updateBriefing();
    }

    // only changes the fleet member's captain: nothing is written to the variant
    private static void setOfficer(FleetMemberAPI member, PersonAPI officer) {
        member.setCaptain(officer);
        member.updateStats();

        BoxedRefitTab refit = BoxedRefitTab.get();
        if (refit == null || refit.getCurrentMember() != member) {
            return;
        }
        redraw(refit);
    }

    // redraws the ship and its stats. This marks the variant as edited, so put that back after
    private static void redraw(BoxedRefitTab refit) {
        boolean edited = Boolean.TRUE.equals(ReflectionUtils.invoke(refit.getRefitPanel(), "isEditedSinceSave"));
        refit.syncWithCurrentVariant();
        refit.setEditedSinceSave(edited);
    }
}
