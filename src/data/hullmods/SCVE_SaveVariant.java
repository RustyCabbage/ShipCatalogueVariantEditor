package data.hullmods;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.impl.campaign.ids.Sounds;
import com.fs.starfarer.api.loading.WeaponGroupSpec;
import com.fs.starfarer.api.loading.WeaponGroupType;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import org.apache.log4j.Logger;

import java.awt.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static data.scripts.SCVE_ModPlugin.CAMPAIGN_MOD_PREFIX;
import static data.scripts.SCVE_ModPlugin.MOD_PREFIX;

public class SCVE_SaveVariant extends BaseHullMod {

    public static Logger log = Global.getLogger(SCVE_SaveVariant.class);
    private static final int MAX_WEAPON_GROUPS = 7;
    String newLine = System.getProperty("line.separator");
    String tab = "    ";

    public enum ArrayType {
        hullMods,
        permaMods,
        sMods,
        sModdedBuiltIns,
        suppressedMods,
        wings,
    }

    @Override
    public void applyEffectsAfterShipCreation(ShipAPI ship, String id) {
        ShipVariantAPI shipVariant = ship.getVariant();
        shipVariant.removeMod(spec.getId());
        shipVariant.removePermaMod(spec.getId());

        for (Map.Entry<String, String> file : createVariantFiles(shipVariant).entrySet()) {
            writeVariantFile(file.getKey(), file.getValue());
        }
        Global.getSoundPlayer().playUISound(Sounds.STORY_POINT_SPEND, 1.0f, 1.0f);
    }

    public String createVariantFileName(ShipAPI ship, boolean withExtension) {
        return createVariantFileName(ship.getHullSpec().getHullId(), ship.getVariant().getDisplayName(), withExtension);
    }

    public String createVariantFileName(String hullId, String variantDisplayName, boolean withExtension) {
        String fileName = String.format("%s_%s", hullId, variantDisplayName.replace(" ", "_").replaceAll("[\\\\/:*?\"<>|]", ""));
        if (withExtension) fileName += ".variant";
        return fileName;
    }

    /**
     * The contents of all files needed for the variant: itself first, then its modules, the modules of those and so on.
     * @return file name without extension -> file contents
     */
    public LinkedHashMap<String, String> createVariantFiles(ShipVariantAPI variant) {
        // modules are given the parent ship's name
        String displayName = variant.getDisplayName();
        String fileName = createVariantFileName(variant.getHullSpec().getHullId(), displayName, false);
        LinkedHashMap<String, String> files = new LinkedHashMap<>();
        files.put(fileName, null); // keeps the name and the first place for the ship
        files.put(fileName, constructVariantData(variant, fileName, displayName, addModuleFiles(variant, displayName, files)));
        return files;
    }

    // returns slot id -> file name. modules only share a file if they're the same
    private LinkedHashMap<String, String> addModuleFiles(ShipVariantAPI parentVariant, String displayName, Map<String, String> files) {
        LinkedHashMap<String, String> moduleFileNames = new LinkedHashMap<>();
        for (String slotId : parentVariant.getModuleSlots()) {
            ShipVariantAPI moduleVariant = parentVariant.getModuleVariant(slotId);
            if (moduleVariant == null) continue;
            LinkedHashMap<String, String> childFileNames = addModuleFiles(moduleVariant, displayName, files);

            String hullId = moduleVariant.getHullSpec().getHullId();
            String fileName = createVariantFileName(hullId, displayName, false);
            String data = constructVariantData(moduleVariant, fileName, displayName, childFileNames);
            for (int i = 1; files.containsKey(fileName) && !data.equals(files.get(fileName)); i++) {
                fileName = createVariantFileName(hullId, displayName + " " + slotId + (i == 1 ? "" : " " + i), false);
                data = constructVariantData(moduleVariant, fileName, displayName, childFileNames);
            }
            files.put(fileName, data);
            moduleFileNames.put(slotId, fileName);
        }
        return moduleFileNames;
    }

    private void writeVariantFile(String variantFileName, String data) {
        try {
            log.info(data);
            Global.getSettings().writeTextFileToCommon(String.format("SCVE/%s.variant",
                                                                     variantFileName), data);
            log.info("Saved to " + String.format("SCVE/%s.variant", variantFileName));
        } catch (IOException e) {
            log.error("Could not save " + variantFileName, e);
        }
    }

