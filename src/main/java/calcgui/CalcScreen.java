package calcgui;

import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.core.BlockPos;
import com.mojang.blaze3d.platform.InputConstants;

import java.util.*;

public class CalcScreen extends Screen {
    // icon == null means "use the calculator picture"
    record Tab(String name, Item icon, String help, List<Tool> tools) {}
    // Field spec: "Label" required, "Label?" optional, "Label=a,b" choice button
    record Tool(String name, String command, String... fields) {}
    record Row(Item item, long amount, boolean smelt, Recipes.Source source) {}
    record Page(int tool, Map<String, String> values, List<String> output, List<Row> rows, int scroll) {}

    private static final Identifier CALCULATOR = Identifier.fromNamespaceAndPath("calcgui", "textures/calculator.png");
    private static final String SIZE = "Stack size=64,16,1";
    private static final String POS = "x z (empty: where you stand)?";
    private static final int W = 320, TEXT = 0xFF404040;
    private static final Identifier FURNACE = Identifier.withDefaultNamespace("textures/block/furnace_front_on.png");
    private static final List<String> BARTER = List.of("soul_speed_book", "soul_speed_boots", "splash_fire_potion",
            "fire_potion", "iron_nugget", "ender_pearl", "string", "nether_quartz", "obsidian", "crying_obsidian",
            "fire_charge", "leather", "soul_sand", "nether_brick", "spectral_arrow", "gravel", "blackstone");
    private static final List<String> CONTAINERS = List.of("chest", "double_chest", "barrel", "shulker_box",
            "trapped_chest", "dropper", "dispenser", "hopper", "hopper_minecart", "furnace", "blast_furnace",
            "smoker", "brewing_stand");

    private static final List<Tab> TABS = List.of(
        new Tab("Math", null, """
            For quick sums. s means one stack (64).
            Calculate: 5s+3 gives 323
            Random: max 100 picks a number up to 100
            Random range: min 5, max 10
            Rates: items you got and seconds you waited. 500 in 60 gives 30,000 per hour
            Variables: words you can type in sums, like sb or dub""", List.of(
            new Tool("Calculate", "{0}", "Sum (like 5s+3)"),
            new Tool("Random", "random {0}", "Max"),
            new Tool("Random range", "random minmax \"{0}\" {1}", "Min", "Max"),
            new Tool("Rates", "rates \"{0}\" {1}", "Items", "Seconds"),
            new Tool("Variables", "variables"))),
        new Tab("Convert", Items.SHULKER_BOX, """
            Swaps between items, stacks and shulker boxes.
            Click Stack size for 16 (pearls) or 1 (tools).
            Item > Stack: 200 gives 3 stacks and 8 items
            Stack > Item: 5 gives 320
            Item > Shulker: how many boxes your items fill
            Shulker > Item: 2 boxes gives 3,456""", List.of(
            new Tool("Item > Stack", "itemtostack {1} {0}", "Items", SIZE),
            new Tool("Stack > Item", "stacktoitem {1} {0}", "Stacks", SIZE),
            new Tool("Item > Shulker", "itemtosb {1} {0}", "Items", SIZE),
            new Tool("Shulker > Item", "sbtoitem {1} {0}", "Shulker boxes", SIZE))),
        new Tab("Farms", Items.CHEST, """
            For building farms and storage.
            Storage: 100000 items per hour needs 12 sorters. Leave hopper speed empty for normal
            Allay storage: allays needed for unstackable items. 10000 per hour needs 9
            Gold > Item: what you should get from bartering, like 64 gold for ender pearl
            Item > Gold: gold needed, like 16 ender pearl""", List.of(
            new Tool("Storage", "storage {1} {0}", "Items per hour", "Hopper speed?"),
            new Tool("Allay storage", "allaystorage {0}", "Items per hour"),
            new Tool("Gold > Item", "barter toitem \"{0}\" {1}", "Gold", "Item (like ender pearl)"),
            new Tool("Item > Gold", "barter togold \"{0}\" {1}", "Items", "Item (like ender pearl)"))),
        new Tab("Redstone", Items.REDSTONE, """
            Timers and comparators.
            Hopper clock: type 10 to see the items for a 10 second clock
            Repeaters: type 3 to see the repeaters for a 3 second delay
            Signal > Items: what to put in a container for a signal. Try chest and 7""", List.of(
            new Tool("Hopper clock", "secondstohopperclock {0}", "Seconds"),
            new Tool("Repeaters", "secondstorepeater {0}", "Seconds"),
            new Tool("Signal > Items", "signaltoitems {0} {1}", "Container (like chest)", "Signal"))),
        new Tab("Travel", Items.LODESTONE, """
            For portals and long trips. No height needed: x z
            To Nether: 800 -240 gives x 100, z -30
            To Overworld: the other way around
            Distance: 2D takes x z, 3D takes x y z
            My pos fills in where you stand.""", List.of(
            new Tool("To Nether", "nether {0}", POS),
            new Tool("To Overworld", "overworld {0}", POS),
            new Tool("Distance", "dist {0} {1} {2}", "Mode=2D,3D", "From", "To"))),
        new Tab("Craft", Items.CRAFTING_TABLE, """
            Shows what you need to craft something.
            Uses the normal game recipes, nothing to unlock.
            Click a material to open its recipe, Esc goes back.
            Recipe cost: hopper, 10 lists materials for 10 hoppers
            Deep recipe: use < and > to break the parts down
            From inventory: how many you can make right now""", List.of(
            new Tool("Recipe cost", "craft {0} {1}", "Item (like hopper)", "Amount"),
            new Tool("Deep recipe", "craft {0} depth {1} {2}", "Item", "Depth<>", "Amount"),
            new Tool("From inventory", "craftinv {0}", "Item"))));

