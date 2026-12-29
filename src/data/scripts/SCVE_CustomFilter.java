package data.scripts;

import com.fs.starfarer.api.Global;
import data.scripts.SCVE_FilterStats.Kind;
import data.scripts.SCVE_FilterStats.Stat;
import data.scripts.SCVE_FilterStats.Type;
import org.apache.log4j.Logger;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import static data.scripts.SCVE_ModPlugin.MOD_PREFIX;
import static data.scripts.SCVE_Utils.getString;

/** A named list of rules for the ships of the custom showcase, or for weapons, wings or hullmods. */
public class SCVE_CustomFilter {

    private static final Logger log = Global.getLogger(SCVE_CustomFilter.class);
    private static final String FILE = MOD_PREFIX + "/custom_filters";

    public enum Operator {
        AT_LEAST(Kind.NUMBER, ">="),
        AT_MOST(Kind.NUMBER, "<="),
        MORE(Kind.NUMBER, ">"),
        LESS(Kind.NUMBER, "<"),
        EQUAL(Kind.NUMBER, "="),
        NOT_EQUAL(Kind.NUMBER, "not ="),
        BETWEEN(Kind.NUMBER, "between"),
        IS(Kind.TEXT, "is"),
        IS_NOT(Kind.TEXT, "is not"),
        CONTAINS(Kind.TEXT, "contains"),
        CONTAINS_NOT(Kind.TEXT, "doesn't contain"),
        STARTS_WITH(Kind.TEXT, "starts with"),
        ENDS_WITH(Kind.TEXT, "ends with"),
        MATCHES(Kind.TEXT, "matches regex"),
        HAS_ANY(Kind.LIST, "has any of"),
        HAS_ALL(Kind.LIST, "has all of"),
        HAS_NONE(Kind.LIST, "has none of");

        public final Kind kind;
        public final String text;

        Operator(Kind kind, String text) {
            this.kind = kind;
            this.text = text;
        }

        /** Whether the value is picked from a list instead of typed. */
        public boolean isPicked() {
            return kind == Kind.LIST || this == IS || this == IS_NOT;
        }

        public static List<Operator> getAll(Kind kind) {
            List<Operator> operators = new ArrayList<>();
            for (Operator operator : values()) {
                if (operator.kind == kind) {
                    operators.add(operator);
                }
            }
            return operators;
        }
    }

    public static class Rule {
        public final Stat stat;
        public Operator operator;
        /** What was typed. */
        public String text = "";
        /** What was picked. */
        public final List<String> picked = new ArrayList<>();

        public Rule(Stat stat) {
            this.stat = stat;
            this.operator = Operator.getAll(stat.kind).get(0);
        }

        /** Whether it has a value that makes sense. Other rules are ignored. */
        public boolean isValid() {
            if (operator.isPicked()) {
                return !picked.isEmpty();
            }
            if (operator == Operator.MATCHES) {
                try {
                    Pattern.compile(text);
                } catch (PatternSyntaxException e) {
                    return false;
                }
            }
            return stat.kind == Kind.NUMBER ? getNumbers() != null : !text.trim().isEmpty();
        }

        // null if they aren't numbers or there aren't as many as needed
        private float[] getNumbers() {
            String[] parts = text.trim().split("\\s*,\\s*|\\s+");
            float[] numbers = new float[operator == Operator.BETWEEN ? 2 : 1];
            if (parts.length != numbers.length) {
                return null;
            }
            for (int i = 0; i < parts.length; i++) {
                try {
                    numbers[i] = Float.parseFloat(parts[i]);
                } catch (NumberFormatException e) {
                    return null;
                }
            }
            return numbers;
        }

        private boolean matches(String id) {
            switch (stat.kind) {
                case NUMBER:
                    return matchesNumber(stat.getNumber(id));
                case LIST:
                    return matchesList(stat.getList(id));
                default:
                    return matchesText(stat.getText(id));
            }
        }

        private boolean matchesNumber(float value) {
            if (Float.isNaN(value)) {
                return false;
            }
            float[] numbers = getNumbers();
            float tolerance = 0.001f;
            switch (operator) {
                case AT_LEAST:
                    return value >= numbers[0] - tolerance;
                case AT_MOST:
                    return value <= numbers[0] + tolerance;
                case MORE:
                    return value > numbers[0] + tolerance;
                case LESS:
                    return value < numbers[0] - tolerance;
                case EQUAL:
                    return Math.abs(value - numbers[0]) <= tolerance;
                case NOT_EQUAL:
                    return Math.abs(value - numbers[0]) > tolerance;
                default: // BETWEEN
                    return value >= Math.min(numbers[0], numbers[1]) - tolerance && value <= Math.max(numbers[0], numbers[1]) + tolerance;
            }
        }