    public String constructVariantData(ShipVariantAPI variant, String variantFileName, String variantDisplayName, Map<String, String> moduleFileNames) {
        ArrayList<String>[] sortedModLists = sortModLists(variant);
        ArrayList<String> nonBuiltInWings = new ArrayList<>(variant.getNonBuiltInWings()); // unsorted
        String data = "{" + newLine
                + String.format("%s\"displayName\": \"%s\",", tab, variantDisplayName) + newLine
                + String.format("%s\"fluxCapacitors\": %s,", tab, variant.getNumFluxCapacitors()) + newLine
                + String.format("%s\"fluxVents\": %s,", tab, variant.getNumFluxVents()) + newLine
                + String.format("%s\"goalVariant\": %s,", tab, variant.isGoalVariant()) + newLine
                + String.format("%s\"hullId\": \"%s\",", tab, variant.getHullSpec().getHullId()) + newLine
                + createArrayString(sortedModLists[0], ArrayType.hullMods) + newLine
                + createArrayString(sortedModLists[1], ArrayType.permaMods) + newLine
                + createArrayString(sortedModLists[2], ArrayType.sMods) + newLine
                + createArrayString(new ArrayList<>(variant.getSModdedBuiltIns()), ArrayType.sModdedBuiltIns) + newLine
                + createArrayString(sortedModLists[3], ArrayType.suppressedMods) + newLine
                + String.format("%s\"variantId\": \"%s\",", tab, variantFileName) + newLine
                + createWeaponGroupString(variant) + newLine
                + createArrayString(nonBuiltInWings, ArrayType.wings) + newLine
                + createModulesString(moduleFileNames) + newLine
                + "}";
        return data;
    }

    public ArrayList<String>[] sortModLists(ShipVariantAPI variant) {
        ArrayList<String>[] sortedLists = new ArrayList[4];
        sortedLists[0] = new ArrayList<>(variant.getNonBuiltInHullmods());
        sortedLists[1] = new ArrayList<>(variant.getPermaMods());
        sortedLists[2] = new ArrayList<>(variant.getSMods());
        sortedLists[3] = new ArrayList<>(variant.getSuppressedMods());

        for (ArrayList<String> list : sortedLists) {
            // this mod's own hullmods (e.g. Officer Details) aren't part of the build
            list.removeIf(id -> id.startsWith(MOD_PREFIX + "_") || id.startsWith(CAMPAIGN_MOD_PREFIX + "_"));
            Collections.sort(list);
        }
        return sortedLists;
    }

    public String createArrayString(ArrayList<String> array, ArrayType type) {
        String firstLine = String.format("%s\"%s\": [", tab, type.toString());
        String lastLine = (array.isEmpty()) ? "]," : tab + "],";
        if (array.isEmpty()) {
            return firstLine + lastLine;
        }
        String itemsString = newLine;
        for (String item : array) {
            itemsString += String.format("%s%s\"%s\",", tab, tab, item) + newLine;
        }
        return firstLine + itemsString + lastLine;
    }

    // .variant files only store weapons as part of a group, so any weapons without one are put in an extra group
    private List<WeaponGroupSpec> getAllWeaponGroups(ShipVariantAPI variant) {
        List<WeaponGroupSpec> weaponGroups = new ArrayList<>();
        List<String> ungroupedSlots = new ArrayList<>(variant.getNonBuiltInWeaponSlots());
        ungroupedSlots.removeIf(slotId -> variant.getWeaponId(slotId) == null);
        for (WeaponGroupSpec weaponGroup : variant.getWeaponGroups()) {
            ungroupedSlots.removeAll(weaponGroup.getSlots());
            WeaponGroupSpec filledSlots = weaponGroup.clone();
            // the game can't load a variant with an empty slot in a group, but some of its own variants have them
            filledSlots.getSlots().removeIf(slotId -> variant.getWeaponId(slotId) == null);
            if (!filledSlots.getSlots().isEmpty()) {
                weaponGroups.add(filledSlots);
            }
        }
        if (ungroupedSlots.isEmpty()) {
            return weaponGroups;
        }
        Collections.sort(ungroupedSlots);
        WeaponGroupSpec target;
        if (weaponGroups.size() < MAX_WEAPON_GROUPS) {
            target = new WeaponGroupSpec(WeaponGroupType.LINKED);
            weaponGroups.add(target);
        } else {
            target = weaponGroups.get(weaponGroups.size() - 1);
        }
        for (String slotId : ungroupedSlots) {
            target.addSlot(slotId);
        }
        return weaponGroups;
    }

