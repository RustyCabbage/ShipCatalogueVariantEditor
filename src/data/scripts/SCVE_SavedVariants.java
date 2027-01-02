package data.scripts;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.ShipHullSpecAPI;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.impl.campaign.ids.Sounds;
import com.fs.starfarer.api.loading.VariantSource;
import com.fs.starfarer.api.loading.WeaponGroupSpec;
import com.fs.starfarer.api.loading.WeaponGroupType;
import com.fs.starfarer.api.util.Misc;
import org.apache.log4j.Logger;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static data.scripts.SCVE_ModPlugin.CAMPAIGN_MOD_PREFIX;
import static data.scripts.SCVE_ModPlugin.MOD_PREFIX;
import static data.scripts.SCVE_ModPlugin.allModules;
import static data.scripts.SCVE_Utils.getString;

/** Writes ships to .variant files in saves/common/SCVE and reads them back. */
public class SCVE_SavedVariants {

    private static final Logger log = Global.getLogger(SCVE_SavedVariants.class);
    private static final String FOLDER = MOD_PREFIX + "/";
    // mods can't look into folders, so this file has the name of every saved ship, one per line. Modules aren't in it
    private static final String LIST_FILE = FOLDER + "saved_variants";
    private static final String LOADED_ID_PREFIX = MOD_PREFIX + "_saved_";
    private static final int MAX_WEAPON_GROUPS = 7;
    private static final Pattern WEAPONS = Pattern.compile("\"weapons\":\\{([^}]*)\\}"); // without whitespace
    private static final long REPEAT_MILLIS = 1000;
    private static final String newLine = System.getProperty("line.separator");
    private static final String tab = "    ";

    private enum ArrayType {
        hullMods,
        permaMods,
        sMods,
        sModdedBuiltIns,
        suppressedMods,
        wings,
    }

    private static long lastSaveTime = 0;

    // SAVING

    /** Saves the ship and tells the player how that went. Other saved variants are never overwritten. */
    public static void saveAndReport(ShipVariantAPI variant, boolean goalVariant) {
        try {
            LinkedHashMap<String, String> files = createVariantFiles(variant, goalVariant);
            String name = files.keySet().iterator().next();
            String status = getStatus(files);
            if (status.equals("saveAlready")) {
                // the refit screen can apply a hullmod several times in a row
                if (System.currentTimeMillis() - lastSaveTime > REPEAT_MILLIS) {
                    SCVE_Message.show(String.format(getString(status), name), Misc.getHighlightColor());
                }
                addToList(name);
                return;
            }
            for (Map.Entry<String, String> file : files.entrySet()) {
                Global.getSettings().writeTextFileToCommon(getPath(file.getKey()), file.getValue());
                log.info("Saved to " + getPath(file.getKey()));
            }
            addToList(name);
            lastSaveTime = System.currentTimeMillis();
            SCVE_Message.show(String.format(getString(status), name), Misc.getPositiveHighlightColor());
            Global.getSoundPlayer().playUISound(Sounds.STORY_POINT_SPEND, 1.0f, 1.0f);
        } catch (IOException | RuntimeException e) { // the game throws runtime exceptions for names or sizes it doesn't allow
            log.error("Could not save " + variant.getDisplayName(), e);
            SCVE_Message.show(String.format(getString("saveFailed"), variant.getDisplayName()), Misc.getNegativeHighlightColor());
        }
    }

    // the first file is the ship itself
    private static String getStatus(Map<String, String> files) throws IOException {
        boolean first = true, isNew = false, allThere = true;
        for (Map.Entry<String, String> file : files.entrySet()) {
            boolean exists = Global.getSettings().fileExistsInCommon(getPath(file.getKey()));
            if (first) {
                isNew = !exists;
                first = false;
            }
            allThere &= exists && simplify(read(file.getKey()), false).equals(simplify(file.getValue(), false));
        }
        return isNew ? "saveNew" : (allThere ? "saveAlready" : "saveUpdated");
    }

