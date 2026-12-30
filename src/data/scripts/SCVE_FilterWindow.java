package data.scripts;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.BaseCustomUIPanelPlugin;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.ui.*;
import com.fs.starfarer.api.util.Misc;
import data.scripts.SCVE_CustomFilter.FilterList;
import data.scripts.SCVE_CustomFilter.Group;
import data.scripts.SCVE_CustomFilter.Operator;
import data.scripts.SCVE_CustomFilter.Rule;
import data.scripts.SCVE_FilterStats.Kind;
import data.scripts.SCVE_FilterStats.Stat;
import data.scripts.SCVE_FilterStats.Type;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;

import java.awt.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static data.scripts.SCVE_Message.drawRect;
import static data.scripts.SCVE_Utils.getString;

/**
 * The window to pick what the missions show and to edit the custom filters. It works on a copy of the filters. After every click the
 * contents are made again, and the id of each button is the code to run.
 */
class SCVE_FilterWindow extends BaseCustomUIPanelPlugin {

    private static final float
            WIDTH = 900f,
            HEIGHT = 620f,
            PAD = 10f,
            INNER_WIDTH = WIDTH - 2f * PAD,
            GAP = 5f,
            BUTTON_HEIGHT = 25f,
            ROW_HEIGHT = 32f,
            ROW_PAD = (ROW_HEIGHT - BUTTON_HEIGHT) / 2f,
            LIST_TOP = 150f,
            LIST_HEIGHT = 350f,
            SCROLLBAR_WIDTH = 15f,
            NUMBER_WIDTH = 25f,
            OR_WIDTH = 50f,
            STAT_WIDTH = 200f,
            OPERATOR_WIDTH = 140f,
            VALUE_WIDTH = 190f,
            RANGE_WIDTH = 110f,
            UP_WIDTH = 35f,
            DOWN_WIDTH = 50f,
            REMOVE_WIDTH = 30f;
    private static final int PICKER_COLUMNS = 3, MAX_PICKER_OPTIONS = 1500, MAX_NAME_LENGTH = 40;

    private static SCVE_FilterWindow open = null;
    private static Type tab = null; // null for the tab to pick what is shown

    private final Runnable afterApply;
    private final UIPanelAPI parent;
    private final boolean inRefit;
    private final Map<Type, FilterList> filters = SCVE_CustomFilter.copySaved();
    private int shipFilter = SCVE_FilterUtils.shipFilter;
    private int weaponWingFilter = SCVE_FilterUtils.weaponWingFilter;
    private int hullModFilter = SCVE_FilterUtils.hullModFilter;
    private SCVE_ShipSource source = SCVE_ShipSource.getSelected();

    private Picker picker = null, shownPicker = null;
    private final Map<TextFieldAPI, Consumer<String>> textFields = new LinkedHashMap<>();
    private final Map<TextFieldAPI, String> lastTexts = new LinkedHashMap<>();
    private CustomPanelAPI panel;
    private PositionAPI position;
    private TooltipMakerAPI list;
    private LabelAPI countLabel;
    private float rulesScroll = 0f;
    private boolean needsRebuild = false, closing = false;

    /** A list of options that is shown instead of the rules until something is picked. */
    private static class Picker {
        final String title;
        final List<String> options;
        final Collection<String> picked; // null if only one can be picked
        final Consumer<String> onPick;

        Picker(String title, List<String> options, Collection<String> picked, Consumer<String> onPick) {
            this.title = title;
            this.options = options;
            this.picked = picked;
            this.onPick = onPick;
        }
    }

    /** Without the ships and mods to show, since that would change the mission's fleet. */
    static void showInRefit(Runnable afterApply) {
        show(false, true, afterApply);
    }

    static void show(boolean isShipMission, Runnable afterApply) {
        show(isShipMission, false, afterApply);
    }