    public String createWeaponGroupString(ShipVariantAPI variant) {
        List<WeaponGroupSpec> weaponGroupSpecList = getAllWeaponGroups(variant);
        String firstLine = tab + "\"weaponGroups\": [";
        String lastLine = (weaponGroupSpecList.isEmpty()) ? "]," : tab + "],";
        if (weaponGroupSpecList.isEmpty()) {
            return firstLine + lastLine;
        }
        String weaponGroupsString = newLine;
        for (WeaponGroupSpec weaponGroup : weaponGroupSpecList) {
            String weaponGroupFirstLine = tab + tab + "{" + newLine;
            String weaponGroupAutofire = String.format("%s%s%s\"autofire\": %s,", tab, tab, tab, weaponGroup.isAutofireOnByDefault()) + newLine;
            String weaponGroupMode = String.format("%s%s%s\"mode\": \"%s\",", tab, tab, tab, weaponGroup.getType().toString()) + newLine;
            String weaponsFirstLine = tab + tab + tab + "\"weapons\": {" + newLine;
            String weaponsString = "";
            for (String slotId : weaponGroup.getSlots()) {
                weaponsString += String.format("%s%s%s%s\"%s\": \"%s\",", tab, tab, tab, tab, slotId, variant.getWeaponId(slotId)) + newLine;
            }
            String weaponsLastLine = tab + tab + tab + "}" + newLine;
            String weaponGroupLastLine = tab + tab + "}," + newLine;
            weaponGroupsString += weaponGroupFirstLine + weaponGroupAutofire + weaponGroupMode + weaponsFirstLine + weaponsString + weaponsLastLine + weaponGroupLastLine;
        }
        return firstLine + weaponGroupsString + lastLine;
    }

    public String createModulesString(Map<String, String> moduleFileNames) {
        String firstLine = tab + "\"modules\": [";
        if (moduleFileNames.isEmpty()) {
            return firstLine + "],";
        }
        String modulesString = newLine;
        for (Map.Entry<String, String> module : moduleFileNames.entrySet()) {
            modulesString += String.format("%s%s{\"%s\": \"%s\"},", tab, tab, module.getKey(), module.getValue()) + newLine;
        }
        return firstLine + modulesString + tab + "],";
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
        String variantFileName = createVariantFileName(ship, true);
        float pad = 10f;

        tooltip.setBulletedListMode("");
        tooltip.addSectionHeading("Variants Created", Alignment.MID, pad);
        tooltip.addPara("Will add the following variants files to %s:", pad, Misc.getHighlightColor(), "../Starsector/saves/common/SCVE/");
        tooltip.addPara(variantFileName, Misc.getDesignTypeColor(ship.getHullSpec().getManufacturer()), pad);
        boolean isModule = false; // the first file is the ship itself
        for (String fileName : createVariantFiles(shipVariant).keySet()) {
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
        tooltip.addPara("Go to %s", pad, Misc.getHighlightColor(), "../Starsector/saves/common/SCVE/");
        tooltip.addPara("Rename %s.%s to %s (remove %s)", pad / 2f
                , new Color[]{Misc.getHighlightColor()
                        , Misc.getNegativeHighlightColor()
                        , Misc.getHighlightColor()
                        , Misc.getNegativeHighlightColor()}
                , variantFileName, "data", variantFileName, ".data");
        tooltip.addPara("Use a text editor to edit the file and set", pad / 2f);
        tooltip.addPara("%s %s", 0f
                , new Color[]{Misc.getTextColor(), Misc.getPositiveHighlightColor()}
                , tab, "\"goalVariant\": true,");
        tooltip.addPara("Move %s to a %s folder", pad / 2f, Misc.getHighlightColor()
                , variantFileName, "../data/variants/");
        tooltip.addPara("Reload the game!",pad/2f);
    }

}