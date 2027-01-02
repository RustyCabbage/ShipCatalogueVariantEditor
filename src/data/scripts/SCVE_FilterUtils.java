package data.scripts;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.ShipHullSpecAPI;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.loading.*;
import com.fs.starfarer.api.mission.MissionDefinitionAPI;
import data.scripts.SCVE_FilterStats.Type;
import org.lwjgl.input.Keyboard;
import org.lwjgl.util.vector.Vector3f;

import java.util.*;

import static data.scripts.SCVE_ModPlugin.*;
import static data.scripts.SCVE_Utils.*;

public class SCVE_FilterUtils {

    public static boolean globalFirstLoad = true;
    public static int
            shipFilter,
            weaponWingFilter,
            hullModFilter;
    public static Set<String> blacklistedShips = new HashSet<>();
    public static HashMap<String, Set<String>> ORIGINAL_WEAPON_TAGS_MAP = new HashMap<>();
    public static HashMap<String, Set<String>> ORIGINAL_WING_TAGS_MAP = new HashMap<>();
    public static HashMap<String, Float> ORIGINAL_WING_OP_COST_MAP = new HashMap<>();
    public static HashMap<String, Float> ORIGINAL_WEAPON_OP_COST_MAP = new HashMap<>();
    public static HashMap<String, ArrayList<Boolean>> ORIGINAL_HULLMOD_QUALITIES_MAP = new HashMap<>();
    public static HashMap<String, String> ORIGINAL_HULLMOD_NAMES_MAP = new HashMap<>();
    public static HashMap<String, ArrayList<Integer>> ORIGINAL_HULLMOD_OP_COST_MAP = new HashMap<>();
    private static final HashMap<String, Set<String>> ORIGINAL_HULLMOD_UI_TAGS_MAP = new HashMap<>();
    public static final int CUSTOM_FILTER = 4; // for weapons and wings, and for hullmods

    private static final String GachaSMods_MOD_ID = "GachaSMods";

    private static boolean shipFilterUsed = false;
    private static String currentModId = null;
    private static boolean keysIgnored = false;
    // what has its usual cost although the filters hide it, because the ship in the refit screen has it
    private static final Set<String> unhiddenWeapons = new HashSet<>(), unhiddenWings = new HashSet<>();
    // the same from before the codex was opened
    private static final Set<String> pausedWeapons = new HashSet<>(), pausedWings = new HashSet<>();
    private static boolean specsChanged = false; // whether the filters are on right now

    /** Call after setFilter() when the mission's ships come from the custom filter. */
    public static void reportShipFilterUsed() {
        shipFilterUsed = true;
    }

    static boolean isShipFilterUsed() {
        return shipFilterUsed;
    }

    /** For when a mission is loaded because of a button instead of the player clicking on it. */
    static void setKeysIgnored(boolean ignored) {
        keysIgnored = ignored;
    }

    /** Whether the key is held while clicking on a mission. */
    public static boolean isKeyDown(int key) {
        return !keysIgnored && Keyboard.isKeyDown(key);
    }

