package data.scripts;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.FactionSpecAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipHullSpecAPI;
import com.fs.starfarer.api.combat.WeaponAPI.AIHints;
import com.fs.starfarer.api.combat.WeaponAPI.WeaponSize;
import com.fs.starfarer.api.combat.WeaponAPI.WeaponType;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.loading.FighterWingSpecAPI;
import com.fs.starfarer.api.loading.HullModSpecAPI;
import com.fs.starfarer.api.loading.MissileSpecAPI;
import com.fs.starfarer.api.loading.ProjectileSpecAPI;
import com.fs.starfarer.api.loading.WeaponSlotAPI;
import com.fs.starfarer.api.loading.WeaponSpecAPI;
import org.apache.log4j.Logger;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

import static data.scripts.SCVE_Utils.HULL_SUFFIX;
import static data.scripts.SCVE_Utils.SHIP_DATA_CSV;

/**
 * Everything that the custom filters can look at. The values are remembered, so none of them may depend on the filters
 * that are on: those change the specs' costs, tags and names.
 */
public class SCVE_FilterStats {

    private static final Logger log = Global.getLogger(SCVE_FilterStats.class);

    public enum Type {SHIPS, WEAPONS, WINGS, HULLMODS}

    public enum Kind {TEXT, LIST, NUMBER}

    public static class Stat {
        public final String name; // also used in the saved filters, so don't change these
        public final Kind kind;
        private final Function<String, Object> getter;
        private final Map<String, Object> values = new HashMap<>();

        private Stat(String name, Kind kind, Function<String, Object> getter) {
            this.name = name;
            this.kind = kind;
            this.getter = getter;
        }

        private Object get(String id) {
            if (!values.containsKey(id)) {
                Object value = null;
                try {
                    value = getter.apply(id);
                } catch (RuntimeException e) { // mods can have incomplete specs
                    log.info("No " + name + " for " + id + ": " + e);
                }
                values.put(id, value);
            }
            return values.get(id);
        }

        /** Empty if there is none. */
        public String getText(String id) {
            Object value = get(id);
            return value == null ? "" : value.toString();
        }

        /** Empty if there are none. */
        public Collection<String> getList(String id) {
            List<String> list = new ArrayList<>();
            Object value = get(id);
            if (value instanceof Collection) {
                for (Object item : (Collection<?>) value) {
                    list.add(String.valueOf(item));
                }
            }
            return list;
        }

        /** NaN if there is none. */
        public float getNumber(String id) {
            Object value = get(id);
            return value instanceof Number ? ((Number) value).floatValue() : Float.NaN;
        }
    }

    private static final Map<Type, Map<String, Stat>> stats = new EnumMap<>(Type.class);
    private static final Map<String, FleetMemberAPI> members = new HashMap<>();
    private static Map<String, Float> hullIdToMass = null;

    public static Map<String, Stat> getStats(Type type) {
        return stats.get(type);
    }

    /** Everything that the filter chooses from, with the ship filter that is on. */
    public static List<String> getItemIds(Type type, boolean withRestricted) {
        List<String> ids = new ArrayList<>();
        switch (type) {
            case SHIPS:
                for (ShipHullSpecAPI hullSpec : Global.getSettings().getAllShipHullSpecs()) {
                    if (SCVE_Utils.validateHullSpec(hullSpec, SCVE_FilterUtils.blacklistedShips)) {
                        ids.add(hullSpec.getHullId());
                    }
                }
                break;
            case WEAPONS:
                for (WeaponSpecAPI weaponSpec : Global.getSettings().getAllWeaponSpecs()) {
                    if (weaponSpec.getAIHints().contains(AIHints.SYSTEM)) continue;
                    if (withRestricted || !getWeaponTags(weaponSpec.getWeaponId()).contains(Tags.RESTRICTED)) {
                        ids.add(weaponSpec.getWeaponId());
                    }
                }
                break;
            case WINGS:
                for (FighterWingSpecAPI wingSpec : Global.getSettings().getAllFighterWingSpecs()) {
                    if (withRestricted || !getWingTags(wingSpec.getId()).contains(Tags.RESTRICTED)) {
                        ids.add(wingSpec.getId());
                    }
                }
                break;
            case HULLMODS:
                for (HullModSpecAPI hullModSpec : Global.getSettings().getAllHullModSpecs()) {
                    if (!isIgnored(hullModSpec.getId()) && !SCVE_FilterUtils.ORIGINAL_HULLMOD_QUALITIES_MAP.get(hullModSpec.getId()).get(1)) {
                        ids.add(hullModSpec.getId());
                    }
                }
                break;
        }
        return ids;
    }