    // Kept while the game is open, so reopening shows your last inputs
    private static final Map<String, String> VALUES = new HashMap<>();
    private static int tab, tool;
    private static List<String> output = new ArrayList<>();
    private static final List<String> VARIABLES = List.of(
            "s or stack = 64",
            "sb = 1728 (shulker box)",
            "dub = 3456 (double chest)",
            "add 16 or 1: sb16, dub1",
            "min = 60, hour = 3600",
            "x, y, z = where you are",
            "health = your health");
    private final List<Row> rows = new ArrayList<>();
    private final Deque<Page> history = new ArrayDeque<>();
    private boolean help;
    private int left, top, scroll, H;

    public CalcScreen() {
        super(Component.literal("CalcMod GUI"));
    }

    private Tool current() {
        return TABS.get(tab).tools().get(tool);
    }

    private String key(int i) {
        return tab + ":" + tool + ":" + i;
    }

    private void clearResult() {
        output = new ArrayList<>();
        rows.clear();
    }

    private void error(String message) {
        clearResult();
        output.add("§c" + message);
    }

    private String label(int i) {
        String label = current().fields()[i].split("=")[0].replace("?", "").replace("<>", "");
        if (current().command().startsWith("dist") && i > 0) label += threeD() ? " x y z" : " x z";
        return label;
    }

    private boolean threeD() {
        return "3D".equals(VALUES.get(key(0)));
    }

    private int buttonsY() {
        return top + 22 + current().fields().length * 28;
    }

    private int boxLeft() {
        return left + 109;
    }

    private int boxTop() {
        return current().fields().length == 0 ? top + 20 : buttonsY() + 24;
    }

    private void reload() {
        scroll = 0;
        rebuildWidgets();
    }