    /** Remembers the specs to undo the filters later. Only while they're off. */
    public static void getOriginalData() {
        for (WeaponSpecAPI weapon : Global.getSettings().getAllWeaponSpecs()) {
            Set<String> weaponTags = new HashSet<>(weapon.getTags()); // need to create a copy of the set, or it gets wiped later
            ORIGINAL_WEAPON_TAGS_MAP.put(weapon.getWeaponId(), weaponTags);
            ORIGINAL_WEAPON_OP_COST_MAP.put(weapon.getWeaponId(), weapon.getOrdnancePointCost(null));
        }
        for (FighterWingSpecAPI wing : Global.getSettings().getAllFighterWingSpecs()) {
            Set<String> wingTags = new HashSet<>(wing.getTags());
            ORIGINAL_WING_TAGS_MAP.put(wing.getId(), wingTags);
            ORIGINAL_WING_OP_COST_MAP.put(wing.getId(), wing.getOpCost(null));
        }
        for (HullModSpecAPI hullModSpec : Global.getSettings().getAllHullModSpecs()) {
            if (hullModSpec.getId().startsWith(GachaSMods_MOD_ID)) continue;
            ORIGINAL_HULLMOD_QUALITIES_MAP.put(hullModSpec.getId(),
                                               new ArrayList<>(Arrays.asList(hullModSpec.hasTag(Tags.HULLMOD_DMOD), hullModSpec.isHidden(), hullModSpec.isHiddenEverywhere())));
            ORIGINAL_HULLMOD_UI_TAGS_MAP.put(hullModSpec.getId(), new HashSet<>(hullModSpec.getUITags()));
            ORIGINAL_HULLMOD_NAMES_MAP.put(hullModSpec.getId(), hullModSpec.getDisplayName());
            ORIGINAL_HULLMOD_OP_COST_MAP.put(hullModSpec.getId(),
                                             new ArrayList<>(Arrays.asList(
                                                     hullModSpec.getFrigateCost(), hullModSpec.getDestroyerCost()
                                                     , hullModSpec.getCruiserCost(), hullModSpec.getCapitalCost())));
        }
    }

    /** Undoes the filters. Does nothing if they're off, or it would undo what other mods changed since. */
    public static void restoreOriginalData() {
        SCVE_FilterResetPlugin.reportFiltersRestored();
        restoreSpecs();
    }

    /** Whether it's a d-mod, also while a filter shows them as usual hullmods. */
    public static boolean isDMod(String hullModId) {
        List<Boolean> qualities = ORIGINAL_HULLMOD_QUALITIES_MAP.get(hullModId);
        return (specsChanged && qualities != null) ? qualities.get(0) : Global.getSettings().getHullModSpec(hullModId).hasTag(Tags.HULLMOD_DMOD);
    }

    /** Turns off the filters while the player is in the main menu. */
    static void pauseFilters() {
        restoreSpecs();
    }

    /** Turns them on again when the player goes back to the mission. */
    static void resumeFilters() {
        filterSpecs(currentModId);
    }

    /** Turns off the filters while the codex is open on top of the mission or refit screen. Returns whether they were on. */
    static boolean pauseFiltersForCodex() {
        if (!specsChanged) {
            return false;
        }
        pausedWeapons.clear();
        pausedWeapons.addAll(unhiddenWeapons);
        pausedWings.clear();
        pausedWings.addAll(unhiddenWings);
        restoreSpecs();
        return true;
    }

    /** Turns them on again exactly as they were, since the refit screen can still be open. */
    static void resumeFiltersAfterCodex() {
        filterSpecs(currentModId);
        for (String weaponId : pausedWeapons) {
            unhideWeapon(Global.getSettings().getWeaponSpec(weaponId));
        }
        for (String wingId : pausedWings) {
            unhideWing(Global.getSettings().getFighterWingSpec(wingId));
        }
    }

    private static void filterSpecs(String modId) {
        if (!specsChanged) {
            getOriginalData(); // again, since other mods can have changed something after the game was started
            specsChanged = true;
        }
        filterWeaponsAndWings(weaponWingFilter, modId);
        addExtraHullMods(hullModFilter);
    }