    /** Whether the custom filter leaves the hullmod alone: it costs nothing on any ship, or it's from Gacha S-Mods. */
    public static boolean isIgnored(String hullModId) {
        List<Integer> costs = SCVE_FilterUtils.ORIGINAL_HULLMOD_OP_COST_MAP.get(hullModId);
        if (costs == null) {
            return true;
        }
        for (int cost : costs) {
            if (cost != 0) {
                return false;
            }
        }
        return true;
    }

    /** All different values that the items have for a text or list stat, sorted. */
    public static List<String> getAllValues(Type type, Stat stat) {
        Set<String> values = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (String id : getItemIds(type, true)) {
            if (stat.kind == Kind.LIST) {
                values.addAll(stat.getList(id));
            } else {
                values.add(stat.getText(id));
            }
        }
        values.remove("");
        return new ArrayList<>(values);
    }

    /** The lowest and highest value of a number stat. null if no item has one. */
    public static float[] getRange(Type type, Stat stat) {
        float[] range = null;
        for (String id : getItemIds(type, true)) {
            float value = stat.getNumber(id);
            if (Float.isNaN(value)) continue;
            if (range == null) {
                range = new float[]{value, value};
            }
            range[0] = Math.min(range[0], value);
            range[1] = Math.max(range[1], value);
        }
        return range;
    }

    private static void add(Type type, String name, Kind kind, Function<String, Object> getter) {
        if (!stats.containsKey(type)) {
            stats.put(type, new LinkedHashMap<String, Stat>());
        }
        stats.get(type).put(name, new Stat(name, kind, getter));
    }

    static {
        addShipStats();
        addWeaponStats();
        addWingStats();
        addHullModStats();
    }

    // SHIPS

    private static ShipHullSpecAPI hull(String id) {
        return Global.getSettings().getHullSpec(id);
    }

    private static void ship(String name, Kind kind, Function<ShipHullSpecAPI, Object> getter) {
        add(Type.SHIPS, name, kind, id -> getter.apply(hull(id)));
    }

    private static void shipNumber(String name, Function<ShipHullSpecAPI, Object> getter) {
        ship(name, Kind.NUMBER, getter);
    }

    // with the effects of built-in hullmods
    private static void shipStat(String name, Function<MutableShipStatsAPI, Object> getter) {
        add(Type.SHIPS, name, Kind.NUMBER, id -> getter.apply(getMember(id + HULL_SUFFIX).getStats()));
    }

