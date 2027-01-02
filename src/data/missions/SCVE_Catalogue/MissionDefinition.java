package data.missions.SCVE_Catalogue;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.ShipHullSpecAPI;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.fleet.FleetMemberType;
import com.fs.starfarer.api.mission.FleetSide;
import com.fs.starfarer.api.mission.MissionDefinitionAPI;
import com.fs.starfarer.api.mission.MissionDefinitionPlugin;
import data.scripts.SCVE_CustomFilter;
import data.scripts.SCVE_FilterStats.Kind;
import data.scripts.SCVE_FilterStats.Stat;
import data.scripts.SCVE_FilterStats.Type;
import data.scripts.SCVE_FilterUtils;
import data.scripts.SCVE_MissionLoadouts;
import data.scripts.SCVE_SavedVariants;
import data.scripts.SCVE_ShipSource;
import org.apache.log4j.Logger;
import org.json.JSONException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static data.scripts.SCVE_ComparatorUtils.memberComparator;
import static data.scripts.SCVE_FilterUtils.blacklistedShips;
import static data.scripts.SCVE_ModPlugin.modToHull;
import static data.scripts.SCVE_ModPlugin.replacedVanillaHulls;
import static data.scripts.SCVE_Utils.*;

/** Shows the ships from the selected SCVE_ShipSource. */
public class MissionDefinition implements MissionDefinitionPlugin {

    private static final Logger log = Global.getLogger(MissionDefinition.class);
    // a second line would cover the one above it
    private static final int MAX_DESCRIPTION_LENGTH = 65;
    private static final int MAX_NAMES_IN_BRIEFING = 1;

    @Override
    public void defineMission(MissionDefinitionAPI api) {
        SCVE_MissionLoadouts.startMission();
        SCVE_ShipSource source = SCVE_ShipSource.updateSelected();
        SCVE_ShipSource.addBriefing(api);
        switch (source.kind) {
            case CUSTOM:
                addCustomShips(api);
                break;
            case SAVED:
                addSavedShips(api);
                break;
            case MODULAR:
                initializeMission(api, getString("modularTagline"), null);
                addModularShips(api);
                break;
            case MOD:
                initializeMission(api, String.format(getString("modTagline"), source.getName()), source.modId);
                addShips(api, createMembers(getModHullIds(source.modId)), getString("modNoShips"));
                break;
            default:
                initializeMission(api, getString("vanillaTagline"), null);
                addShips(api, createMembers(getVanillaHullIds()), getString("modNoShips"));
                break;
        }
    }

    private static List<String> getVanillaHullIds() {
        List<String> hullIds = new ArrayList<>();
        for (ShipHullSpecAPI hullSpec : Global.getSettings().getAllShipHullSpecs()) {
            boolean isVanilla = !hullSpec.getShipFilePath().startsWith("data") || replacedVanillaHulls.contains(hullSpec.getHullId());
            if (isVanilla && validateHullSpec(hullSpec, blacklistedShips)) {
                hullIds.add(hullSpec.getHullId());
            }
        }
        return hullIds;
    }

    private static List<String> getModHullIds(String modId) {
        List<String> hullIds = new ArrayList<>(modToHull.getList(modId)); // a copy, so removing doesn't affect the original list
        hullIds.removeAll(blacklistedShips);
        return hullIds;
    }

    // sorted. Ships that several mods have only once
    private static List<FleetMemberAPI> createMembers(Collection<String> hullIds) {
        List<FleetMemberAPI> members = new ArrayList<>();
        for (String hullId : new LinkedHashSet<>(hullIds)) {
            members.add(Global.getFactory().createFleetMember(FleetMemberType.SHIP, hullId + HULL_SUFFIX));
        }
        members.sort(memberComparator);
        return members;
    }

    private static void addShips(MissionDefinitionAPI api, List<FleetMemberAPI> members, String textIfEmpty) {
        if (members.isEmpty()) {
            addStandIn(api, textIfEmpty, true);
        }
        boolean flagship = true;
        for (FleetMemberAPI member : members) {
            SCVE_MissionLoadouts.addShip(api, member.getHullId(), flagship);
            flagship = false;
        }
    }

    private static void addStandIn(MissionDefinitionAPI api, String name, boolean flagship) {
        api.addToFleet(FleetSide.PLAYER, Global.getSettings().getString("errorShipVariant"), FleetMemberType.SHIP, name, flagship);
    }

    // MODULAR

