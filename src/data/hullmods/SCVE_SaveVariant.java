package data.hullmods;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import data.scripts.SCVE_ButtonPlugin;
import data.scripts.SCVE_SavedVariants;
import org.apache.log4j.Logger;
import org.lwjgl.input.Keyboard;

import java.awt.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class SCVE_SaveVariant extends BaseHullMod {

    private static final Logger log = Global.getLogger(SCVE_SaveVariant.class);

    @Override
    public void applyEffectsAfterShipCreation(ShipAPI ship, String id) {
        ShipVariantAPI shipVariant = ship.getVariant();
        shipVariant.removeMod(spec.getId());
        shipVariant.removePermaMod(spec.getId());
        SCVE_SavedVariants.saveAndReport(shipVariant, isSavedAsGoalVariant(shipVariant));
    }

    private static boolean isSavedAsGoalVariant(ShipVariantAPI variant) {
        return variant.isGoalVariant() || Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT);
    }

    // with MagicLib, the save button replaces it
    @Override
    public boolean showInRefitScreenModPickerFor(ShipAPI ship) {
        return !SCVE_ButtonPlugin.isAvailable();
    }

    @Override
    public String getUnapplicableReason(ShipAPI ship) {
        return null;
    }

    @Override
    public boolean isApplicableToShip(ShipAPI ship) {
        return true;
    }

    @Override
    public void addPostDescriptionSection(TooltipMakerAPI tooltip, ShipAPI.HullSize hullSize, ShipAPI ship, float width, boolean isForModSpec) {
        ShipVariantAPI shipVariant = ship.getVariant();
        List<String> fileNames;
        try {
            fileNames = new ArrayList<>(SCVE_SavedVariants.createVariantFiles(shipVariant, isSavedAsGoalVariant(shipVariant)).keySet());
        } catch (IOException | RuntimeException e) {
            log.error("Could not list the files for " + shipVariant.getDisplayName(), e);
            return;
        }
        String variantFileName = fileNames.get(0) + ".variant";
        float pad = 10f;

        tooltip.setBulletedListMode("");
        tooltip.addSectionHeading("Variants Created", Alignment.MID, pad);
        tooltip.addPara("Will add the following variants files to %s:", pad, Misc.getHighlightColor(), "../Starsector/saves/common/SCVE/");
        tooltip.addPara(variantFileName, Misc.getDesignTypeColor(ship.getHullSpec().getManufacturer()), pad);
        boolean isModule = false; // the first file is the ship itself
        for (String fileName : fileNames) {
            if (isModule) {
                tooltip.addPara(fileName + ".variant",
                        Misc.interpolateColor(Misc.getDesignTypeColor(ship.getHullSpec().getManufacturer())
                                , Misc.getGrayColor(), 0.5f)
                        , pad / 2f);
            }
            isModule = true;
        }

        tooltip.addSectionHeading("How To Add To Autofit Menu", Alignment.MID, pad);
        tooltip.setBulletedListMode("- ");
        tooltip.addPara("Hold %s while adding this hullmod, to save a goal variant", pad, Misc.getHighlightColor(), "Shift");
        tooltip.addPara("Go to %s", pad / 2f, Misc.getHighlightColor(), "../Starsector/saves/common/SCVE/");
        tooltip.addPara("Rename %s.%s to %s (remove %s)", pad / 2f
                , new Color[]{Misc.getHighlightColor()
                        , Misc.getNegativeHighlightColor()
                        , Misc.getHighlightColor()
                        , Misc.getNegativeHighlightColor()}
                , variantFileName, "data", variantFileName, ".data");
        tooltip.addPara("Move %s to a %s folder", pad / 2f, Misc.getHighlightColor()
                , variantFileName, "../data/variants/");
        tooltip.addPara("Reload the game!",pad/2f);
    }

}