    private static void show(boolean isShipMission, boolean inRefit, Runnable afterApply) {
        UIPanelAPI screen = Global.getSettings().getScreenPanel();
        if (screen == null || (open != null && screen.getChildrenCopy2().contains(open.panel))) {
            return;
        }
        if (isShipMission) {
            tab = Type.SHIPS;
        } else if (tab == Type.SHIPS) {
            tab = null;
        }
        open = new SCVE_FilterWindow(screen, inRefit, afterApply);
        open.rebuild();
    }

    private SCVE_FilterWindow(UIPanelAPI parent, boolean inRefit, Runnable afterApply) {
        this.parent = parent;
        this.inRefit = inRefit;
        this.afterApply = afterApply;
    }

    private SCVE_CustomFilter getFilter() {
        return filters.get(tab).getSelected();
    }

    private void rebuild() {
        float pickerScroll = (picker == shownPicker) ? getScroll() : 0f;
        shownPicker = picker;
        if (panel != null) {
            parent.removeComponent(panel);
        }
        needsRebuild = false;
        textFields.clear();
        lastTexts.clear();
        list = null;
        countLabel = null;
        panel = Global.getSettings().createCustom(WIDTH, HEIGHT, this);
        if (picker != null) {
            createPicker();
        } else if (tab == null) {
            createShownOptions();
        } else {
            createFilter();
        }
        parent.addComponent(panel).inMid();
        parent.bringComponentToTop(panel);
        if (list != null && list.getExternalScroller() != null) {
            list.getExternalScroller().setYOffset(picker != null ? pickerScroll
                                                                 : Math.min(rulesScroll, Math.max(0f, getRowsHeight(getFilter()) - LIST_HEIGHT)));
        }
    }

    private float getScroll() {
        return (list == null || list.getExternalScroller() == null) ? 0f : list.getExternalScroller().getYOffset();
    }

    private static float getRowsHeight(SCVE_CustomFilter filter) {
        // one row between each two groups
        return (filter.getRules().size() + Math.max(0, filter.groups.size() - 1)) * ROW_HEIGHT;
    }

    // the top and bottom of all tabs
    private void createFrame() {
        addTitle(getString("filterWindowTitle"));
        List<Type> types = new ArrayList<>(Arrays.asList(Type.values()));
        if (inRefit) {
            types.remove(Type.SHIPS);
        }
        int tabs = types.size() + 1;
        float tabWidth = (INNER_WIDTH - (tabs - 1) * GAP) / tabs, x = PAD;
        addTab("filterTabShown", null, tabWidth, x);
        for (Type type : types) {
            x += tabWidth + GAP;
            addTab("filterTab" + type.name(), type, tabWidth, x);
        }
        addButton(panel, getString("filterApply"), 130f, WIDTH - PAD - 2f * 130f - GAP, HEIGHT - PAD - BUTTON_HEIGHT, true, this::apply);
        addButton(panel, getString("filterCancel"), 130f, WIDTH - PAD - 130f, HEIGHT - PAD - BUTTON_HEIGHT, true, () -> closing = true);
    }

    private void addTab(String textId, final Type type, float width, float x) {
        addCheckbox(panel, getString(textId), type == tab, width, x, 45f, () -> {
            tab = type;
            rulesScroll = 0f;
        });
    }

    // WHAT IS SHOWN