    private static void addShipStats() {
        add(Type.SHIPS, "id", Kind.TEXT, id -> id);
        ship("name", Kind.TEXT, ShipHullSpecAPI::getHullName);
        ship("designation", Kind.TEXT, ShipHullSpecAPI::getDesignation);
        ship("tech/manufacturer", Kind.TEXT, ShipHullSpecAPI::getManufacturer);
        ship("hull size", Kind.TEXT, ShipHullSpecAPI::getHullSize);
        ship("defense type", Kind.TEXT, ShipHullSpecAPI::getDefenseType);
        ship("system", Kind.TEXT, spec -> Global.getSettings().getShipSystemSpec(spec.getShipSystemId()).getName());
        ship("system id", Kind.TEXT, ShipHullSpecAPI::getShipSystemId);
        ship("hints", Kind.LIST, ShipHullSpecAPI::getHints);
        ship("tags", Kind.LIST, ShipHullSpecAPI::getTags);
        ship("built-in hullmods", Kind.LIST, ShipHullSpecAPI::getBuiltInMods);
        ship("built-in wings", Kind.LIST, ShipHullSpecAPI::getBuiltInWings);
        add(Type.SHIPS, "known by faction", Kind.LIST, id -> getFactions(id, FactionSpecAPI::getKnownShips));
        add(Type.SHIPS, "priority of faction", Kind.LIST, id -> getFactions(id, FactionSpecAPI::getPriorityShips));

        shipStat("DP", s -> s.getSuppliesToRecover().getBaseValue());
        shipNumber("fleet points", ShipHullSpecAPI::getFleetPoints);
        shipNumber("ordnance points", spec -> spec.getOrdnancePoints(null));
        withHull("hitpoints", (spec, s) -> s.getHullBonus().computeEffective(spec.getHitpoints()));
        withHull("armor", (spec, s) -> s.getArmorBonus().computeEffective(spec.getArmorRating()));
        shipStat("flux capacity", s -> s.getFluxCapacity().getModifiedValue());
        shipStat("flux dissipation", s -> s.getFluxDissipation().getModifiedValue());
        shipStat("max speed", s -> s.getMaxSpeed().getModifiedValue());
        shipStat("acceleration", s -> s.getAcceleration().getModifiedValue());
        shipStat("deceleration", s -> s.getDeceleration().getModifiedValue());
        shipStat("max turn rate", s -> s.getMaxTurnRate().getModifiedValue());
        shipStat("turn acceleration", s -> s.getTurnAcceleration().getModifiedValue());
        add(Type.SHIPS, "mass", Kind.NUMBER, SCVE_FilterStats::getMass);
        withHull("shield arc", (spec, s) -> s.getShieldArcBonus().computeEffective(spec.getShieldSpec().getArc()));
        withHull("shield upkeep", (spec, s) -> getShieldUpkeep(spec, s));
        withHull("shield efficiency", (spec, s) -> spec.getShieldSpec().getFluxPerDamageAbsorbed() * s.getShieldDamageTakenMult().getModifiedValue());
        withHull("phase cost", (spec, s) -> s.getPhaseCloakActivationCostBonus().computeEffective(spec.getShieldSpec().getPhaseCost()));
        withHull("phase upkeep", (spec, s) -> s.getPhaseCloakUpkeepCostBonus().computeEffective(spec.getShieldSpec().getPhaseUpkeep()));
        shipStat("fighter bays", s -> s.getNumFighterBays().getModifiedValue());
        shipNumber("number of built-in wings", spec -> spec.getBuiltInWings().size());
        add(Type.SHIPS, "number of modules", Kind.NUMBER, id -> getMember(id + HULL_SUFFIX).getVariant().getStationModules().size());
        withHull("min crew", (spec, s) -> s.getMinCrewMod().computeEffective(spec.getMinCrew()));
        withHull("max crew", (spec, s) -> s.getMaxCrewMod().computeEffective(spec.getMaxCrew()));
        withHull("cargo", (spec, s) -> s.getCargoMod().computeEffective(spec.getCargo()));
        withHull("fuel", (spec, s) -> s.getFuelMod().computeEffective(spec.getFuel()));
        withHull("fuel/ly", (spec, s) -> s.getFuelUseMod().computeEffective(spec.getFuelPerLY()));
        shipStat("max burn", s -> s.getMaxBurnLevel().getModifiedValue());
        shipNumber("base value", ShipHullSpecAPI::getBaseValue);
        shipNumber("rarity", ShipHullSpecAPI::getRarity);
        shipStat("CR %/day", s -> s.getBaseCRRecoveryRatePercentPerDay().getModifiedValue());
        withHull("CR to deploy", (spec, s) -> s.getCRPerDeploymentPercent().computeEffective(spec.getCRToDeploy()));
        withHull("peak CR seconds", (spec, s) -> s.getPeakCRDuration().computeEffective(spec.getNoCRLossTime()));
        withHull("CR loss/second", (spec, s) -> s.getCRLossPerSecondPercent().computeEffective(spec.getCRLossPerSecond()));
        shipStat("repair %/day", s -> s.getRepairRatePercentPerDay().getModifiedValue());
        shipStat("supplies to recover", s -> s.getSuppliesToRecover().getModifiedValue());
        shipStat("supplies/month", s -> s.getSuppliesPerMonth().getModifiedValue());
        shipStat("sensor profile", s -> s.getSensorProfile().getModifiedValue());
        shipStat("sensor strength", s -> s.getSensorStrength().getModifiedValue());
        shipStat("break probability", s -> s.getBreakProb().getModifiedValue());
        shipNumber("min pieces", ShipHullSpecAPI::getMinPieces);
        shipNumber("max pieces", ShipHullSpecAPI::getMaxPieces);
        addSlotStats();
    }