    private static String getPath(String fileName) {
        return FOLDER + fileName + ".variant"; // the game adds .data
    }

    private static String read(String fileName) throws IOException {
        return Global.getSettings().readTextFileFromCommon(getPath(fileName));
    }

    // for comparing files. The slots in a weapon group have no fixed order: the game doesn't keep it when it reads a file
    private static String simplify(String data, boolean ignoreGoalVariant) {
        Matcher weapons = WEAPONS.matcher(data.replaceAll("\\s", ""));
        StringBuffer sorted = new StringBuffer();
        while (weapons.find()) {
            String[] slots = weapons.group(1).split(",");
            Arrays.sort(slots);
            weapons.appendReplacement(sorted, Matcher.quoteReplacement("\"weapons\":{" + String.join(",", slots) + "}"));
        }
        String simplified = weapons.appendTail(sorted).toString();
        return ignoreGoalVariant ? simplified.replaceAll("\"goalVariant\":(true|false),", "") : simplified;
    }

    /**
     * The contents of all files needed for the variant: itself first, then its modules, the modules of those and so on.
     * If other variants already use the names, a number is added. A file that only differs in goalVariant is the same one.
     * @return file name without extension -> file contents
     */
    public static LinkedHashMap<String, String> createVariantFiles(ShipVariantAPI variant, boolean goalVariant) throws IOException {
        for (int number = 1; ; number++) {
            LinkedHashMap<String, String> files = createVariantFiles(variant, goalVariant, number);
            boolean free = true;
            for (Map.Entry<String, String> file : files.entrySet()) {
                if (Global.getSettings().fileExistsInCommon(getPath(file.getKey()))
                        && !simplify(read(file.getKey()), true).equals(simplify(file.getValue(), true))) {
                    free = false;
                    break;
                }
            }
            if (free) {
                return files;
            }
        }
    }

    private static LinkedHashMap<String, String> createVariantFiles(ShipVariantAPI variant, boolean goalVariant, int number) {
        // modules are given the parent ship's name
        String displayName = variant.getDisplayName();
        String nameForFiles = (number == 1) ? displayName : displayName + " " + number;
        String fileName = createVariantFileName(variant.getHullSpec().getHullId(), nameForFiles);
        LinkedHashMap<String, String> files = new LinkedHashMap<>();
        files.put(fileName, null); // keeps the name and the first place for the ship
        Map<String, String> moduleFileNames = addModuleFiles(variant, displayName, nameForFiles, files);
        files.put(fileName, constructVariantData(variant, goalVariant, fileName, displayName, moduleFileNames));
        return files;
    }

