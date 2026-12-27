package calcgui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.item.Item;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Vanilla recipes read straight from the game files, so nothing has to be unlocked. */
final class Recipes {
    record Recipe(List<List<String>> slots, int count, boolean smelt, int rank) {}
    record Source(String tool, String text) {}

    private static final List<String> COMMON = List.of("oak_planks", "oak_log", "cobblestone", "coal", "white_wool", "iron_ingot");
    private static Map<String, Recipe> recipes;

    static Map<String, Recipe> all() {
        if (recipes != null) return recipes;
        Map<String, Recipe> found = new TreeMap<>();
        try (var files = Files.list(file("data/minecraft/recipe"))) {
            for (Path path : files.filter(f -> f.toString().endsWith(".json")).sorted().toList()) {
                try {
                    read(path, found);
                } catch (IOException | RuntimeException e) {
                    System.err.println("[calcgui] skipped recipe " + path + ": " + e);
                }
            }
        } catch (IOException | RuntimeException e) {
            System.err.println("[calcgui] could not read recipes: " + e);
        }
        return recipes = found;
    }

    private static Path file(String name) {
        return FabricLoader.getInstance().getModContainer("minecraft").orElseThrow().findPath(name)
                .orElseThrow(() -> new IllegalStateException("Missing game file " + name));
    }

