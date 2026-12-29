package data.missions.SCVE_Custom;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.fleet.FleetMemberType;
import com.fs.starfarer.api.mission.FleetSide;
import com.fs.starfarer.api.mission.MissionDefinitionAPI;
import com.fs.starfarer.api.mission.MissionDefinitionPlugin;
import data.scripts.SCVE_ButtonPlugin;
import data.scripts.SCVE_CustomFilter;
import data.scripts.SCVE_FilterStats.Kind;
import data.scripts.SCVE_FilterStats.Stat;
import data.scripts.SCVE_FilterStats.Type;
import data.scripts.SCVE_FilterUtils;
import org.lwjgl.input.Keyboard;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static data.scripts.SCVE_ComparatorUtils.memberComparator;
import static data.scripts.SCVE_ModPlugin.MOD_PREFIX;
import static data.scripts.SCVE_Utils.HULL_SUFFIX;
import static data.scripts.SCVE_Utils.getString;
import static data.scripts.SCVE_Utils.initializeMission;

/** The ships that match the player's custom filter, which is made in SCVE_FilterWindow. */
public class MissionDefinition implements MissionDefinitionPlugin {

    private static final int MAX_DESCRIPTION_LENGTH = 65; // a second line would cover the one above it

    @Override
    public void defineMission(MissionDefinitionAPI api) {
        if (!SCVE_ButtonPlugin.isAvailable()) { // no button to make filters with
            initializeMission(api, getString("customNoMagicLib"), null);
            addStandIn(api, getString("customNoMagicLib"));
            return;
        }
        if (SCVE_FilterUtils.isKeyDown(Keyboard.KEY_RIGHT)) {
            SCVE_CustomFilter.moveSelected(Type.SHIPS, 1);
        } else if (SCVE_FilterUtils.isKeyDown(Keyboard.KEY_LEFT)) {
            SCVE_CustomFilter.moveSelected(Type.SHIPS, -1);
        }
        SCVE_CustomFilter filter = SCVE_CustomFilter.getSelected(Type.SHIPS);
        initializeMission(api, filter.name, null);
        SCVE_FilterUtils.reportShipFilterUsed();
        if (filter.getValidRules().isEmpty()) {
            addStandIn(api, getString("customNoFilters"));
            return;
        }

        List<FleetMemberAPI> members = new ArrayList<>();
        for (String hullId : filter.getMatchingIds()) {
            members.add(Global.getFactory().createFleetMember(FleetMemberType.SHIP, hullId + HULL_SUFFIX));
        }
        String description = filter.getDescription();
        if (description.length() > MAX_DESCRIPTION_LENGTH) {
            description = description.substring(0, MAX_DESCRIPTION_LENGTH) + "...";
        }
        api.addBriefingItem(String.format(getString("customBriefing"), members.size(), description));
        if (members.isEmpty()) {
            addStandIn(api, getString("customNoShips"));
            return;
        }
        members.sort(createComparator(filter.sortBy, filter.highestFirst));

        boolean flagship = true;
        for (FleetMemberAPI member : members) {
            // don't use api.addFleetMember() because then the ships start at 0 CR
            api.addToFleet(FleetSide.PLAYER, member.getHullId() + HULL_SUFFIX, FleetMemberType.SHIP, MOD_PREFIX + " " + member.getHullId(), flagship);
            flagship = false;
        }
    }

    private static void addStandIn(MissionDefinitionAPI api, String reason) {
        api.addToFleet(FleetSide.PLAYER, Global.getSettings().getString("errorShipVariant"), FleetMemberType.SHIP, reason, true);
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
}