    private static String createVariantFileName(String hullId, String nameForFiles) {
        // the game doesn't allow ".." in file names
        return hullId + "_" + nameForFiles.replace(" ", "_").replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "").replaceAll("\\.{2,}", "");
    }

    // returns slot id -> file name. modules only share a file if they're the same
    private static LinkedHashMap<String, String> addModuleFiles(ShipVariantAPI parentVariant, String displayName, String nameForFiles, Map<String, String> files) {
        LinkedHashMap<String, String> moduleFileNames = new LinkedHashMap<>();
        for (String slotId : parentVariant.getModuleSlots()) {
            ShipVariantAPI moduleVariant = parentVariant.getModuleVariant(slotId);
            if (moduleVariant == null) continue;
            LinkedHashMap<String, String> childFileNames = addModuleFiles(moduleVariant, displayName, nameForFiles, files);

            String hullId = moduleVariant.getHullSpec().getHullId();
            boolean goalVariant = moduleVariant.isGoalVariant();
            String fileName = createVariantFileName(hullId, nameForFiles);
            String data = constructVariantData(moduleVariant, goalVariant, fileName, displayName, childFileNames);
            for (int i = 1; files.containsKey(fileName) && !data.equals(files.get(fileName)); i++) {
                fileName = createVariantFileName(hullId, nameForFiles + " " + slotId + (i == 1 ? "" : " " + i));
                data = constructVariantData(moduleVariant, goalVariant, fileName, displayName, childFileNames);
            }
            files.put(fileName, data);
            moduleFileNames.put(slotId, fileName);
        }
        return moduleFileNames;
    }

    private static String constructVariantData(ShipVariantAPI variant, boolean goalVariant, String variantFileName, String variantDisplayName, Map<String, String> moduleFileNames) {
        ArrayList<String>[] sortedModLists = sortModLists(variant);
        String data = "{" + newLine
                + String.format("%s\"displayName\": %s,", tab, JSONObject.quote(variantDisplayName)) + newLine
                + String.format("%s\"fluxCapacitors\": %s,", tab, variant.getNumFluxCapacitors()) + newLine
                + String.format("%s\"fluxVents\": %s,", tab, variant.getNumFluxVents()) + newLine
                + String.format("%s\"goalVariant\": %s,", tab, goalVariant) + newLine
                + String.format("%s\"hullId\": \"%s\",", tab, variant.getHullSpec().getHullId()) + newLine
                + createArrayString(sortedModLists[0], ArrayType.hullMods) + newLine
                + createArrayString(sortedModLists[1], ArrayType.permaMods) + newLine
                + createArrayString(sortedModLists[2], ArrayType.sMods) + newLine
                + createArrayString(new ArrayList<>(variant.getSModdedBuiltIns()), ArrayType.sModdedBuiltIns) + newLine
                + createArrayString(sortedModLists[3], ArrayType.suppressedMods) + newLine
                + String.format("%s\"variantId\": \"%s\",", tab, variantFileName) + newLine
                + createWeaponGroupString(variant) + newLine
                + createArrayString(getWings(variant), ArrayType.wings) + newLine
                + createModulesString(moduleFileNames) + newLine
                + "}";
        return data;
    }

    // without the built-in ones. Empty bays are "", or the wings after them would move to other bays
    private static ArrayList<String> getWings(ShipVariantAPI variant) {
        List<String> wings = variant.getWings();
        ArrayList<String> nonBuiltInWings = new ArrayList<>();
        for (int i = variant.getHullSpec().getBuiltInWings().size(); i < wings.size(); i++) {
            nonBuiltInWings.add(wings.get(i) == null ? "" : wings.get(i));
        }
        while (!nonBuiltInWings.isEmpty() && nonBuiltInWings.get(nonBuiltInWings.size() - 1).isEmpty()) {
            nonBuiltInWings.remove(nonBuiltInWings.size() - 1);
        }
        return nonBuiltInWings;
    }

    private static ArrayList<String>[] sortModLists(ShipVariantAPI variant) {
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

    private static String createArrayString(ArrayList<String> array, ArrayType type) {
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
    private static List<WeaponGroupSpec> getAllWeaponGroups(ShipVariantAPI variant) {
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

    private static String createWeaponGroupString(ShipVariantAPI variant) {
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

    private static String createModulesString(Map<String, String> moduleFileNames) {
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

    // LIST

    /** The file names of all saved ships, oldest first. Files that were deleted are left out. */
    public static List<String> getSavedNames() {
        List<String> names = new ArrayList<>();
        Set<String> listed;
        try {
            listed = readList();
        } catch (IOException | RuntimeException e) {
            log.error("Could not read the list of saved variants", e);
            return names;
        }
        for (String name : listed) {
            if (Global.getSettings().fileExistsInCommon(getPath(name))) {
                names.add(name);
            }
        }
        return names;
    }

    // doesn't return an empty list if it can't be read, or the next ship that is saved would replace the whole list
    private static Set<String> readList() throws IOException {
        if (Global.getSettings().fileExistsInCommon(LIST_FILE)) {
            Set<String> names = new LinkedHashSet<>();
            for (String line : Global.getSettings().readTextFileFromCommon(LIST_FILE).split("[\\r\\n]+")) {
                if (!line.trim().isEmpty()) {
                    names.add(line.trim());
                }
            }
            return names;
        }
        Set<String> names = new LinkedHashSet<>();
        try {
            names = findOlderFiles();
        } catch (RuntimeException e) {
            log.error("Could not look for older saved variants", e);
            return names; // without writing the list, so that it tries again next time
        }
        writeList(names);
        return names;
    }

    private static void writeList(Collection<String> names) throws IOException {
        StringBuilder text = new StringBuilder();
        for (String name : names) {
            text.append(name).append(newLine);
        }
        Global.getSettings().writeTextFileToCommon(LIST_FILE, text.toString());
    }

    private static void addToList(String name) {
        try {
            Set<String> names = readList();
            if (names.add(name)) {
                writeList(names);
            }
        } catch (IOException | RuntimeException e) {
            log.error("Could not add " + name + " to the list of saved variants", e);
        }
    }

    // ships saved before there was a list. This tries the variant names that the game knows for each hull
    private static Set<String> findOlderFiles() {
        Set<String> displayNames = new LinkedHashSet<>(Arrays.asList("Custom", "Standard"));
        Map<String, Set<String>> hullToDisplayNames = new LinkedHashMap<>();
        for (String variantId : Global.getSettings().getAllVariantIds()) {
            ShipVariantAPI variant = Global.getSettings().getVariant(variantId);
            if (variant == null || variant.getHullSpec() == null || variant.getDisplayName() == null) continue;
            String hullId = variant.getHullSpec().getHullId();
            if (!hullToDisplayNames.containsKey(hullId)) {
                hullToDisplayNames.put(hullId, new LinkedHashSet<>(displayNames));
            }
            hullToDisplayNames.get(hullId).add(variant.getDisplayName());
        }
        Set<String> names = new LinkedHashSet<>();
        for (Map.Entry<String, Set<String>> entry : hullToDisplayNames.entrySet()) {
            if (allModules.contains(entry.getKey()) || SCVE_Utils.isModule(Global.getSettings().getHullSpec(entry.getKey()))) continue;
            for (String displayName : entry.getValue()) {
                String name = createVariantFileName(entry.getKey(), displayName);
                if (Global.getSettings().fileExistsInCommon(getPath(name))) {
                    names.add(name);
                }
            }
        }
        log.info("Found saved variants from before there was a list: " + names);
        return names;
    }

    // LOADING

    /**
     * Reads a saved ship with its modules.
     * @throws RuntimeException if a part of it isn't in the game, for example because its mod is off
     */
    public static ShipVariantAPI load(String fileName) throws IOException, JSONException {
        return load(fileName, new LinkedHashSet<String>(), null);
    }

    // IN ONE TEXT, for SCVE_MissionLoadouts

    static String toText(ShipVariantAPI variant) throws JSONException {
        LinkedHashMap<String, String> files = createVariantFiles(variant, variant.isGoalVariant(), 1);
        return new JSONObject().put("ship", files.keySet().iterator().next()).put("files", new JSONObject(files)).toString(4);
    }

    static ShipVariantAPI fromText(String text) throws IOException, JSONException {
        JSONObject json = new JSONObject(text), filesJson = json.getJSONObject("files");
        Map<String, String> files = new LinkedHashMap<>();
        for (String name : JSONObject.getNames(filesJson)) {
            files.put(name, filesJson.getString(name));
        }
        return load(json.getString("ship"), new LinkedHashSet<String>(), files);
    }

    static boolean isSameLoadout(ShipVariantAPI variant, ShipVariantAPI other) {
        Map<String, String> files = createVariantFiles(variant, false, 1), otherFiles = createVariantFiles(other, false, 1);
        files.replaceAll((name, data) -> simplify(data, true));
        otherFiles.replaceAll((name, data) -> simplify(data, true));
        return files.equals(otherFiles);
    }

    // the same order as when the game loads a .variant file
    // files has the contents by file name. If it's null, they are read from disk
    private static ShipVariantAPI load(String fileName, Set<String> parents, Map<String, String> files) throws IOException, JSONException {
        if (!parents.add(fileName)) {
            throw new RuntimeException(fileName + " is a module of itself");
        }
        JSONObject json = new JSONObject(files == null ? read(fileName) : files.get(fileName));
        ShipHullSpecAPI hullSpec = require(Global.getSettings().getHullSpec(json.getString("hullId")), json.getString("hullId"));
        if (SCVE_Utils.isMissingPhaseCloak(hullSpec)) {
            throw new RuntimeException(hullSpec.getHullId() + " has a broken phase cloak");
        }
        ShipVariantAPI variant = Global.getSettings().createEmptyVariant(LOADED_ID_PREFIX + fileName, hullSpec);
        variant.setSource(VariantSource.REFIT); // modules of stock variants are looked up by id instead
        variant.setVariantDisplayName(json.getString("displayName"));
        variant.setNumFluxVents(json.optInt("fluxVents"));
        variant.setNumFluxCapacitors(json.optInt("fluxCapacitors"));
        variant.setGoalVariant(json.optBoolean("goalVariant"));
        variant.setMayAutoAssignWeapons(false);

        for (String id : getHullMods(json, ArrayType.hullMods)) variant.addMod(id);
        for (String id : getHullMods(json, ArrayType.permaMods)) variant.addPermaMod(id);
        for (String id : getHullMods(json, ArrayType.sMods)) variant.addPermaMod(id, true);
        variant.getSModdedBuiltIns().addAll(getHullMods(json, ArrayType.sModdedBuiltIns));
        for (String id : getHullMods(json, ArrayType.suppressedMods)) variant.addSuppressedMod(id);

        JSONArray wings = json.optJSONArray(ArrayType.wings.toString());
        for (int i = 0; wings != null && i < wings.length(); i++) {
            String wingId = wings.optString(i);
            if (wingId.isEmpty() || wingId.equals("null")) continue;
            require(Global.getSettings().getFighterWingSpec(wingId), wingId);
            variant.setWingId(i + hullSpec.getBuiltInWings().size(), wingId);
        }

        JSONArray groups = json.optJSONArray("weaponGroups");
        for (int i = 0; groups != null && i < groups.length(); i++) {
            JSONObject groupJson = groups.getJSONObject(i);
            WeaponGroupSpec group = new WeaponGroupSpec(WeaponGroupType.valueOf(groupJson.optString("mode", "LINKED")));
            group.setAutofireOnByDefault(groupJson.optBoolean("autofire"));
            JSONObject weapons = groupJson.getJSONObject("weapons");
            String[] slotIds = JSONObject.getNames(weapons);
            if (slotIds == null) continue;
            for (String slotId : slotIds) {
                String weaponId = weapons.getString(slotId);
                if (weaponId.equals("null")) continue; // empty slot, from older versions
                require(hullSpec.getWeaponSlot(slotId), slotId);
                require(Global.getSettings().getWeaponSpec(weaponId), weaponId);
                variant.addWeapon(slotId, weaponId);
                group.addSlot(slotId);
            }
            variant.addWeaponGroup(group);
        }

        JSONArray modules = json.optJSONArray("modules");
        for (int i = 0; modules != null && i < modules.length(); i++) {
            JSONObject module = modules.getJSONObject(i);
            String slotId = JSONObject.getNames(module)[0];
            require(hullSpec.getWeaponSlot(slotId), slotId);
            variant.setModuleVariant(slotId, load(module.getString(slotId), new LinkedHashSet<>(parents), files));
        }
        return variant;
    }

    private static List<String> getHullMods(JSONObject json, ArrayType type) {
        List<String> ids = new ArrayList<>();
        JSONArray array = json.optJSONArray(type.toString());
        for (int i = 0; array != null && i < array.length(); i++) {
            String id = array.optString(i);
            if (id.startsWith(MOD_PREFIX + "_") || id.startsWith(CAMPAIGN_MOD_PREFIX + "_")) continue; // from older versions
            require(Global.getSettings().getHullModSpec(id), id);
            ids.add(id);
        }
        return ids;
    }

    private static <T> T require(T spec, String id) {
        if (spec == null) {
            throw new RuntimeException(id + " not found");
        }
        return spec;
    }
}