    private void createShownOptions() {
        createFrame();
        float y = 90f;
        if (!inRefit) {
            final List<SCVE_ShipSource> sources = SCVE_ShipSource.getAll();
            final int index = sources.indexOf(source);
            addText(panel, getString("filterSource"), 90f, PAD, y, Alignment.LMID, Misc.getTextColor());
            addButton(panel, "<", 30f, PAD + 90f, y, true, () -> source = sources.get(Math.floorMod(index - 1, sources.size())));
            addButton(panel, source.getName(), 400f, PAD + 125f, y, true, () -> pickSource(sources));
            addButton(panel, ">", 30f, PAD + 530f, y, true, () -> source = sources.get(Math.floorMod(index + 1, sources.size())));
        }
        String prefix = source.modId == null ? "" : "Mod"; // the same filters show other things when one mod is shown
        int column = 0;
        if (!inRefit) {
            addOptions(column++, "filterShips", shipFilter, level -> shipFilter = level,
                       "filterShips0", "filterShips1", "filterShips2");
        }
        addOptions(column++, "filterWeaponsWings", weaponWingFilter, level -> weaponWingFilter = level,
                   "filterWeapons" + prefix + "0", "filterWeapons" + prefix + "1", "filterWeapons2", "filterWeapons3", "filterOwn");
        addOptions(column, "filterHullMods", hullModFilter, level -> hullModFilter = level,
                   "filterHullMods0", "filterHullMods1", "filterHullMods2", "filterHullMods3", "filterOwn");
        addButton(panel, getString("filterReset"), 180f, PAD, HEIGHT - PAD - BUTTON_HEIGHT, true, () -> {
            if (!inRefit) {
                shipFilter = SCVE_ModPlugin.DEFAULT_SHIP_FILTER;
            }
            weaponWingFilter = SCVE_ModPlugin.DEFAULT_WEAPON_WING_FILTER;
            hullModFilter = SCVE_ModPlugin.DEFAULT_HULLMOD_FILTER;
        });
    }

    // a column with one button per filter level
    private void addOptions(int column, String titleId, int selected, final Consumer<Integer> onPick, String... textIds) {
        float width = (INNER_WIDTH - 2f * PAD) / 3f, x = PAD + column * (width + PAD), y = 140f;
        TooltipMakerAPI heading = panel.createUIElement(width, 25f, false);
        heading.addSectionHeading(getString(titleId), Alignment.MID, 0f);
        panel.addUIElement(heading).inTL(x, y);
        y += 35f;
        for (int i = 0; i < textIds.length; i++) {
            final int level = i;
            addCheckbox(panel, getString(textIds[i]), i == selected, width, x, y, () -> onPick.accept(level));
            y += ROW_HEIGHT;
        }
    }

    private void pickSource(List<SCVE_ShipSource> sources) {
        final Map<String, SCVE_ShipSource> nameToSource = new LinkedHashMap<>();
        for (SCVE_ShipSource option : sources) {
            nameToSource.put(option.getName(), option);
        }
        openPicker(new Picker(getString("filterSource"), new ArrayList<>(nameToSource.keySet()), null, name -> source = nameToSource.get(name)));
    }

    // THE CUSTOM FILTERS