    private static void addModularShips(MissionDefinitionAPI api) {
        Set<String> hullIds = new LinkedHashSet<>(getVanillaHullIds());
        for (String modId : modToHull.keySet()) {
            hullIds.addAll(getModHullIds(modId));
        }
        hullIds.removeIf(hullId -> Global.getSettings().getVariant(hullId + HULL_SUFFIX).getStationModules().isEmpty());
        if (hullIds.isEmpty()) {
            addStandIn(api, getString("modularNoShips"), true);
            return;
        }
        boolean flagship = true;
        for (FleetMemberAPI member : createMembers(hullIds)) {
            SCVE_MissionLoadouts.addShip(api, member.getHullId(), flagship);
            flagship = false;
            // a workaround for modular ships: one place in the fleet for each module
            for (int i = 1; i < member.getVariant().getStationModules().size(); i++) {
                addStandIn(api, "PLACEHOLDER", false);
            }
        }
    }

    // CUSTOM

    private static void addCustomShips(MissionDefinitionAPI api) {
        SCVE_CustomFilter filter = SCVE_CustomFilter.getSelected(Type.SHIPS);
        initializeMission(api, filter.name, null);
        SCVE_FilterUtils.reportShipFilterUsed();
        if (filter.getValidRules().isEmpty()) {
            addStandIn(api, getString("customNoFilters"), true);
            return;
        }
        List<FleetMemberAPI> members = createMembers(filter.getMatchingIds());
        members.sort(createComparator(filter.sortBy, filter.highestFirst));
        String description = filter.getDescription();
        if (description.length() > MAX_DESCRIPTION_LENGTH) {
            description = description.substring(0, MAX_DESCRIPTION_LENGTH) + "...";
        }
        api.addBriefingItem(String.format(getString("customBriefing"), members.size(), description));
        addShips(api, members, getString("customNoShips"));
    }

    // ships without the stat go last
    private static Comparator<FleetMemberAPI> createComparator(final Stat sortBy, final boolean highestFirst) {
        if (sortBy == null) {
            return memberComparator;
        }
        Comparator<FleetMemberAPI> comparator;
        if (sortBy.kind == Kind.NUMBER) {
            comparator = (m1, m2) -> {
                float value1 = sortBy.getNumber(m1.getHullId()), value2 = sortBy.getNumber(m2.getHullId());
                if (Float.isNaN(value1) || Float.isNaN(value2)) {
                    return Boolean.compare(Float.isNaN(value1), Float.isNaN(value2));
                }
                return highestFirst ? Float.compare(value2, value1) : Float.compare(value1, value2);
            };
        } else {
            comparator = (m1, m2) -> {
                int order = sortBy.getText(m1.getHullId()).compareToIgnoreCase(sortBy.getText(m2.getHullId()));
                return highestFirst ? -order : order;
            };
        }
        return comparator.thenComparing(memberComparator);
    }

    // SAVED

    private static void addSavedShips(MissionDefinitionAPI api) {
        initializeMission(api, getString("savedTagline"), null);

        List<FleetMemberAPI> savedShips = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        for (String name : SCVE_SavedVariants.getSavedNames()) {
            try {
                ShipVariantAPI variant = SCVE_SavedVariants.load(name);
                FleetMemberAPI member = Global.getFactory().createFleetMember(FleetMemberType.SHIP, getEmptyVariantId(variant.getHullSpec()));
                member.setVariant(variant, false, true);
                member.setShipName(name);
                savedShips.add(member);
            } catch (IOException | JSONException | RuntimeException e) {
                log.warn("Could not load saved variant " + name, e);
                failed.add(name);
            }
        }
        savedShips.sort(memberComparator);

        if (!failed.isEmpty()) {
            String names = String.join(", ", failed.subList(0, Math.min(MAX_NAMES_IN_BRIEFING, failed.size())));
            if (failed.size() > MAX_NAMES_IN_BRIEFING) {
                names += String.format(getString("savedMore"), failed.size() - MAX_NAMES_IN_BRIEFING);
            }
            api.addBriefingItem(getString("savedFailed") + names);
        }
        if (savedShips.isEmpty()) {
            addStandIn(api, getString("savedNoShips"), true);
        }
        boolean flagship = true;
        for (FleetMemberAPI saved : savedShips) {
            SCVE_MissionLoadouts.addShip(api, saved.getHullId(), saved.getVariant(), saved.getShipName(), flagship);
            flagship = false;
        }
    }
}