    private static JsonObject json(Path path) throws IOException {
        try (Reader reader = Files.newBufferedReader(path)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    private static String clean(String id) {
        return id.replace("minecraft:", "");
    }

    private static void read(Path path, Map<String, Recipe> found) throws IOException {
        JsonObject data = json(path);
        String type = clean(data.get("type").getAsString());
        List<JsonElement> parts = new ArrayList<>();
        switch (type) {
            case "crafting_shaped" -> {
                JsonObject keys = data.getAsJsonObject("key");
                for (JsonElement row : data.getAsJsonArray("pattern"))
                    for (char c : row.getAsString().toCharArray())
                        if (c != ' ') parts.add(keys.get(String.valueOf(c)));
            }
            case "crafting_shapeless" -> data.getAsJsonArray("ingredients").forEach(parts::add);
            case "crafting_transmute" -> {
                parts.add(data.get("input"));
                parts.add(data.get("material"));
            }
            case "smelting", "stonecutting" -> parts.add(data.get("ingredient"));
            case "smithing_transform" -> {
                parts.add(data.get("template"));
                parts.add(data.get("base"));
                parts.add(data.get("addition"));
            }
            default -> {
                return;
            }
        }
        JsonObject out = data.getAsJsonObject("result");
        if (!out.has("id")) return;
        String result = clean(out.get("id").getAsString());
        int count = out.has("count") ? out.get("count").getAsInt() : 1;
        List<List<String>> slots = new ArrayList<>();
        for (JsonElement part : parts) {
            List<String> options = new ArrayList<>();
            expand(part, options);
            if (options.isEmpty()) return;
            slots.add(options);
        }
        String first = pick(slots.get(0));
        boolean single = slots.stream().allMatch(s -> pick(s).equals(first));
        boolean smelt = type.equals("smelting");
        // cutting stone back into these would make deep recipes go in circles
        if (type.equals("stonecutting") && (result.equals("cobblestone") || result.equals("cobbled_deepslate"))) return;
        // Skip "unpacking" recipes (block back into 9), or recipes would go in circles
        if (single && !smelt && count == 9 && first.endsWith("_block")) return;
        if (single && first.endsWith("_nugget") && result.endsWith("_ingot")) return;
        if (smelt && first.endsWith("_ore") && !result.endsWith("_ingot")) return; // diamonds etc. are mined
        if (result.equals("leather") || first.equals("honey_bottle")) return;

        int rank;
        String file = path.getFileName().toString();
        if (type.startsWith("crafting")) rank = file.equals(result + ".json") ? 0 : file.startsWith("dye_") ? 2 : 1;
        else if (smelt) rank = first.startsWith("raw_") ? 3 : 4;
        else rank = type.equals("smithing_transform") ? 5 : 6;
        Recipe old = found.get(result);
        if (old == null || rank < old.rank()) found.put(result, new Recipe(slots, count, smelt, rank));
    }

    private static void expand(JsonElement part, List<String> into) throws IOException {
        if (part.isJsonArray()) {
            for (JsonElement each : part.getAsJsonArray()) expand(each, into);
            return;
        }
        String id = part.isJsonObject() ? part.getAsJsonObject().get("id").getAsString() : part.getAsString();
        if (!id.startsWith("#")) {
            into.add(clean(id));
            return;
        }
        for (JsonElement value : json(file("data/minecraft/tags/item/" + clean(id.substring(1)) + ".json")).getAsJsonArray("values"))
            expand(value, into);
    }

    /** When any of several items works, use the most common one. */
    static String pick(List<String> options) {
        for (String common : COMMON) if (options.contains(common)) return common;
        return options.get(0);
    }

    static Item item(String id) {
        return BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(id));
    }

    /** Materials for amount of target, broken down depth times. */
    static Map<String, Long> materials(String target, long amount, int depth) {
        Map<String, Long> level = new LinkedHashMap<>();
        level.put(target, amount);
        for (int d = 0; d < depth; d++) {
            Map<String, Long> next = new LinkedHashMap<>();
            level.forEach((id, needed) -> {
                Recipe recipe = all().get(id);
                if (recipe == null) {
                    next.merge(id, needed, Long::sum);
                    return;
                }
                long crafts = (needed + recipe.count() - 1) / recipe.count();
                for (List<String> slot : recipe.slots()) next.merge(pick(slot), crafts, Long::sum);
            });
            level = next;
        }
        return level;
    }

    static long canMake(Recipe recipe, Map<String, Long> have) {
        Map<List<String>, Long> perCraft = new HashMap<>();
        for (List<String> slot : recipe.slots()) perCraft.merge(slot, 1L, Long::sum);
        long crafts = Long.MAX_VALUE;
        for (var entry : perCraft.entrySet()) {
            long total = entry.getKey().stream().mapToLong(id -> have.getOrDefault(id, 0L)).sum();
            crafts = Math.min(crafts, total / entry.getValue());
        }
        return crafts * recipe.count();
    }

    private static boolean is(String id, String words) {
        return id.matches(".*(" + words + ").*");
    }

    /** How to get something that has no recipe. */
    static Source source(String id) {
        if (id.startsWith("stripped_")) return new Source("iron_axe", "Use an axe on a log to strip it");
        if (is(id, "_log$|_stem$|mangrove_roots|^bamboo$")) return new Source("iron_axe", "Chop it with an axe");
        if (is(id, "leaves|vine|short_grass|fern|seagrass|dead_bush|glow_lichen|honeycomb")) return new Source("shears", "Use shears");
        if (is(id, "^(dirt|sand|red_sand|gravel|flint|clay_ball|snowball|soul_sand|soul_soil|mud|grass_block|podzol|mycelium)$"))
            return new Source("iron_shovel", "Dig it with a shovel");
        if (is(id, "_ore$|^raw_|cobble|deepslate|netherrack|end_stone|obsidian|^tuff$|calcite|basalt|blackstone|granite|diorite|andesite|^(coal|diamond|emerald|lapis_lazuli|redstone|quartz|amethyst_shard|glowstone_dust|ancient_debris|ice)$"))
            return new Source("iron_pickaxe", "Mine it with a pickaxe");
        if (is(id, "^(string|gunpowder|bone|ender_pearl|blaze_rod|breeze_rod|slime_ball|leather|feather|porkchop|beef|chicken|mutton|rabbit|rabbit_hide|rabbit_foot|spider_eye|rotten_flesh|ghast_tear|phantom_membrane|ink_sac|glow_ink_sac|shulker_shell|prismarine_shard|prismarine_crystals|nether_star)$"))
            return new Source("iron_sword", "Kill mobs that drop it");
        if (is(id, "^(wheat|carrot|potato|beetroot|sugar_cane|cactus|pumpkin|melon_slice|nether_wart|kelp|cocoa_beans|sweet_berries|egg)$|_seeds$"))
            return new Source("iron_hoe", "Farm it");
        if (is(id, "_bucket$")) return new Source("bucket", "Fill a bucket");
        if (is(id, "sapling|apple")) return new Source("oak_leaves", "Break tree leaves");
        return new Source("chest", "Loot, trading or a special way. Check the wiki");
    }

    private Recipes() {}
}