    private void createFilter() {
        final FilterList filterList = filters.get(tab);
        final SCVE_CustomFilter filter = getFilter();
        createFrame();

        // which filter
        float y = 80f;
        addButton(panel, "<", 30f, PAD, y, filterList.filters.size() > 1, () -> selectOther(-1));
        addText(panel, (filterList.selected + 1) + " / " + filterList.filters.size(), 60f, PAD + 35f, y, Alignment.MID, Misc.getTextColor());
        addButton(panel, ">", 30f, PAD + 100f, y, filterList.filters.size() > 1, () -> selectOther(1));
        TextFieldAPI name = addTextField(panel, filter.name, 350f, PAD + 140f, y, text -> filter.name = text);
        name.setMaxChars(MAX_NAME_LENGTH);
        addButton(panel, getString("filterNew"), 110f, PAD + 500f, y, true, () -> {
            filterList.addNew(tab);
            rulesScroll = 0f;
        });
        addButton(panel, getString("filterDelete"), 110f, PAD + 500f + 110f + GAP, y, true, () -> {
            filterList.removeSelected(tab);
            rulesScroll = 0f;
        });

        TooltipMakerAPI heading = panel.createUIElement(INNER_WIDTH, 25f, false);
        String formula = filter.getRules().size() > 1 ? ": " + filter.getFormula() : "";
        heading.addSectionHeading(heading.shortenString(getString("filterRules") + formula, INNER_WIDTH - 20f), Alignment.MID, 0f);
        panel.addUIElement(heading).inTL(PAD, 115f);

        list = panel.createUIElement(INNER_WIDTH, LIST_HEIGHT, getRowsHeight(filter) > LIST_HEIGHT);
        if (filter.groups.isEmpty()) {
            list.addPara(getString("filterNoRules"), Misc.getGrayColor(), PAD);
        }
        int number = 1;
        for (Group group : filter.groups) {
            if (number > 1) {
                CustomPanelAPI row = createRow();
                addButton(row, getString(filter.orBetweenGroups ? "filterOr" : "filterAnd"), OR_WIDTH, 0f, ROW_PAD, true,
                          () -> filter.orBetweenGroups = !filter.orBetweenGroups);
                addText(row, getString("filterBetweenGroups"), 750f, OR_WIDTH + 2f * GAP, ROW_PAD, Alignment.LMID, Misc.getGrayColor());
                list.addCustom(row, 0f);
            }
            for (Rule rule : group.rules) {
                CustomPanelAPI row = createRow();
                addRule(row, filter, group, rule, number);
                list.addCustom(row, 0f);
                number++;
            }
        }
        panel.addUIElement(list).inTL(PAD, LIST_TOP);

        // below the rules
        y = LIST_TOP + LIST_HEIGHT + GAP;
        addButton(panel, getString("filterAddRule"), 130f, PAD, y, true, () -> addNewRule(filter, false));
        addButton(panel, getString("filterAddGroup"), 130f, PAD + 130f + GAP, y, !filter.groups.isEmpty(), () -> addNewRule(filter, true));
        if (tab == Type.SHIPS) {
            addText(panel, getString("filterSortBy"), 70f, PAD + 300f, y, Alignment.RMID, Misc.getTextColor());
            addButton(panel, filter.sortBy == null ? getString("filterSortDefault") : filter.sortBy.name, STAT_WIDTH, PAD + 380f, y, true,
                      () -> pickStat(getString("filterSortBy"), true, stat -> filter.sortBy = stat));
            addButton(panel, getString(filter.highestFirst ? "filterHighestFirst" : "filterLowestFirst"), 130f, PAD + 380f + STAT_WIDTH + GAP, y,
                      filter.sortBy != null, () -> filter.highestFirst = !filter.highestFirst);
            addCheckbox(panel, getString("filterUseShips"), isUsed(), 140f, WIDTH - PAD - 140f, y, () -> setUsed(!isUsed()));
        } else {
            if (tab != Type.HULLMODS) {
                addCheckbox(panel, getString("filterShowRestricted"), filter.showRestricted, 200f, PAD + 300f, y,
                            () -> filter.showRestricted = !filter.showRestricted);
            }
            addCheckbox(panel, getString("filterUse"), isUsed(), 200f, PAD + 300f + 200f + GAP, y, () -> setUsed(!isUsed()));
        }

        TooltipMakerAPI count = panel.createUIElement(560f, 45f, false);
        countLabel = count.addPara("", 0f);
        panel.addUIElement(count).inBL(PAD, 3f);
        updateCount();
    }

    private CustomPanelAPI createRow() {
        return panel.createCustomPanel(INNER_WIDTH - SCROLLBAR_WIDTH, ROW_HEIGHT, new RowPlugin());
    }

    private void addNewRule(final SCVE_CustomFilter filter, final boolean inNewGroup) {
        pickStat(getString("filterPickStat"), false, stat -> {
            Rule rule = new Rule(stat);
            filter.add(rule, inNewGroup);
            rulesScroll = Float.MAX_VALUE; // to the new rule
            setUsed(true);
            if (rule.operator.isPicked()) {
                pickValues(rule);
            }
        });
    }