    private interface HullAndStats {
        float get(ShipHullSpecAPI hullSpec, MutableShipStatsAPI stats);
    }

    private static void withHull(String name, HullAndStats getter) {
        add(Type.SHIPS, name, Kind.NUMBER, id -> getter.get(hull(id), getMember(id + HULL_SUFFIX).getStats()));
    }

    private static float getShieldUpkeep(ShipHullSpecAPI hullSpec, MutableShipStatsAPI stats) {
        return hullSpec.getShieldSpec().getUpkeepCost() / Math.max(0.0001f, stats.getFluxDissipation().getModifiedValue())
                * stats.getShieldUpkeepMult().getModifiedValue();
    }

    // "small ballistic slots" counts all slots that ballistics fit in, "(only)" leaves out hybrid, composite and universal
    private static void addSlotStats() {
        Map<String, List<WeaponType>> types = new LinkedHashMap<>();
        types.put("ballistic", Arrays.asList(WeaponType.BALLISTIC, WeaponType.HYBRID, WeaponType.COMPOSITE, WeaponType.UNIVERSAL));
        types.put("energy", Arrays.asList(WeaponType.ENERGY, WeaponType.HYBRID, WeaponType.SYNERGY, WeaponType.UNIVERSAL));
        types.put("missile", Arrays.asList(WeaponType.MISSILE, WeaponType.COMPOSITE, WeaponType.SYNERGY, WeaponType.UNIVERSAL));
        List<WeaponType> all = Arrays.asList(WeaponType.BALLISTIC, WeaponType.ENERGY, WeaponType.MISSILE, WeaponType.HYBRID,
                                             WeaponType.COMPOSITE, WeaponType.SYNERGY, WeaponType.UNIVERSAL);
        for (WeaponSize size : WeaponSize.values()) {
            shipNumber(size.name().toLowerCase() + " slots", spec -> countSlots(spec, size, all));
        }
        for (Map.Entry<String, List<WeaponType>> type : types.entrySet()) {
            shipNumber(type.getKey() + " slots", spec -> countSlots(spec, null, type.getValue()));
        }
        for (boolean strict : new boolean[]{false, true}) {
            for (WeaponSize size : WeaponSize.values()) {
                for (Map.Entry<String, List<WeaponType>> type : types.entrySet()) {
                    List<WeaponType> fitting = strict ? type.getValue().subList(0, 1) : type.getValue();
                    shipNumber(size.name().toLowerCase() + " " + type.getKey() + " slots" + (strict ? " (only)" : ""),
                               spec -> countSlots(spec, size, fitting));
                }
            }
        }
    }

    private static int countSlots(ShipHullSpecAPI hullSpec, WeaponSize size, List<WeaponType> types) {
        int count = 0;
        for (WeaponSlotAPI slot : hullSpec.getAllWeaponSlotsCopy()) {
            if ((size == null || slot.getSlotSize() == size) && types.contains(slot.getWeaponType())) {
                count++;
            }
        }
        return count;
    }

    // usually you can only access the mass of a ship from its ShipAPI
    private static Float getMass(String hullId) {
        if (hullIdToMass == null) {
            hullIdToMass = new HashMap<>();
            try {
                JSONArray shipCSV = Global.getSettings().getMergedSpreadsheetDataForMod("id", SHIP_DATA_CSV, "starsector-core");
                for (int i = 0; i < shipCSV.length(); i++) {
                    JSONObject row = shipCSV.getJSONObject(i);
                    hullIdToMass.put(row.getString("id"), (float) row.optDouble("mass"));
                }
            } catch (IOException | JSONException e) {
                log.error("Could not load " + SHIP_DATA_CSV, e);
            }
        }
        Float mass = hullIdToMass.get(hullId);
        return mass != null ? mass : hullIdToMass.get(hull(hullId).getBaseHullId()); // skins
    }