    // specs that were added while the filters were on aren't in the maps
    private static void restoreSpecs() {
        unhiddenWeapons.clear();
        unhiddenWings.clear();
        if (!specsChanged) {
            return;
        }
        specsChanged = false;
        for (WeaponSpecAPI weapon : Global.getSettings().getAllWeaponSpecs()) {
            if (!ORIGINAL_WEAPON_TAGS_MAP.containsKey(weapon.getWeaponId())) continue;
            weapon.getTags().clear();
            weapon.getTags().addAll(ORIGINAL_WEAPON_TAGS_MAP.get(weapon.getWeaponId()));
            weapon.setOrdnancePointCost(ORIGINAL_WEAPON_OP_COST_MAP.get(weapon.getWeaponId()));
        }
        for (FighterWingSpecAPI wing : Global.getSettings().getAllFighterWingSpecs()) {
            if (!ORIGINAL_WING_TAGS_MAP.containsKey(wing.getId())) continue;
            wing.getTags().clear();
            wing.getTags().addAll(ORIGINAL_WING_TAGS_MAP.get(wing.getId()));
            wing.setOpCost(ORIGINAL_WING_OP_COST_MAP.get(wing.getId()));
        }
        for (HullModSpecAPI hullModSpec : Global.getSettings().getAllHullModSpecs()) {
            ArrayList<Boolean> hullModQualities = ORIGINAL_HULLMOD_QUALITIES_MAP.get(hullModSpec.getId());
            if (hullModQualities == null) continue; // also the ones from Gacha S-Mods
            if (hullModQualities.get(0)) hullModSpec.addTag(Tags.HULLMOD_DMOD);
            hullModSpec.setHidden(hullModQualities.get(1));
            hullModSpec.setHiddenEverywhere(hullModQualities.get(2));
            hullModSpec.getUITags().retainAll(ORIGINAL_HULLMOD_UI_TAGS_MAP.get(hullModSpec.getId()));

            hullModSpec.setDisplayName(ORIGINAL_HULLMOD_NAMES_MAP.get(hullModSpec.getId()));

            ArrayList<Integer> hullModCosts = ORIGINAL_HULLMOD_OP_COST_MAP.get(hullModSpec.getId());
            hullModSpec.setFrigateCost(hullModCosts.get(0));
            hullModSpec.setDestroyerCost(hullModCosts.get(1));
            hullModSpec.setCruiserCost(hullModCosts.get(2));
            hullModSpec.setCapitalCost(hullModCosts.get(3));
        }
    }

    /**
     * Applies the weapon, wing and hullmod filters again, without loading the selected mission again. What the ship in
     * the refit screen already has keeps its usual cost, since the huge cost of filtered items would ruin its OP.
     */
    static void applyInRefit(ShipVariantAPI variant) {
        restoreSpecs();
        filterSpecs(currentModId);
        unhideLoadout(variant);
    }

    /** Call when the refit screen shows another ship. Returns whether any costs changed. */
    static boolean updateLoadoutInRefit(ShipVariantAPI variant) {
        if (isLoadoutUnhidden()) { // the last ship's
            applyInRefit(variant);
            return true;
        }
        unhideLoadout(variant);
        return isLoadoutUnhidden();
    }

    private static boolean isLoadoutUnhidden() {
        return !unhiddenWeapons.isEmpty() || !unhiddenWings.isEmpty();
    }

    private static void unhideWeapon(WeaponSpecAPI weaponSpec) {
        Float cost = (weaponSpec == null) ? null : ORIGINAL_WEAPON_OP_COST_MAP.get(weaponSpec.getWeaponId());
        if (cost != null && weaponSpec.getOrdnancePointCost(null) != cost) {
            weaponSpec.setOrdnancePointCost(cost);
            unhiddenWeapons.add(weaponSpec.getWeaponId());
        }
    }

    private static void unhideWing(FighterWingSpecAPI wingSpec) {
        Float cost = (wingSpec == null) ? null : ORIGINAL_WING_OP_COST_MAP.get(wingSpec.getId());
        if (cost != null && wingSpec.getOpCost(null) != cost) {
            wingSpec.setOpCost(cost);
            unhiddenWings.add(wingSpec.getId());
        }
    }

    private static void unhideLoadout(ShipVariantAPI variant) {
        for (String slotId : variant.getFittedWeaponSlots()) {
            unhideWeapon(variant.getWeaponSpec(slotId));
        }
        for (String wingId : variant.getFittedWings()) {
            unhideWing(Global.getSettings().getFighterWingSpec(wingId));
        }
        for (String slotId : variant.getStationModules().keySet()) {
            ShipVariantAPI module = variant.getModuleVariant(slotId);
            if (module != null) {
                unhideLoadout(module);
            }
        }
    }