    private void addRule(CustomPanelAPI row, final SCVE_CustomFilter filter, final Group group, final Rule rule, int number) {
        float x = 0f, y = ROW_PAD;
        addText(row, String.valueOf(number), NUMBER_WIDTH, x, y, Alignment.LMID, Misc.getGrayColor());
        x += NUMBER_WIDTH;
        if (rule != group.rules.get(0)) {
            addButton(row, getString(group.or ? "filterOr" : "filterAnd"), OR_WIDTH, x, y, true, () -> group.or = !group.or);
        }
        x += OR_WIDTH + GAP;
        addButton(row, rule.stat.name, STAT_WIDTH, x, y, true, () -> pickStat(getString("filterPickStat"), false, stat -> {
            Rule newRule = new Rule(stat);
            filter.replace(rule, newRule);
            if (newRule.operator.isPicked()) {
                pickValues(newRule);
            }
        }));
        x += STAT_WIDTH + GAP;
        addButton(row, rule.operator.text, OPERATOR_WIDTH, x, y, true, () -> pickOperator(rule));
        x += OPERATOR_WIDTH + GAP;
        if (rule.operator.isPicked()) {
            String text = rule.picked.isEmpty() ? getString("filterPickValue") : String.join(", ", rule.picked);
            addButton(row, text, VALUE_WIDTH, x, y, true, () -> pickValues(rule));
        } else {
            addTextField(row, rule.text, VALUE_WIDTH, x, y, text -> rule.text = text);
        }
        x += VALUE_WIDTH + GAP;
        if (rule.stat.kind == Kind.NUMBER) {
            float[] range = SCVE_FilterStats.getRange(tab, rule.stat);
            if (range != null) {
                String text = Misc.getRoundedValueMaxOneAfterDecimal(range[0]) + " - " + Misc.getRoundedValueMaxOneAfterDecimal(range[1]);
                addText(row, text, RANGE_WIDTH - 10f, x, y, Alignment.LMID, Misc.getGrayColor());
            }
        }
        x += RANGE_WIDTH;
        boolean isAlone = group.rules.size() == 1;
        addButton(row, getString("filterUp"), UP_WIDTH, x, y, !(isAlone && group == filter.groups.get(0)), () -> filter.move(rule, true));
        x += UP_WIDTH + GAP;
        addButton(row, getString("filterDown"), DOWN_WIDTH, x, y, !(isAlone && group == filter.groups.get(filter.groups.size() - 1)), () -> filter.move(rule, false));
        x += DOWN_WIDTH + GAP;
        addButton(row, "X", REMOVE_WIDTH, x, y, true, () -> filter.remove(rule));
    }

    private void selectOther(int steps) {
        filters.get(tab).move(steps);
        rulesScroll = 0f;
    }

    private boolean isUsed() {
        if (tab == Type.SHIPS) {
            return source.kind == SCVE_ShipSource.Kind.CUSTOM;
        }
        return (tab == Type.HULLMODS ? hullModFilter : weaponWingFilter) == SCVE_FilterUtils.CUSTOM_FILTER;
    }

    private void setUsed(boolean used) {
        if (tab == Type.HULLMODS) {
            hullModFilter = used ? SCVE_FilterUtils.CUSTOM_FILTER : 0;
        } else if (tab == Type.SHIPS) {
            source = SCVE_ShipSource.of(used ? SCVE_ShipSource.Kind.CUSTOM : SCVE_ShipSource.Kind.VANILLA);
        } else {
            weaponWingFilter = used ? SCVE_FilterUtils.CUSTOM_FILTER : 2;
        }
    }

    private void updateCount() {
        SCVE_CustomFilter filter = getFilter();
        int ignored = filter.getRules().size() - filter.getValidRules().size();
        String text = String.format(getString("filterCount" + tab.name()), filter.getMatchingIds().size());
        if (ignored > 0) {
            text += " " + String.format(getString("filterIgnored"), ignored);
        }
        countLabel.setText(text);
        countLabel.setColor(ignored > 0 ? Misc.getNegativeHighlightColor() : Misc.getHighlightColor());
    }

    private void apply() {
        boolean saved = SCVE_CustomFilter.save(filters);
        SCVE_FilterUtils.shipFilter = shipFilter;
        SCVE_FilterUtils.weaponWingFilter = weaponWingFilter;
        SCVE_FilterUtils.hullModFilter = hullModFilter;
        if (!inRefit) {
            SCVE_ShipSource.select(source);
        }
        closing = true;
        afterApply.run();
        if (!saved) {
            SCVE_Message.show(getString("filterSaveFailed"), Misc.getNegativeHighlightColor());
        }
    }

    // PICKING FROM A LIST