        private boolean matchesText(String value) {
            String lowerCase = value.toLowerCase(), typed = text.trim().toLowerCase();
            switch (operator) {
                case IS:
                    return isPicked(value);
                case IS_NOT:
                    return !isPicked(value);
                case CONTAINS:
                    return lowerCase.contains(typed);
                case CONTAINS_NOT:
                    return !lowerCase.contains(typed);
                case STARTS_WITH:
                    return lowerCase.startsWith(typed);
                case ENDS_WITH:
                    return lowerCase.endsWith(typed);
                default: // MATCHES
                    return value.matches(text);
            }
        }

        private boolean isPicked(String value) {
            for (String option : picked) {
                if (option.equalsIgnoreCase(value)) {
                    return true;
                }
            }
            return false;
        }

        private boolean matchesList(Collection<String> values) {
            switch (operator) {
                case HAS_ANY:
                    return !Collections.disjoint(values, picked);
                case HAS_ALL:
                    return values.containsAll(picked);
                default: // HAS_NONE
                    return Collections.disjoint(values, picked);
            }
        }

        private String getValueText() {
            return operator.isPicked() ? String.join(", ", picked) : text;
        }

        private JSONObject toJson() throws JSONException {
            JSONObject json = new JSONObject();
            json.put("stat", stat.name);
            json.put("operator", operator.name());
            json.put("text", text);
            JSONArray pickedJson = new JSONArray();
            for (String option : picked) {
                pickedJson.put(option);
            }
            json.put("picked", pickedJson);
            return json;
        }

        // null if the stat isn't known
        private static Rule fromJson(Map<String, Stat> stats, JSONObject json) {
            Stat stat = (json == null) ? null : stats.get(json.optString("stat"));
            if (stat == null) {
                return null;
            }
            Rule rule = new Rule(stat);
            rule.text = json.optString("text");
            for (Operator operator : Operator.getAll(stat.kind)) {
                if (operator.name().equals(json.optString("operator"))) {
                    rule.operator = operator;
                }
            }
            JSONArray pickedJson = json.optJSONArray("picked");
            for (int i = 0; pickedJson != null && i < pickedJson.length(); i++) {
                rule.picked.add(pickedJson.optString(i));
            }
            return rule;
        }
    }

    /** Rules in brackets. */
    public static class Group {
        public final List<Rule> rules = new ArrayList<>();
        /** Whether one matching rule is enough. Otherwise all of them have to match. */
        public boolean or = false;

        private boolean matches(String id) {
            for (Rule rule : rules) {
                if (rule.matches(id) == or) {
                    return or;
                }
            }
            return !or;
        }
    }

    public final Type type;
    public String name;
    /** None of them is empty. */
    public final List<Group> groups = new ArrayList<>();
    /** Whether one matching group is enough. Otherwise all of them have to match. */
    public boolean orBetweenGroups = true;
    /** Also show restricted weapons or wings. */
    public boolean showRestricted = false;
    /** What the ships are sorted by. null for the usual order. */
    public Stat sortBy = null;
    public boolean highestFirst = true;

    public SCVE_CustomFilter(Type type, String name) {
        this.type = type;
        this.name = name;
    }

    /** All rules, in the order that they're shown in. */
    public List<Rule> getRules() {
        List<Rule> rules = new ArrayList<>();
        for (Group group : groups) {
            rules.addAll(group.rules);
        }
        return rules;
    }

    /** The rules with a value that makes sense. The others are ignored. */
    public List<Rule> getValidRules() {
        List<Rule> validRules = getRules();
        validRules.removeIf(rule -> !rule.isValid());
        return validRules;
    }

    // without the rules that are ignored
    private List<Group> getValidGroups() {
        List<Group> validGroups = new ArrayList<>();
        for (Group group : groups) {
            Group validGroup = new Group();
            validGroup.or = group.or;
            validGroup.rules.addAll(group.rules);
            validGroup.rules.removeIf(rule -> !rule.isValid());
            if (!validGroup.rules.isEmpty()) {
                validGroups.add(validGroup);
            }
        }
        return validGroups;
    }

    /** Everything matches if there are no rules. */
    public boolean matches(String id) {
        return matches(id, getValidGroups());
    }

    private boolean matches(String id, List<Group> validGroups) {
        for (Group group : validGroups) {
            if (group.matches(id) == orBetweenGroups) {
                return orBetweenGroups;
            }
        }
        return validGroups.isEmpty() || !orBetweenGroups;
    }

    public List<String> getMatchingIds() {
        List<Group> validGroups = getValidGroups();
        List<String> ids = new ArrayList<>();
        for (String id : SCVE_FilterStats.getItemIds(type, showRestricted)) {
            if (matches(id, validGroups)) {
                ids.add(id);
            }
        }
        return ids;
    }