    // can't use FactoryAPI.createFleetMember() because those have 0 CR, which changes the stats
    private static FleetMemberAPI getMember(String variantId) {
        if (!members.containsKey(variantId)) {
            FleetMemberAPI member = Global.getFactory().createEmptyFleet(Factions.PLAYER, "fleet", true).getFleetData().addFleetMember(variantId);
            member.updateStats();
            members.put(variantId, member);
        }
        return members.get(variantId);
    }

    private static List<String> getFactions(String id, Function<FactionSpecAPI, Set<String>> getter) {
        List<String> factions = new ArrayList<>();
        for (FactionSpecAPI faction : Global.getSettings().getAllFactionSpecs()) {
            if (getter.apply(faction).contains(id)) {
                factions.add(faction.getId());
            }
        }
        return factions;
    }

    // WEAPONS

    private static void weapon(String name, Kind kind, Function<WeaponSpecAPI, Object> getter) {
        add(Type.WEAPONS, name, kind, id -> getter.apply(Global.getSettings().getWeaponSpec(id)));
    }

    private static void weaponNumber(String name, Function<WeaponSpecAPI, Object> getter) {
        weapon(name, Kind.NUMBER, getter);
    }

    private static Set<String> getWeaponTags(String weaponId) {
        return SCVE_FilterUtils.ORIGINAL_WEAPON_TAGS_MAP.getOrDefault(weaponId, Collections.<String>emptySet());
    }

    private static void addWeaponStats() {
        add(Type.WEAPONS, "id", Kind.TEXT, id -> id);
        weapon("name", Kind.TEXT, WeaponSpecAPI::getWeaponName);
        weapon("tech/manufacturer", Kind.TEXT, WeaponSpecAPI::getManufacturer);
        weapon("size", Kind.TEXT, WeaponSpecAPI::getSize);
        weapon("mount type", Kind.TEXT, WeaponSpecAPI::getMountType);
        weapon("damage type", Kind.TEXT, WeaponSpecAPI::getDamageType);
        weapon("primary role", Kind.TEXT, WeaponSpecAPI::getPrimaryRoleStr);
        weapon("speed text", Kind.TEXT, WeaponSpecAPI::getSpeedStr);
        weapon("tracking text", Kind.TEXT, WeaponSpecAPI::getTrackingStr);
        weapon("turn rate text", Kind.TEXT, WeaponSpecAPI::getTurnRateStr);
        weapon("accuracy text", Kind.TEXT, WeaponSpecAPI::getAccuracyStr);
        weapon("hints", Kind.LIST, WeaponSpecAPI::getAIHints);
        add(Type.WEAPONS, "tags", Kind.LIST, SCVE_FilterStats::getWeaponTags);
        add(Type.WEAPONS, "known by faction", Kind.LIST, id -> getFactions(id, FactionSpecAPI::getKnownWeapons));
        add(Type.WEAPONS, "priority of faction", Kind.LIST, id -> getFactions(id, FactionSpecAPI::getPriorityWeapons));

        add(Type.WEAPONS, "OP cost", Kind.NUMBER, id -> SCVE_FilterUtils.ORIGINAL_WEAPON_OP_COST_MAP.get(id));
        weaponNumber("range", WeaponSpecAPI::getMaxRange);
        weaponNumber("damage/second", w -> w.getDerivedStats().getDps());
        weaponNumber("damage/shot", w -> w.getDerivedStats().getDamagePerShot());
        weaponNumber("EMP/second", w -> w.getDerivedStats().getEmpPerSecond());
        weaponNumber("EMP/shot", w -> w.getDerivedStats().getEmpPerShot());
        weaponNumber("flux/second", w -> w.getDerivedStats().getFluxPerSecond());
        weaponNumber("flux/shot", w -> w.getDerivedStats().getFluxPerDam() * w.getDerivedStats().getDamagePerShot());
        weaponNumber("ammo", WeaponSpecAPI::getMaxAmmo);
        weaponNumber("ammo/second", WeaponSpecAPI::getAmmoPerSecond);
        weaponNumber("chargeup", w -> w.isBeam() ? w.getBeamChargeupTime() : w.getChargeTime());
        weaponNumber("burst duration", w -> w.getDerivedStats().getBurstFireDuration());
        weaponNumber("min spread", WeaponSpecAPI::getMinSpread);
        weaponNumber("max spread", WeaponSpecAPI::getMaxSpread);
        weaponNumber("spread/shot", WeaponSpecAPI::getSpreadBuildup);
        weaponNumber("spread decay/second", WeaponSpecAPI::getSpreadDecayRate);
        weaponNumber("projectile speed", w -> w.getProjectileSpec() instanceof ProjectileSpecAPI
                ? ((ProjectileSpecAPI) w.getProjectileSpec()).getMoveSpeed(null, null) : null);
        weaponNumber("missile hitpoints", w -> w.getProjectileSpec() instanceof MissileSpecAPI
                ? ((MissileSpecAPI) w.getProjectileSpec()).getHullSpec().getHitpoints() : null);
        weaponNumber("tier", WeaponSpecAPI::getTier);
        weaponNumber("rarity", WeaponSpecAPI::getRarity);
        weaponNumber("base value", WeaponSpecAPI::getBaseValue);
    }