    private void pickStat(String title, final boolean forSorting, final Consumer<Stat> onPick) {
        final Map<String, Stat> stats = SCVE_FilterStats.getStats(tab);
        final String usualOrder = getString("filterSortDefault");
        List<String> names = new ArrayList<>();
        if (forSorting) {
            names.add(usualOrder);
        }
        for (Stat stat : stats.values()) {
            if (!forSorting || stat.kind != Kind.LIST) {
                names.add(stat.name);
            }
        }
        openPicker(new Picker(title, names, null, name -> onPick.accept(stats.get(name))));
    }

    private void pickOperator(final Rule rule) {
        List<String> texts = new ArrayList<>();
        for (Operator operator : Operator.getAll(rule.stat.kind)) {
            texts.add(operator.text);
        }
        openPicker(new Picker(rule.stat.name, texts, null, text -> {
            for (Operator operator : Operator.getAll(rule.stat.kind)) {
                if (operator.text.equals(text)) {
                    rule.operator = operator;
                }
            }
        }));
    }

    private void pickValues(final Rule rule) {
        List<String> options = SCVE_FilterStats.getAllValues(tab, rule.stat);
        for (String option : rule.picked) { // for example from a mod that's off
            if (!options.contains(option)) {
                options.add(option);
            }
        }
        openPicker(new Picker(rule.stat.name + " " + rule.operator.text, options, rule.picked, option -> {
            if (!rule.picked.remove(option)) {
                rule.picked.add(option);
            }
        }));
    }

    private void openPicker(Picker newPicker) {
        picker = newPicker;
    }

    private void createPicker() {
        final Picker current = picker;
        addTitle(current.title);
        float listTop = 45f, listHeight = HEIGHT - listTop - BUTTON_HEIGHT - 3f * PAD;
        int count = Math.min(MAX_PICKER_OPTIONS, current.options.size());
        // fills the left column first
        int rows = (count + PICKER_COLUMNS - 1) / PICKER_COLUMNS;
        float columnWidth = (INNER_WIDTH - SCROLLBAR_WIDTH - (PICKER_COLUMNS - 1) * GAP) / PICKER_COLUMNS;
        list = panel.createUIElement(INNER_WIDTH, listHeight, rows * ROW_HEIGHT > listHeight);
        for (int i = 0; i < rows; i++) {
            CustomPanelAPI row = panel.createCustomPanel(INNER_WIDTH - SCROLLBAR_WIDTH, ROW_HEIGHT, new RowPlugin());
            for (int column = 0; column < PICKER_COLUMNS && i + column * rows < count; column++) {
                final String option = current.options.get(i + column * rows);
                float x = column * (columnWidth + GAP);
                if (current.picked == null) {
                    addButton(row, option, columnWidth, x, 0f, true, () -> {
                        picker = null;
                        current.onPick.accept(option); // can open the next picker
                    });
                } else {
                    addCheckbox(row, option, current.picked.contains(option), columnWidth, x, 0f, () -> current.onPick.accept(option));
                }
            }
            list.addCustom(row, 0f);
        }
        panel.addUIElement(list).inTL(PAD, listTop);
        addButton(panel, getString(current.picked == null ? "filterBack" : "filterDone"), 130f, WIDTH - PAD - 130f,
                  HEIGHT - PAD - BUTTON_HEIGHT, true, this::closePicker);
    }

    private void closePicker() {
        picker = null;
    }

    // UI PARTS

    private void addTitle(String text) {
        TooltipMakerAPI title = panel.createUIElement(INNER_WIDTH, 30f, false);
        title.setTitleOrbitronLarge();
        title.addTitle(text);
        panel.addUIElement(title).inTL(PAD, PAD);
    }

    private static void addButton(CustomPanelAPI target, String text, float width, float x, float y, boolean enabled, Runnable onClick) {
        TooltipMakerAPI element = target.createUIElement(width, BUTTON_HEIGHT, false);
        element.addButton(element.shortenString(text, Math.max(0.8f * width, width - 30f)), onClick, width, BUTTON_HEIGHT, 0f).setEnabled(enabled);
        target.addUIElement(element).inTL(x - 5f, y); // elements put their contents 5 to the right
    }