    public static Vector3f setFilter(MissionDefinitionAPI api, String modId) {
        return setFilter(api, modId, true);
    }

    /*
     SPACE - default everything

     Q - spoiler filter left
     W - spoiler filter right
     0 = block all spoilers (including ships not yet unlocked in the player's codex)
     1 = block heavy spoilers
     2 = block no spoilers

     A - weapon filter left
     S - weapon filter right
     0 = block all weapons not from the mod
     1 = block all mod weapons not from the mod
     2 = default (block restricted weapons)
     3 = allow all weapons
     4 = custom filter

     Z - hullmod filter left
     X - hullmod filter right
     0 - default
     1 - show s-mods
     2 - show d-mods
     3 - show all hullmods
     */
    // todo separate weapons and wings?
    public static Vector3f setFilter(MissionDefinitionAPI api, String modId, boolean applyFilter) {
        restoreOriginalData();
        if (globalFirstLoad || isKeyDown(Keyboard.KEY_SPACE)) {
            shipFilter = DEFAULT_SHIP_FILTER;
            weaponWingFilter = DEFAULT_WEAPON_WING_FILTER;
            hullModFilter = DEFAULT_HULLMOD_FILTER;
            globalFirstLoad = false;
        } else {
            if (isKeyDown(Keyboard.KEY_Q)) {
                shipFilter--;
                if (shipFilter < 0) shipFilter = 2;
            } else if (isKeyDown(Keyboard.KEY_W)) {
                shipFilter++;
                if (shipFilter > 2) shipFilter = 0;
            }
            if (isKeyDown(Keyboard.KEY_A)) {
                weaponWingFilter--;
                if (weaponWingFilter < 0) weaponWingFilter = 4;
            } else if (isKeyDown(Keyboard.KEY_S)) {
                weaponWingFilter++;
                if (weaponWingFilter > 4) {
                    weaponWingFilter = 0;
                }
            }
            if (isKeyDown(Keyboard.KEY_Z)) {
                hullModFilter--;
                if (hullModFilter < 0) {
                    hullModFilter = 4;
                }
            } else if (isKeyDown(Keyboard.KEY_X)) {
                hullModFilter++;
                if (hullModFilter > 4) {
                    hullModFilter = 0;
                }
            }
        }
        if (applyFilter) {
            applyFilter(api, modId);
        }
        shipFilterUsed = false;
        currentModId = modId;
        SCVE_FilterResetPlugin.reportFiltersSet();
        return new Vector3f(shipFilter, weaponWingFilter, hullModFilter);
    }

    public static void applyFilter(MissionDefinitionAPI api, String modId) {
        blacklistedShips = getFilteredShips(shipFilter);
        blacklistedShips.addAll(allModules);
        filterSpecs(modId);
        createFilterBriefing(api);
    }

    public static String createFilterBriefing(MissionDefinitionAPI api) {
        String briefingText = getFilterBriefing();
        api.addBriefingItem(briefingText);
        return briefingText;
    }

    static String getFilterBriefing() {
        String
                shipFilterText = getString("filterNone"),
                weaponWingFilterText = getString("filterDefault"),
                extraHullModText = getString("filterNone");
        switch (shipFilter) {
            case 0:
                shipFilterText = getString("filterHeavy");
                break;
            case 1:
                shipFilterText = getString("filterLight");
                break;
            default: // case 2
                break;
        }
        switch (weaponWingFilter) {
            case 0:
                weaponWingFilterText = getString("filterHeavy");
                break;
            case 1:
                weaponWingFilterText = getString("filterLight");
                break;
            case 3:
                weaponWingFilterText = getString("filterNone");
                break;
            case 4:
                weaponWingFilterText = getString("filterCustom");
                break;
            default: // case 2
                break;
        }
        switch (hullModFilter) {
            case 1:
                extraHullModText = getString("filterSMods");
                break;
            case 2:
                extraHullModText = getString("filterDMods");
                break;
            case 3:
                extraHullModText = getString("filterAllMods");
                break;
            case 4:
                extraHullModText = getString("filterCustomMods");
                break;
            default: // case 0
                break;
        }
        return getString("filterBriefingS") + shipFilterText + getString("filterBriefingBreak")
                + getString("filterBriefingW") + weaponWingFilterText + getString("filterBriefingBreak")
                + getString("filterBriefingH") + extraHullModText;
    }