    // FIGHTER WINGS

    private static FighterWingSpecAPI getWing(String id) {
        return Global.getSettings().getFighterWingSpec(id);
    }

    private static void wing(String name, Kind kind, Function<FighterWingSpecAPI, Object> getter) {
        add(Type.WINGS, name, kind, id -> getter.apply(getWing(id)));
    }

    private static void wingStat(String name, HullAndStats getter) {
        wing(name, Kind.NUMBER, w -> getter.get(w.getVariant().getHullSpec(), getMember(w.getVariantId()).getStats()));
    }

    private static Set<String> getWingTags(String wingId) {
        return SCVE_FilterUtils.ORIGINAL_WING_TAGS_MAP.getOrDefault(wingId, Collections.<String>emptySet());
    }

    private static void addWingStats() {
        add(Type.WINGS, "id", Kind.TEXT, id -> id);
        wing("name", Kind.TEXT, FighterWingSpecAPI::getWingName);
        wing("tech/manufacturer", Kind.TEXT, w -> w.getVariant().getHullSpec().getManufacturer());
        wing("role", Kind.TEXT, FighterWingSpecAPI::getRole);
        wing("role description", Kind.TEXT, FighterWingSpecAPI::getRoleDesc);
        wing("formation", Kind.TEXT, FighterWingSpecAPI::getFormation);
        wing("defense type", Kind.TEXT, w -> w.getVariant().getHullSpec().getDefenseType());
        add(Type.WINGS, "tags", Kind.LIST, SCVE_FilterStats::getWingTags);
        wing("hints", Kind.LIST, w -> w.getVariant().getHullSpec().getHints());
        wing("hullmods", Kind.LIST, w -> w.getVariant().getHullMods());
        add(Type.WINGS, "known by faction", Kind.LIST, id -> getFactions(id, FactionSpecAPI::getKnownFighters));
        add(Type.WINGS, "priority of faction", Kind.LIST, id -> getFactions(id, FactionSpecAPI::getPriorityFighters));

        add(Type.WINGS, "OP cost", Kind.NUMBER, id -> SCVE_FilterUtils.ORIGINAL_WING_OP_COST_MAP.get(id));
        wing("number of fighters", Kind.NUMBER, FighterWingSpecAPI::getNumFighters);
        wing("refit time", Kind.NUMBER, FighterWingSpecAPI::getRefitTime);
        wing("fleet points", Kind.NUMBER, FighterWingSpecAPI::getFleetPoints);
        wingStat("hitpoints", (spec, s) -> s.getHullBonus().computeEffective(spec.getHitpoints()));
        wingStat("armor", (spec, s) -> s.getArmorBonus().computeEffective(spec.getArmorRating()));
        wingStat("flux capacity", (spec, s) -> s.getFluxCapacity().getModifiedValue());
        wingStat("flux dissipation", (spec, s) -> s.getFluxDissipation().getModifiedValue());
        wingStat("max speed", (spec, s) -> s.getMaxSpeed().getModifiedValue());
        wingStat("acceleration", (spec, s) -> s.getAcceleration().getModifiedValue());
        wingStat("deceleration", (spec, s) -> s.getDeceleration().getModifiedValue());
        wingStat("max turn rate", (spec, s) -> s.getMaxTurnRate().getModifiedValue());
        wingStat("turn acceleration", (spec, s) -> s.getTurnAcceleration().getModifiedValue());
        wingStat("shield arc", (spec, s) -> s.getShieldArcBonus().computeEffective(spec.getShieldSpec().getArc()));
        wingStat("shield upkeep", (spec, s) -> getShieldUpkeep(spec, s));
        wingStat("shield efficiency", (spec, s) -> spec.getShieldSpec().getFluxPerDamageAbsorbed() * s.getShieldDamageTakenMult().getModifiedValue());
        wingStat("phase cost", (spec, s) -> s.getPhaseCloakActivationCostBonus().computeEffective(spec.getShieldSpec().getPhaseCost()));
        wingStat("phase upkeep", (spec, s) -> s.getPhaseCloakUpkeepCostBonus().computeEffective(spec.getShieldSpec().getPhaseUpkeep()));
        wingStat("crew", (spec, s) -> s.getMinCrewMod().computeEffective(spec.getMinCrew()));
        wing("tier", Kind.NUMBER, FighterWingSpecAPI::getTier);
        wing("rarity", Kind.NUMBER, FighterWingSpecAPI::getRarity);
        wing("base value", Kind.NUMBER, FighterWingSpecAPI::getBaseValue);
    }