    private static void addCheckbox(CustomPanelAPI target, String text, boolean checked, float width, float x, float y, Runnable onClick) {
        TooltipMakerAPI element = target.createUIElement(width, BUTTON_HEIGHT, false);
        element.addAreaCheckbox(element.shortenString(text, Math.max(0.8f * width, width - 30f)), onClick,
                                Misc.getBasePlayerColor(), Misc.getDarkPlayerColor(), Misc.getBrightPlayerColor(),
                                width, BUTTON_HEIGHT, 0f).setChecked(checked);
        target.addUIElement(element).inTL(x - 5f, y);
    }

    private static void addText(CustomPanelAPI target, String text, float width, float x, float y, Alignment alignment, Color color) {
        TooltipMakerAPI element = target.createUIElement(width, BUTTON_HEIGHT, false);
        element.addPara(text, color, 5f).setAlignment(alignment);
        target.addUIElement(element).inTL(x - 5f, y);
    }

    private TextFieldAPI addTextField(CustomPanelAPI target, String text, float width, float x, float y, Consumer<String> onChange) {
        TooltipMakerAPI element = target.createUIElement(width, BUTTON_HEIGHT, false);
        TextFieldAPI field = element.addTextField(width, 0f);
        field.setText(text);
        field.setUndoOnEscape(false);
        target.addUIElement(element).inTL(x - 5f, y);
        textFields.put(field, onChange);
        lastTexts.put(field, text);
        return field;
    }

    private void readTextFields() {
        boolean changed = false;
        for (Map.Entry<TextFieldAPI, Consumer<String>> entry : textFields.entrySet()) {
            String text = entry.getKey().getText();
            if (!text.equals(lastTexts.get(entry.getKey()))) {
                lastTexts.put(entry.getKey(), text);
                entry.getValue().accept(text);
                changed = true;
            }
        }
        if (changed && countLabel != null) {
            updateCount();
        }
    }

    @Override
    public void buttonPressed(Object buttonId) {
        if (closing || needsRebuild || !(buttonId instanceof Runnable)) {
            return;
        }
        readTextFields();
        if (picker == null) {
            rulesScroll = getScroll();
        }
        ((Runnable) buttonId).run();
        needsRebuild = true;
    }

    @Override
    public void advance(float amount) {
        if (closing) {
            parent.removeComponent(panel);
            open = null;
        } else if (needsRebuild) {
            rebuild();
        } else {
            readTextFields();
        }
    }

    @Override
    public void positionChanged(PositionAPI position) {
        this.position = position;
    }

    @Override
    public void renderBelow(float alphaMult) {
        if (position == null) {
            return;
        }
        float x = position.getX(), y = position.getY(), w = position.getWidth(), h = position.getHeight();
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        drawRect(0f, 0f, Global.getSettings().getScreenWidth(), Global.getSettings().getScreenHeight(), Color.BLACK, 0.6f * alphaMult);
        drawRect(x - 1f, y - 1f, w + 2f, h + 2f, Misc.getDarkPlayerColor(), alphaMult);
        drawRect(x, y, w, h, Color.BLACK, alphaMult);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
    }

    // the window's own buttons and text fields get the events first. Nothing goes through to the screen behind it
    @Override
    public void processInput(List<InputEventAPI> events) {
        for (InputEventAPI event : events) {
            if (event.isConsumed()) {
                continue;
            }
            if (event.isKeyDownEvent() && event.getEventValue() == Keyboard.KEY_ESCAPE && !closing) {
                if (picker == null) {
                    closing = true;
                } else {
                    closePicker();
                    needsRebuild = true;
                }
            }
            event.consume();
        }
    }

    /** Buttons report to the panel they're on, so the rows pass theirs on to the window. */
    private class RowPlugin extends BaseCustomUIPanelPlugin {
        @Override
        public void buttonPressed(Object buttonId) {
            SCVE_FilterWindow.this.buttonPressed(buttonId);
        }
    }
}
