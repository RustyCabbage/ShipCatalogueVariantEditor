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
        /** Whether it's enough if this or the rule before it matches. */
        public boolean or = false;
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
    }

    public final Type type;
    public String name;
    public final List<Rule> rules = new ArrayList<>();
    /** Also show restricted weapons or wings. */
    public boolean showRestricted = false;
    /** What the ships are sorted by. null for the usual order. */
    public Stat sortBy = null;
    public boolean highestFirst = true;

    public SCVE_CustomFilter(Type type, String name) {
        this.type = type;
        this.name = name;
    }

    public List<Rule> getValidRules() {
        List<Rule> validRules = new ArrayList<>();
        for (Rule rule : rules) {
            if (rule.isValid()) {
                validRules.add(rule);
            }
        }
        return validRules;
    }

    /** Rules joined by "or" count as one: at least one of them has to match. Everything matches if there are no rules. */
    public boolean matches(String id) {
        return matches(id, getValidRules());
    }

    private static boolean matches(String id, List<Rule> validRules) {
        boolean groupMatches = true;
        for (int i = 0; i < validRules.size(); i++) {
            Rule rule = validRules.get(i);
            if (i > 0 && rule.or) {
                groupMatches = groupMatches || rule.matches(id);
            } else if (!groupMatches) {
                return false;
            } else {
                groupMatches = rule.matches(id);
            }
        }
        return groupMatches;
    }

    public List<String> getMatchingIds() {
        List<Rule> validRules = getValidRules();
        List<String> ids = new ArrayList<>();
        for (String id : SCVE_FilterStats.getItemIds(type, showRestricted)) {
            if (matches(id, validRules)) {
                ids.add(id);
            }
        }
        return ids;
    }

    /** For the briefing. */
    public String getDescription() {
        StringBuilder description = new StringBuilder();
        for (Rule rule : getValidRules()) {
            if (description.length() > 0) {
                description.append(rule.or ? " or " : ", ");
            }
            description.append(rule.stat.name).append(" ").append(rule.operator.text).append(" ").append(rule.getValueText());
        }
        return description.toString();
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
        JSONArray rulesJson = new JSONArray();
        for (Rule rule : rules) {
            JSONObject ruleJson = new JSONObject();
            ruleJson.put("or", rule.or);
            ruleJson.put("stat", rule.stat.name);
            ruleJson.put("operator", rule.operator.name());
            ruleJson.put("text", rule.text);
            JSONArray pickedJson = new JSONArray();
            for (String option : rule.picked) {
                pickedJson.put(option);
            }
            ruleJson.put("picked", pickedJson);
            rulesJson.put(ruleJson);
        }
        json.put("rules", rulesJson);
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

    private static SCVE_CustomFilter fromJson(Type type, JSONObject json) {
        Map<String, Stat> stats = SCVE_FilterStats.getStats(type);
        SCVE_CustomFilter filter = new SCVE_CustomFilter(type, json.optString("name"));
        filter.showRestricted = json.optBoolean("showRestricted");
        filter.highestFirst = json.optBoolean("highestFirst", true);
        filter.sortBy = stats.get(json.optString("sortBy"));
        JSONArray rulesJson = json.optJSONArray("rules");
        for (int i = 0; rulesJson != null && i < rulesJson.length(); i++) {
            JSONObject ruleJson = rulesJson.optJSONObject(i);
            Stat stat = (ruleJson == null) ? null : stats.get(ruleJson.optString("stat"));
            if (stat == null) continue;
            Rule rule = new Rule(stat);
            rule.or = ruleJson.optBoolean("or");
            rule.text = ruleJson.optString("text");
            for (Operator operator : Operator.getAll(stat.kind)) {
                if (operator.name().equals(ruleJson.optString("operator"))) {
                    rule.operator = operator;
                }
            }
            JSONArray pickedJson = ruleJson.optJSONArray("picked");
            for (int j = 0; pickedJson != null && j < pickedJson.length(); j++) {
                rule.picked.add(pickedJson.optString(j));
            }
            filter.rules.add(rule);
        }
        return filter;
    }
}