    // HULLMODS

    private static void hullMod(String name, Kind kind, Function<HullModSpecAPI, Object> getter) {
        add(Type.HULLMODS, name, kind, id -> getter.apply(Global.getSettings().getHullModSpec(id)));
    }

    private static void addHullModStats() {
        add(Type.HULLMODS, "id", Kind.TEXT, id -> id);
        add(Type.HULLMODS, "name", Kind.TEXT, id -> SCVE_FilterUtils.ORIGINAL_HULLMOD_NAMES_MAP.get(id));
        hullMod("tech/manufacturer", Kind.TEXT, HullModSpecAPI::getManufacturer);
        hullMod("description", Kind.TEXT, SCVE_FilterStats::getDescription);
        hullMod("s-mod description", Kind.TEXT, spec -> spec.getSModDescription(ShipAPI.HullSize.DEFAULT));
        hullMod("script", Kind.TEXT, HullModSpecAPI::getEffectClass);
        hullMod("tags", Kind.LIST, SCVE_FilterStats::getHullModTags);
        hullMod("categories", Kind.LIST, SCVE_FilterStats::getHullModCategories);
        add(Type.HULLMODS, "known by faction", Kind.LIST, id -> getFactions(id, FactionSpecAPI::getKnownHullMods));

        String[] sizes = {"frigate", "destroyer", "cruiser", "capital"};
        for (int i = 0; i < sizes.length; i++) {
            final int index = i;
            add(Type.HULLMODS, sizes[i] + " cost", Kind.NUMBER, id -> SCVE_FilterUtils.ORIGINAL_HULLMOD_OP_COST_MAP.get(id).get(index));
        }
        hullMod("tier", Kind.NUMBER, HullModSpecAPI::getTier);
        hullMod("rarity", Kind.NUMBER, HullModSpecAPI::getRarity);
        hullMod("base value", Kind.NUMBER, HullModSpecAPI::getBaseValue);
    }

    // some hullmods need a ship to fill in the numbers in their description, and throw an exception without one
    private static String getDescription(HullModSpecAPI hullModSpec) {
        try {
            return hullModSpec.getDescription(ShipAPI.HullSize.DEFAULT);
        } catch (RuntimeException e) {
            return hullModSpec.getDescriptionFormat();
        }
    }

    private static Set<String> getHullModTags(HullModSpecAPI hullModSpec) {
        Set<String> tags = new TreeSet<>(hullModSpec.getTags());
        if (SCVE_FilterUtils.ORIGINAL_HULLMOD_QUALITIES_MAP.get(hullModSpec.getId()).get(0)) {
            tags.add(Tags.HULLMOD_DMOD);
        }
        return tags;
    }

    private static Set<String> getHullModCategories(HullModSpecAPI hullModSpec) {
        Set<String> categories = new TreeSet<>(hullModSpec.getUITags());
        categories.removeAll(Arrays.asList("{D-Mod}", "{Hidden}")); // added by the hullmod filters
        return categories;
    }
}