    /** For the briefing. */
    public String getDescription() {
        return join(getValidGroups(), rule -> rule.stat.name + " " + rule.operator.text + " " + rule.getValueText());
    }

    /** How the rules are combined, for example "(1 and 2) or 3". */
    public String getFormula() {
        List<Rule> rules = getRules();
        return join(groups, rule -> String.valueOf(rules.indexOf(rule) + 1));
    }

    private String join(List<Group> groups, Function<Rule, String> toText) {
        List<String> groupTexts = new ArrayList<>();
        for (Group group : groups) {
            List<String> ruleTexts = new ArrayList<>();
            for (Rule rule : group.rules) {
                ruleTexts.add(toText.apply(rule));
            }
            String text = String.join(getJoiner(group.or), ruleTexts);
            groupTexts.add(groups.size() > 1 && ruleTexts.size() > 1 ? "(" + text + ")" : text);
        }
        return String.join(getJoiner(orBetweenGroups), groupTexts);
    }

    private static String getJoiner(boolean or) {
        return " " + getString(or ? "filterOr" : "filterAnd") + " ";
    }

    // CHANGING THE GROUPS

    /** Adds the rule to the last group. */
    public void add(Rule rule, boolean inNewGroup) {
        if (inNewGroup || groups.isEmpty()) {
            groups.add(new Group());
        }
        groups.get(groups.size() - 1).rules.add(rule);
    }

    public void remove(Rule rule) {
        for (Group group : groups) {
            group.rules.remove(rule);
        }
        groups.removeIf(group -> group.rules.isEmpty());
    }

    public void replace(Rule rule, Rule newRule) {
        for (Group group : groups) {
            Collections.replaceAll(group.rules, rule, newRule);
        }
    }

    /**
     * Moves the rule one place up or down. At the edge of its group it first gets a group of its own, and then goes into
     * the next group.
     */
    public void move(Rule rule, boolean up) {
        int groupIndex = 0;
        while (!groups.get(groupIndex).rules.contains(rule)) {
            groupIndex++;
        }
        List<Rule> rules = groups.get(groupIndex).rules;
        int index = rules.indexOf(rule), newIndex = index + (up ? -1 : 1);
        if (newIndex >= 0 && newIndex < rules.size()) {
            Collections.swap(rules, index, newIndex);
        } else if (rules.size() > 1) {
            rules.remove(index);
            Group newGroup = new Group();
            newGroup.rules.add(rule);
            groups.add(up ? groupIndex : groupIndex + 1, newGroup);
        } else {
            int newGroupIndex = groupIndex + (up ? -1 : 1);
            if (newGroupIndex >= 0 && newGroupIndex < groups.size()) {
                List<Rule> newRules = groups.get(newGroupIndex).rules;
                newRules.add(up ? newRules.size() : 0, rule);
                groups.remove(groupIndex);
            }
        }
    }

    // SAVED FILTERS

    /** The player's filters for one type. There is always at least one. */
    public static class FilterList {
        public final List<SCVE_CustomFilter> filters = new ArrayList<>();
        public int selected = 0;

        public SCVE_CustomFilter getSelected() {
            return filters.get(selected);
        }

        public void move(int steps) {
            selected = Math.floorMod(selected + steps, filters.size());
        }

        public void addNew(Type type) {
            filters.add(new SCVE_CustomFilter(type, String.format(getString("filterDefaultName"), filters.size() + 1)));
            selected = filters.size() - 1;
        }

        public void removeSelected(Type type) {
            filters.remove(selected);
            if (filters.isEmpty()) {
                addNew(type);
            }
            selected = Math.min(selected, filters.size() - 1);
        }
    }

    private static Map<Type, FilterList> saved = null;

    public static SCVE_CustomFilter getSelected(Type type) {
        return getSaved().get(type).getSelected();
    }

    /** Switches to another one of the saved filters. */
    public static void moveSelected(Type type, int steps) {
        getSaved().get(type).move(steps);
        save(getSaved());
    }

    /** A copy, so that changes can be cancelled. */
    public static Map<Type, FilterList> copySaved() {
        try {
            return fromJson(toJson(getSaved()));
        } catch (JSONException e) {
            throw new RuntimeException(e);
        }
    }

    private static Map<Type, FilterList> getSaved() {
        if (saved == null) {
            JSONObject json = new JSONObject();
            try {
                String text = Global.getSettings().readTextFileFromCommon(FILE);
                if (!text.trim().isEmpty()) {
                    json = new JSONObject(text);
                }
            } catch (IOException | JSONException | RuntimeException e) {
                log.error("Could not read the custom filters", e);
            }
            saved = fromJson(json);
        }
        return saved;
    }

    /** @return whether the filters could be written to disk. They're used either way */
    public static boolean save(Map<Type, FilterList> filters) {
        saved = filters;
        try {
            Global.getSettings().writeTextFileToCommon(FILE, toJson(filters).toString(2));
            return true;
        } catch (IOException | JSONException | RuntimeException e) {
            log.error("Could not save the custom filters", e);
            return false;
        }
    }