    public static Set<String> getFilteredShips(int filterLevel) {
        Set<String> filteredShips = new HashSet<>();
        switch (filterLevel) {
            case 0:
                for (ShipHullSpecAPI shipHullSpec : Global.getSettings().getAllShipHullSpecs()) {
                    if (shipHullSpec.hasTag(Tags.RESTRICTED) || isHiddenInCodex(shipHullSpec) || isLockedInCodex(shipHullSpec)) {
                        filteredShips.add(shipHullSpec.getHullId());
                    }
                }
                break;
            case 1:
                for (ShipHullSpecAPI shipHullSpec : Global.getSettings().getAllShipHullSpecs()) {
                    if (shipHullSpec.hasTag(Tags.RESTRICTED)) {
                        filteredShips.add(shipHullSpec.getHullId());
                    }
                }
                break;
            default: // case 0
                break;
        }
        return filteredShips;
    }

    public static void filterWeaponsAndWings(int filterLevel, String modId) {
        if (modId == null) {
            modId = "null"; // vanilla sources start with null
        }
        switch (filterLevel) {
            case 0: // only weapons/wings from the mod
                for (WeaponSpecAPI weaponSpec : Global.getSettings().getAllWeaponSpecs()) {
                    if (modToWeapon.getList(modId).contains(weaponSpec.getWeaponId())) {
                        continue;
                    }
                    weaponSpec.setOrdnancePointCost(100000);
                    //weaponSpec.addTag(Tags.RESTRICTED);
                }
                for (FighterWingSpecAPI wingSpec : Global.getSettings().getAllFighterWingSpecs()) {
                    if (modToWing.getList(modId).contains(wingSpec.getId())) {
                        continue;
                    }
                    wingSpec.setOpCost(100000);
                }
                break;
            case 1: // only weapons/wings from the mod and vanilla
                for (WeaponSpecAPI weaponSpec : Global.getSettings().getAllWeaponSpecs()) {
                    if (modToWeapon.getList(modId).contains(weaponSpec.getWeaponId())
                            || modToWeapon.getList(VANILLA_CATEGORY).contains(weaponSpec.getWeaponId())) {
                        continue;
                    }
                    weaponSpec.setOrdnancePointCost(100000);
                    //weaponSpec.addTag(Tags.RESTRICTED);
                }
                for (FighterWingSpecAPI wingSpec : Global.getSettings().getAllFighterWingSpecs()) {
                    if (modToWing.getList(modId).contains(wingSpec.getId())
                            || modToWing.getList(VANILLA_CATEGORY).contains(wingSpec.getId())) {
                        continue;
                    }
                    wingSpec.setOpCost(100000);
                }
                break;
            case 3: // show all weapons, including restricted ones
                for (WeaponSpecAPI weaponSpec : Global.getSettings().getAllWeaponSpecs()) {
                    weaponSpec.getTags().remove(Tags.RESTRICTED);
                }
                for (FighterWingSpecAPI wingSpec : Global.getSettings().getAllFighterWingSpecs()) {
                    wingSpec.getTags().remove(Tags.RESTRICTED);
                }
                break;
            case 4: // use weapon and wing filter
                loadCustomWeaponsAndWingsFilter();
                break;
            default: // case 2: default settings
                break;
        }
    }