    @Override
    protected void init() {
        left = width / 2 - W / 2;
        H = Math.max(206, Math.min(250, height - 34));
        top = (height - H - 28) / 2 + 28;

        addRenderableWidget(Button.builder(Component.literal(help ? "x" : "?"), b -> {
            help = !help;
            reload();
        }).bounds(left + W - 23, top + 4, 16, 16).build());
        if (help) return;

        addRenderableWidget(Button.builder(Component.literal("Clear"), b -> {
            VALUES.clear();
            history.clear();
            clearResult();
            reload();
        }).bounds(left + 7, top + H - 26, 96, 20).build());

        List<Tool> tools = TABS.get(tab).tools();
        for (int i = 0; i < tools.size(); i++) {
            int index = i;
            addRenderableWidget(Button.builder(Component.literal(tools.get(i).name()), b -> {
                tool = index;
                clearResult();
                history.clear();
                reload();
            }).bounds(left + 7, top + 20 + i * 22, 96, 20).build());
        }

        String[] fields = current().fields();
        if (current().command().equals("variables")) output = new ArrayList<>(VARIABLES);
        for (int i = 0; i < fields.length; i++) {
            String id = key(i);
            int y = top + 30 + i * 28;
            if (fields[i].endsWith("<>")) {
                VALUES.putIfAbsent(id, "1");
                addRenderableWidget(Button.builder(Component.literal("<"), b -> step(id, -1))
                        .bounds(left + 109, y - 1, 20, 18).build());
                addRenderableWidget(Button.builder(Component.literal(">"), b -> step(id, 1))
                        .bounds(left + 169, y - 1, 20, 18).build());
            } else if (fields[i].contains("=")) {
                String[] choices = fields[i].split("=")[1].split(",");
                VALUES.putIfAbsent(id, choices[0]);
                addRenderableWidget(Button.builder(Component.literal(VALUES.get(id)), b -> {
                    int next = (Arrays.asList(choices).indexOf(VALUES.get(id)) + 1) % choices.length;
                    VALUES.put(id, choices[next]);
                    clearResult();
                    reload();
                }).bounds(left + 109, y - 1, 204, 18).build());
            } else {
                boolean from = fields[i].equals("From");
                String text = fields[i];
                boolean searchable = isItem(text);
                EditBox field = new EditBox(font, left + 109, y, from ? 154 : searchable ? 184 : 204, 16, Component.literal(fields[i]));
                field.setMaxLength(256);
                field.setValue(VALUES.getOrDefault(id, ""));
                field.setResponder(s -> VALUES.put(id, s));
                addRenderableWidget(field);
                if (searchable) {
                    addRenderableWidget(Button.builder(Component.empty(), b -> minecraft.gui.setScreen(new SearchScreen(this,
                            entries(text), name -> VALUES.put(id, name)))).bounds(left + 295, y - 1, 18, 18).build());
                }
                if (from) {
                    addRenderableWidget(Button.builder(Component.literal("My pos"), b -> {
                        BlockPos p = minecraft.player.blockPosition();
                        field.setValue(threeD() ? p.getX() + " " + p.getY() + " " + p.getZ() : p.getX() + " " + p.getZ());
                    }).bounds(left + 267, y - 1, 46, 18).build());
                }
            }
        }

        if (fields.length == 0) return;
        addRenderableWidget(Button.builder(Component.literal("Calculate"), b -> calculate())
                .bounds(left + 109, buttonsY(), 100, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Copy"), b -> minecraft.keyboardHandler.setClipboard(
                String.join("\n", output).replaceAll("§.", "").trim()))
                .bounds(left + 213, buttonsY(), 100, 20).build());
    }

    // The < and > arrows: change the depth and calculate right away
    private void step(String id, int by) {
        int depth = Math.max(1, Math.min(10, Integer.parseInt(VALUES.get(id)) + by));
        VALUES.put(id, String.valueOf(depth));
        if (!VALUES.getOrDefault(key(0), "").isBlank() && !VALUES.getOrDefault(key(2), "").isBlank()) calculate();
    }

    /** Turns "145 145" into the x y z that CalcMod wants. Returns null if it can't. */
    private static String position(String value, boolean threeD) {
        String[] parts = value.split("[\\s,]+");
        if (parts.length != 3 && (threeD || parts.length != 2)) return null;
        String[] xyz = {parts[0], "0", parts[parts.length - 1]};
        if (threeD) xyz[1] = parts[1];
        for (int i = 0; i < 3; i++) {
            if (xyz[i].startsWith("~")) continue;
            try {
                xyz[i] = String.valueOf((long) Math.floor(Double.parseDouble(xyz[i])));
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return String.join(" ", xyz);
    }

    /** Lets people type s for a stack: 5s becomes (5*stack). */
    private static String stacks(String value) {
        return value.replaceAll("\\)\\s*[sS](?![A-Za-z0-9_(])", ")*stack")
                .replaceAll("(?<![A-Za-z0-9_.])(\\d+(?:\\.\\d+)?)\\s*[sS](?![A-Za-z0-9_(])", "($1*stack)")
                .replaceAll("(?<![A-Za-z0-9_.])[sS](?![A-Za-z0-9_(])", "stack");
    }

    private void calculate() {
        scroll = 0;
        String command = current().command();
        String[] fields = current().fields();
        if (command.startsWith("craft")) {
            craft();
            return;
        }
        for (int i = 0; i < fields.length; i++) {
            String value = VALUES.getOrDefault(key(i), "").trim();
            if (value.isEmpty() && !fields[i].endsWith("?")) {
                error("Fill in: " + label(i));
                return;
            }
            boolean spot = fields[i].equals(POS) || fields[i].equals("From") || fields[i].equals("To");
            // Default choices are not typed into the command
            if (fields[i].equals(SIZE)) value = value.equals("64") ? "" : value + "s";
            else if (value.equals("2D")) value = "";
            else if (value.equals("3D")) value = "3d";
            else if (spot && !value.isEmpty()) {
                boolean tall = !fields[i].equals(POS) && threeD();
                value = position(value, tall);
                if (value == null) {
                    error(tall ? "Type it like: 145 64 145" : "Type it like: 145 145");
                    return;
                }
            } else if (isItem(fields[i])) {
                value = value.toLowerCase(Locale.ROOT).replaceAll("\\s+", "_");
            } else value = stacks(value);
            command = command.replace("{" + i + "}", value);
        }
        clearResult();
        for (Component text : CalcGui.run(command.replaceAll(" +", " "))) {
            String result = text.getString()
                    .replaceAll("(§.)?\\[Click to Copy\\](§.)?", "")
                    .replaceAll("\\((\\d+(?:\\.\\d+)?)\\*stack\\)", "$1s");
            for (String line : result.split("\n")) output.add(arrow(line));
        }
    }

    // Lines without = get an arrow before the answer
    private static String arrow(String line) {
        int colon = line.lastIndexOf(": ");
        if (line.contains("=") || line.startsWith("§c") || colon < 0) return line;
        return line.substring(0, colon) + " -----> " + line.substring(colon + 2);
    }

    private static boolean isItem(String field) {
        return field.equals("Item") || field.startsWith("Item (") || field.startsWith("Container");
    }

    private List<SearchScreen.Entry> entries(String field) {
        List<String> ids = field.startsWith("Container") ? CONTAINERS
                : current().command().startsWith("barter") ? BARTER
                : List.copyOf(Recipes.all().keySet());
        return ids.stream().map(id -> new SearchScreen.Entry(id, Recipes.item(switch (id) {
            case "soul_speed_book" -> "enchanted_book";
            case "soul_speed_boots" -> "iron_boots";
            case "splash_fire_potion" -> "splash_potion";
            case "fire_potion" -> "potion";
            case "nether_quartz" -> "quartz";
            case "double_chest" -> "chest";
            default -> id;
        }))).toList();
    }

    // Craft tab: own math with the game's recipes
    private void craft() {
        clearResult();
        String[] fields = current().fields();
        String id = VALUES.getOrDefault(key(0), "").trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", "_");
        if (id.isEmpty()) {
            error("Fill in: Item");
            return;
        }
        id = id.replace("minecraft:", "");
        // only ask the game about names it can read; unknown ones come back as air
        Item target = id.matches("[a-z0-9_]+") ? Recipes.item(id) : null;
        if (target == null || !BuiltInRegistries.ITEM.getKey(target).getPath().equals(id)) {
            error("No item called " + id.replace('_', ' ') + ". Try the search button.");
            return;
        }
        if (Recipes.all().isEmpty()) {
            error("Could not read the game's recipes. Check latest.log");
            return;
        }
        String name = new ItemStack(target).getHoverName().getString();
        Recipes.Recipe recipe = Recipes.all().get(id);
        if (recipe == null) {
            output.add(name + " can't be crafted");
            rows.add(new Row(target, 1, false, Recipes.source(id)));
            return;
        }
        if (current().command().startsWith("craftinv")) {
            Map<String, Long> have = new HashMap<>();
            var inventory = minecraft.player.getInventory();
            for (int i = 0; i < inventory.getContainerSize(); i++) {
                ItemStack stack = inventory.getItem(i);
                have.merge(BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath(), (long) stack.getCount(), Long::sum);
            }
            output.add(name + " -----> you can make " + Recipes.canMake(recipe, have));
            return;
        }
        long amount = amount(VALUES.getOrDefault(key(fields.length - 1), ""));
        if (amount < 1) {
            error("Fill in: Amount");
            return;
        }
        String targetId = id;
        int depth = fields.length == 3 ? Integer.parseInt(VALUES.get(key(1))) : 1;
        output.add(name + " x" + amount + " needs:");
        Recipes.materials(targetId, amount, depth).forEach((material, count) -> {
            Recipes.Recipe own = Recipes.all().get(material);
            Item item = Recipes.item(material);
            rows.add(new Row(item, count, own != null && own.smelt(), own == null ? Recipes.source(material) : null));
            output.add(count + "x " + new ItemStack(item).getHoverName().getString());
        });
    }

    /** Reads 13, 2s or 3*5 as a number. */
    private long amount(String typed) {
        String value = stacks(typed.trim());
        try {
            if (!value.matches("\\d+")) {
                String result = CalcGui.run(value).get(0).getString().replaceAll("§.|,|\\[Click to Copy\\]", "");
                value = result.substring(result.lastIndexOf('=') + 1).trim();
            }
            return (long) Math.ceil(Double.parseDouble(value));
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private Row rowAt(double x, double y) {
        if (help) return null;
        for (int i = scroll; i < rows.size() && rowY(i) + 16 <= top + H - 7; i++) {
            if (x >= left + 111 && x < left + 311 && y >= rowY(i) && y < rowY(i) + 17) return rows.get(i);
        }
        return null;
    }

    private int rowY(int i) {
        return boxTop() + 15 + (i - scroll) * 18;
    }

    // Opens a material's own recipe; Esc comes back
    private void open(Row row) {
        history.push(new Page(tool, new HashMap<>(VALUES), output, List.copyOf(rows), scroll));
        tool = 0;
        String id = BuiltInRegistries.ITEM.getKey(row.item()).toString().replace("minecraft:", "");
        VALUES.put(key(0), id.replace('_', ' '));
        VALUES.put(key(1), String.valueOf(row.amount()));
        clearResult();
        reload();
    }

    private void back() {
        Page page = history.pop();
        tool = page.tool();
        VALUES.clear();
        VALUES.putAll(page.values());
        output = page.output();
        rows.clear();
        rows.addAll(page.rows());
        reload();
        scroll = page.scroll();
    }

    @Override
    public boolean keyPressed(KeyEvent input) {
        if (input.isEscape() && !history.isEmpty()) {
            back();
            return true;
        }
        if (!help && input.isConfirmation()) {
            calculate();
            return true;
        }
        return super.keyPressed(input);
    }

    private int tabAt(double x, double y) {
        for (int i = 0; i < TABS.size(); i++) {
            if (x >= left + i * 27 && x < left + i * 27 + 26 && y >= top - 28 && y < top) return i;
        }
        return -1;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        int clicked = tabAt(click.x(), click.y());
        if (click.button() == InputConstants.MOUSE_BUTTON_LEFT && clicked >= 0) {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
            tab = clicked;
            tool = 0;
            help = false;
            clearResult();
                history.clear();
            reload();
            return true;
        }
        Row row = click.button() == InputConstants.MOUSE_BUTTON_LEFT ? rowAt(click.x(), click.y()) : null;
        if (row != null && row.source() == null) {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
            open(row);
            return true;
        }
        return super.mouseClicked(click, doubled);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        scroll = Math.max(0, scroll - (int) Math.signum(vertical));
        return true;
    }

    // Same tab pictures as the creative inventory, so resource packs change them too
    private void drawTab(GuiGraphicsExtractor context, int i) {
        String state = i == tab ? "selected" : "unselected";
        Identifier sprite = Identifier.withDefaultNamespace("container/creative_inventory/tab_top_" + state + "_" + (i + 1));
        int x = left + i * 27;
        context.blitSprite(GuiPipeline.TEXTURED, sprite, x, top - 28, 26, 32);
        Item icon = TABS.get(i).icon();
        if (icon == null) {
            context.blit(GuiPipeline.TEXTURED, CALCULATOR, x + 5, top - 19, 0, 0, 16, 16, 32, 32, 32, 32);
        } else {
            context.item(new ItemStack(icon), x + 5, top - 19);
        }
    }

    static void drawWindow(GuiGraphicsExtractor context, int x, int y, int w, int h) {
        int r = x + w, b = y + h;
        context.fill(x + 1, y + 2, r - 1, b - 2, 0xFFC6C6C6);
        context.fill(x + 2, y + 1, r - 2, b - 1, 0xFFC6C6C6);
        context.fill(x + 2, y, r - 2, y + 1, 0xFF000000);
        context.fill(x + 2, b - 1, r - 2, b, 0xFF000000);
        context.fill(x, y + 2, x + 1, b - 2, 0xFF000000);
        context.fill(r - 1, y + 2, r, b - 2, 0xFF000000);
        context.fill(x + 1, y + 1, x + 2, y + 2, 0xFF000000);
        context.fill(r - 2, y + 1, r - 1, y + 2, 0xFF000000);
        context.fill(x + 1, b - 2, x + 2, b - 1, 0xFF000000);
        context.fill(r - 2, b - 2, r - 1, b - 1, 0xFF000000);
        context.fill(x + 2, y + 1, r - 3, y + 3, 0xFFFFFFFF);
        context.fill(x + 1, y + 2, x + 3, b - 3, 0xFFFFFFFF);
        context.fill(x + 3, b - 3, r - 2, b - 1, 0xFF555555);
        context.fill(r - 3, y + 3, r - 1, b - 2, 0xFF555555);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor context) {
        super.extractBackground(context);
        for (int i = 0; i < TABS.size(); i++) if (i != tab) drawTab(context, i);
        drawWindow(context, left, top, W, H);
        drawTab(context, tab);
        if (!help && !output.isEmpty()) {
            // sunken result box, only when there is something to show
            context.fill(boxLeft(), boxTop(), left + W - 7, top + H - 6, 0xFFFFFFFF);
            context.fill(boxLeft(), boxTop(), left + W - 8, top + H - 7, 0xFF373737);
            context.fill(boxLeft() + 1, boxTop() + 1, left + W - 8, top + H - 7, 0xFF212121);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context) {
        super.extractRenderState(context);
        int mouseX = context.mouseX(), mouseY = context.mouseY();
        Tab selected = TABS.get(tab);
        context.text(font, selected.name(), left + 8, top + 8, TEXT, false);

        if (!history.isEmpty()) context.text(font, "Esc: back", left + 232, top + 8, TEXT, false);

        if (help) {
            drawLines(context, List.of(selected.help().split("\n")), left + 11, top + 24, W - 22, top + H - 14, TEXT, false);
        } else {
            String[] fields = current().fields();
            for (int i = 0; i < fields.length; i++) {
                context.text(font, label(i), left + 109, top + 20 + i * 28, TEXT, false);
                if (fields[i].endsWith("<>")) {
                    context.text(font, VALUES.get(key(i)), left + 146, top + 34 + i * 28, TEXT, false);
                }
            }
            if (rows.isEmpty()) {
                drawLines(context, output, boxLeft() + 4, boxTop() + 4, left + W - 15 - boxLeft(), top + H - 17, 0xFFFFFFFF, true);
            } else {
                drawRows(context, mouseX, mouseY);
            }
        }

        if (!help) {
            int y = top + 20 + tool * 22;
            context.fill(left + 7, y, left + 103, y + 1, 0xFFFFFFFF);
            context.fill(left + 7, y + 19, left + 103, y + 20, 0xFFFFFFFF);
            context.fill(left + 7, y, left + 8, y + 20, 0xFFFFFFFF);
            context.fill(left + 102, y, left + 103, y + 20, 0xFFFFFFFF);
            String[] fields = current().fields();
            for (int i = 0; i < fields.length; i++) {
                if (isItem(fields[i])) drawMagnifier(context, left + 299, top + 33 + i * 28);
            }
        }

        int hovered = tabAt(mouseX, mouseY);
        if (hovered >= 0) context.setTooltipForNextFrame(font, Component.literal(TABS.get(hovered).name()), mouseX, mouseY);
    }

    private static void drawMagnifier(GuiGraphicsExtractor context, int x, int y) {
        int white = 0xFFFFFFFF;
        context.fill(x + 1, y, x + 5, y + 1, white);
        context.fill(x + 1, y + 5, x + 5, y + 6, white);
        context.fill(x, y + 1, x + 1, y + 5, white);
        context.fill(x + 5, y + 1, x + 6, y + 5, white);
        for (int i = 5; i < 9; i++) context.fill(x + i, y + i, x + i + 2, y + i + 1, white);
    }

    private void drawRows(GuiGraphicsExtractor context, int mouseX, int mouseY) {
        scroll = Math.min(scroll, Math.max(0, rows.size() - 1));
        String title = output.get(0);
        context.text(font, font.plainSubstrByWidth(title, 196), left + 113, boxTop() + 4, 0xFFFFFFFF, true);
        Row hovered = rowAt(mouseX, mouseY);
        for (int i = scroll; i < rows.size() && rowY(i) + 16 <= top + H - 7; i++) {
            Row row = rows.get(i);
            int x = left + 112, y = rowY(i);
            if (row == hovered) context.fill(x - 1, y, left + 311, y + 17, 0x40FFFFFF);
            context.item(new ItemStack(row.item()), x, y);
            String text = row.amount() + "x " + new ItemStack(row.item()).getHoverName().getString();
            context.text(font, font.plainSubstrByWidth(text, 140), x + 20, y + 4, 0xFFFFFFFF, true);
            if (row.smelt()) {
                context.blit(GuiPipeline.TEXTURED, FURNACE, left + 292, y, 0, 0, 16, 16, 16, 16);
            }
            if (row.source() != null) {
                context.item(new ItemStack(Recipes.item(row.source().tool())), left + 292, y);
            }
        }
        // one thing that can't be crafted: say how to get it
        if (rows.size() == 1 && rows.get(0).source() != null) {
            int y = rowY(0) + 20;
            for (FormattedCharSequence line : font.split(Component.literal(rows.get(0).source().text()), 196)) {
                context.text(font, line, left + 113, y, 0xFFFFFFFF, true);
                y += 10;
            }
        }
        if (hovered != null) {
            int max = new ItemStack(hovered.item()).getMaxStackSize();
            List<Component> tip = new ArrayList<>();
            tip.add(new ItemStack(hovered.item()).getHoverName());
            tip.add(Component.literal("Stacks: " + hovered.amount() / max + ", Items: " + hovered.amount() % max));
            if (hovered.smelt()) tip.add(Component.literal("§6Smelt it in a furnace first"));
            tip.add(Component.literal("§7" + (hovered.source() == null ? "Click for its recipe" : hovered.source().text())));
            context.setComponentTooltipForNextFrame(font, tip, mouseX, mouseY);
        }
    }

    // Wraps long text and skips lines the player has scrolled past
    private void drawLines(GuiGraphicsExtractor context, List<String> texts, int x, int y, int width, int maxY, int color, boolean shadow) {
        List<FormattedCharSequence> lines = new ArrayList<>();
        for (String text : texts) lines.addAll(font.split(Component.literal(text), width));
        int visible = (maxY - y) / 10 + 1;
        scroll = Math.min(scroll, Math.max(0, lines.size() - visible));
        for (int i = scroll; i < lines.size() && y <= maxY; i++, y += 10) {
            context.text(font, lines.get(i), x, y, color, shadow);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