    private static JSONObject toJson(Map<Type, FilterList> filters) throws JSONException {
        JSONObject json = new JSONObject();
        for (Map.Entry<Type, FilterList> entry : filters.entrySet()) {
            JSONArray list = new JSONArray();
            for (SCVE_CustomFilter filter : entry.getValue().filters) {
                list.put(filter.toJson());
            }
            JSONObject type = new JSONObject();
            type.put("selected", entry.getValue().selected);
            type.put("filters", list);
            json.put(entry.getKey().name(), type);
        }
        return json;
    }

    private JSONObject toJson() throws JSONException {
        JSONObject json = new JSONObject();
        json.put("name", name);
        json.put("showRestricted", showRestricted);
        json.put("highestFirst", highestFirst);
        if (sortBy != null) {
            json.put("sortBy", sortBy.name);
        }
        json.put("orBetweenGroups", orBetweenGroups);
        JSONArray groupsJson = new JSONArray();
        for (Group group : groups) {
            JSONArray rulesJson = new JSONArray();
            for (Rule rule : group.rules) {
                rulesJson.put(rule.toJson());
            }
            JSONObject groupJson = new JSONObject();
            groupJson.put("or", group.or);
            groupJson.put("rules", rulesJson);
            groupsJson.put(groupJson);
        }
        json.put("groups", groupsJson);
        return json;
    }

    // leaves out anything it doesn't know
    private static Map<Type, FilterList> fromJson(JSONObject json) {
        Map<Type, FilterList> filters = new EnumMap<>(Type.class);
        for (Type type : Type.values()) {
            FilterList list = new FilterList();
            JSONObject typeJson = json.optJSONObject(type.name());
            JSONArray filtersJson = (typeJson == null) ? null : typeJson.optJSONArray("filters");
            for (int i = 0; filtersJson != null && i < filtersJson.length(); i++) {
                JSONObject filterJson = filtersJson.optJSONObject(i);
                if (filterJson != null) {
                    list.filters.add(fromJson(type, filterJson));
                }
            }
            if (list.filters.isEmpty()) {
                list.addNew(type);
            } else {
                list.selected = Math.max(0, Math.min(typeJson.optInt("selected"), list.filters.size() - 1));
            }
            filters.put(type, list);
        }
        return filters;
    }

    // from before there were groups. Rules joined by "or" counted as one there
    private void addUngroupedRules(Map<String, Stat> stats, JSONArray rulesJson) {
        for (int i = 0; rulesJson != null && i < rulesJson.length(); i++) {
            Rule rule = Rule.fromJson(stats, rulesJson.optJSONObject(i));
            if (rule == null) continue;
            // rules that were ignored didn't separate the others
            boolean or = rulesJson.optJSONObject(i).optBoolean("or") && !groups.isEmpty();
            add(rule, rule.isValid() && !or);
            groups.get(groups.size() - 1).or |= rule.isValid() && or;
        }
        orBetweenGroups = false;
        if (groups.stream().noneMatch(group -> group.or)) { // only "and"
            List<Rule> rules = getRules();
            groups.clear();
            for (Rule rule : rules) {
                add(rule, false);
            }
        }
        if (groups.size() < 2) {
            orBetweenGroups = true; // the usual setting for the next group
        }
    }

    private static SCVE_CustomFilter fromJson(Type type, JSONObject json) {
        Map<String, Stat> stats = SCVE_FilterStats.getStats(type);
        SCVE_CustomFilter filter = new SCVE_CustomFilter(type, json.optString("name"));
        filter.showRestricted = json.optBoolean("showRestricted");
        filter.highestFirst = json.optBoolean("highestFirst", true);
        filter.sortBy = stats.get(json.optString("sortBy"));
        filter.orBetweenGroups = json.optBoolean("orBetweenGroups", true);
        JSONArray groupsJson = json.optJSONArray("groups");
        if (groupsJson == null) {
            filter.addUngroupedRules(stats, json.optJSONArray("rules"));
        }
        for (int i = 0; groupsJson != null && i < groupsJson.length(); i++) {
            JSONObject groupJson = groupsJson.optJSONObject(i);
            JSONArray rulesJson = (groupJson == null) ? null : groupJson.optJSONArray("rules");
            Group group = new Group();
            for (int j = 0; rulesJson != null && j < rulesJson.length(); j++) {
                Rule rule = Rule.fromJson(stats, rulesJson.optJSONObject(j));
                if (rule != null) {
                    group.rules.add(rule);
                }
            }
            if (!group.rules.isEmpty()) {
                group.or = groupJson.optBoolean("or");
                filter.groups.add(group);
            }
        }
        return filter;
    }
}