    public static void addExtraHullMods(int filterLevel) {
        switch (filterLevel) {
            case 1: // s-mods
                for (HullModSpecAPI hullModSpec : Global.getSettings().getAllHullModSpecs()) {
                    if (hullModSpec.getId().startsWith(GachaSMods_MOD_ID)) {
                        continue;
                    }
                    if (hullModSpec.getId().startsWith(MOD_PREFIX)) {
                        hullModSpec.setHidden(false);
                        hullModSpec.setHiddenEverywhere(false);
                        // the original name, since the variant validator applies the filter twice
                        hullModSpec.setDisplayName("{" + ORIGINAL_HULLMOD_NAMES_MAP.get(hullModSpec.getId()) + "}");
                    }
                }
                break;
            case 2: // d-mods
                for (HullModSpecAPI hullModSpec : Global.getSettings().getAllHullModSpecs()) {
                    if (hullModSpec.getId().startsWith(GachaSMods_MOD_ID)) {
                        continue;
                    }
                    if (hullModSpec.hasTag(Tags.HULLMOD_DMOD)) {
                        hullModSpec.getTags().remove(Tags.HULLMOD_DMOD);
                        hullModSpec.setHidden(false);
                        hullModSpec.addUITag("{D-Mod}");
                        hullModSpec.setDisplayName("{" + hullModSpec.getDisplayName() + "}");
                    }
                }
                break;
            case 3: // all mods todo: see if I need to reset these UI tags
                for (HullModSpecAPI hullModSpec : Global.getSettings().getAllHullModSpecs()) {
                    if (hullModSpec.getId().startsWith(GachaSMods_MOD_ID)) {
                        continue;
                    }
                    if (hullModSpec.isHidden()) {
                        hullModSpec.setHidden(false);
                        hullModSpec.addUITag("{Hidden}");
                        hullModSpec.setDisplayName("{" + hullModSpec.getDisplayName() + "}");
                        if (hullModSpec.hasTag(Tags.HULLMOD_DMOD)) {
                            hullModSpec.getTags().remove(Tags.HULLMOD_DMOD);
                            hullModSpec.addUITag("{D-Mod}");
                            hullModSpec.setDisplayName("{" + hullModSpec.getDisplayName() + "}");
                        }
                    }
                }
                break;
            case 4: // custom
                loadCustomHullmodFilter();
                break;
            default: // case 0
                break;
        }
    }

    public static void loadCustomWeaponsAndWingsFilter() {
        SCVE_CustomFilter weaponsFilter = SCVE_CustomFilter.getSelected(Type.WEAPONS);
        for (WeaponSpecAPI weaponSpec : Global.getSettings().getAllWeaponSpecs()) {
            if (weaponsFilter.showRestricted) {
                weaponSpec.getTags().remove(Tags.RESTRICTED);
            }
            if (!weaponsFilter.matches(weaponSpec.getWeaponId())) {
                weaponSpec.setOrdnancePointCost(10000);
            }
        }
        SCVE_CustomFilter wingsFilter = SCVE_CustomFilter.getSelected(Type.WINGS);
        for (FighterWingSpecAPI wingSpec : Global.getSettings().getAllFighterWingSpecs()) {
            if (wingsFilter.showRestricted) {
                wingSpec.getTags().remove(Tags.RESTRICTED);
            }
            if (!wingsFilter.matches(wingSpec.getId())) {
                wingSpec.setOpCost(10000);
            }
        }
    }

    public static void loadCustomHullmodFilter() {
        SCVE_CustomFilter filter = SCVE_CustomFilter.getSelected(Type.HULLMODS);
        for (HullModSpecAPI hullModSpec : Global.getSettings().getAllHullModSpecs()) {
            if (!SCVE_FilterStats.isIgnored(hullModSpec.getId()) && !filter.matches(hullModSpec.getId())) {
                hullModSpec.setHidden(true); // out of the list, but ships that have it keep it at its usual cost
            }
        }
    }
}
