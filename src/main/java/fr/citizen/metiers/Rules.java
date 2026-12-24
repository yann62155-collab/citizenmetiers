package fr.citizen.metiers;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.ShearsItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.TieredItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.item.ArrowItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PotionItem;
import net.minecraft.world.level.block.Block;

import java.text.Normalizer;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/** Calcule quels metiers ont le droit de produire un objet ou d'utiliser un bloc. */
public final class Rules {
    private static final TagKey<Item> C_ARMORS = tag("c:armors");
    private static final TagKey<Item> C_RAW_FISH = tag("c:foods/raw_fish");
    private static final TagKey<Item> C_COOKED_FISH = tag("c:foods/cooked_fish");

    private static final Map<Item, Set<String>> ITEM_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, Pattern> GLOBS = new ConcurrentHashMap<>();

    private static TagKey<Item> tag(String id) { return TagKey.create(Registries.ITEM, ResourceLocation.parse(id)); }

    public static void clearCache() { ITEM_CACHE.clear(); fr.citizen.metiers.api.MetiersApi.clearCache(); }

    /** Metiers autorises a produire cet objet ; ensemble vide = objet libre. */
    public static Set<String> allowedFor(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return Collections.emptySet();
        Set<String> marked = byCustomData(stack);
        if (marked != null) return marked;
        return ITEM_CACHE.computeIfAbsent(stack.getItem(), Rules::compute);
    }

    /**
     * Objets marques par un mod Citizen (custom_data) : les regles « donnees » priment sur l'objet de base
     * (ex. la sacoche de Citizen Realisme est une armure de cheval en cuir, mais c'est un sac). null = pas concerne.
     */
    private static Set<String> byCustomData(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return null;
        CompoundTag tag = data.copyTag();
        Set<String> out = null;
        for (MetiersConfig.Regle r : MetiersConfig.get().regles) {
            if (r.donnees == null || r.donnees.isEmpty() || r.metiers == null || r.metiers.isEmpty()) continue;
            for (String d : r.donnees) {
                if (d == null || d.isBlank()) continue;
                int eq = d.indexOf('=');
                String key = eq < 0 ? d : d.substring(0, eq), value = eq < 0 ? null : d.substring(eq + 1);
                if (!tag.contains(key)) continue;
                if (value != null && !value.equals(tag.getString(key))) continue;
                if (out == null) out = new LinkedHashSet<>();
                out.addAll(r.metiers);
                break;
            }
        }
        return out == null ? null : Collections.unmodifiableSet(out);
    }

    private static Set<String> compute(Item item) {
        Set<String> out = new LinkedHashSet<>();
        for (MetiersConfig.Regle r : MetiersConfig.get().regles) {
            if (r.metiers == null || r.metiers.isEmpty()) continue;
            if (ruleHits(r, item)) out.addAll(r.metiers);
        }
        MetiersConfig.RegleMod mod = modRule(BuiltInRegistries.ITEM.getKey(item).getNamespace());
        if (mod != null) out.addAll(mod.metiers);
        return out.isEmpty() ? Collections.emptySet() : Collections.unmodifiableSet(out);
    }

    /** Cette regle reserve-t-elle cet objet ? */
    public static boolean ruleHits(MetiersConfig.Regle r, Item item) {
        ItemStack stack = item.getDefaultInstance();
        String id = BuiltInRegistries.ITEM.getKey(item).toString();
        if (r.exceptions != null && matchesAny(id, r.exceptions)) return false;
        if (r.mods != null && !r.mods.isEmpty()) {
            String ns = BuiltInRegistries.ITEM.getKey(item).getNamespace();
            boolean inMod = false;
            for (String m : r.mods) if (m != null && m.equalsIgnoreCase(ns)) inMod = true;
            if (!inMod) return false;
        }
        if (r.objets != null && matchesAny(id, r.objets)) return true;
        if (r.categories != null) for (String c : r.categories) if (inCategory(c, item, stack, id)) return true;
        return false;
    }

    /** Nombre d'objets du jeu (vanilla + mods installes) reserves par cette regle. */
    public static int countItems(MetiersConfig.Regle r) {
        int n = 0;
        for (Item item : BuiltInRegistries.ITEM) if (ruleHits(r, item)) n++;
        return n;
    }

    /** Nombre de blocs du jeu correspondant a cette regle de bloc. */
    public static int countBlocks(MetiersConfig.RegleBloc r) {
        if (r.blocs == null) return 0;
        int n = 0;
        for (Block b : BuiltInRegistries.BLOCK) if (matchesAny(BuiltInRegistries.BLOCK.getKey(b).toString(), r.blocs)) n++;
        return n;
    }

    private static boolean inCategory(String cat, Item item, ItemStack stack, String id) {
        String path = id.toLowerCase(Locale.ROOT);
        switch (cat == null ? "" : cat.toLowerCase(Locale.ROOT)) {
            case "armure", "armures", "armor":
                return item instanceof ArmorItem || stack.is(C_ARMORS);
            case "nourriture", "food":
                return stack.has(DataComponents.FOOD);
            case "poisson", "fish":
                if (stack.is(ItemTags.FISHES) || stack.is(C_RAW_FISH) || stack.is(C_COOKED_FISH)) return true;
                return stack.has(DataComponents.FOOD) && (path.contains("fish") || path.contains("cod") || path.contains("salmon")
                        || path.contains("sushi") || path.contains("poisson"));
            case "arme", "armes", "weapon":
                return isWeapon(item);
            case "outil", "outils", "tool":
                return item instanceof TieredItem || item instanceof ShearsItem;
            case "arc", "arcs", "bow":
                return item instanceof BowItem;
            case "fleche", "fleches", "arrow":
                return item instanceof ArrowItem;
            case "potion", "potions":
                return item instanceof PotionItem || path.contains("potion");
            default:
                return false;
        }
    }

    /** Arme : epee, hache, trident, masse, arc, arbalete (vanilla et mods qui en derivent). */
    public static boolean isWeapon(Item item) {
        return item instanceof SwordItem || item instanceof AxeItem || item instanceof TridentItem
                || item instanceof MaceItem || item instanceof ProjectileWeaponItem;
    }

    /** Regle « mod reserve » pour ce mod (namespace), ou null. */
    public static MetiersConfig.RegleMod modRule(String namespace) {
        if (namespace == null) return null;
        for (MetiersConfig.RegleMod r : MetiersConfig.get().modsReserves) {
            if (r == null || r.mods == null || r.metiers == null || r.metiers.isEmpty()) continue;
            for (String m : r.mods) if (m != null && m.equalsIgnoreCase(namespace)) return r;
        }
        return null;
    }

    /** Nombre d'objets du jeu appartenant aux mods de cette regle. */
    public static int countModItems(MetiersConfig.RegleMod r) {
        int n = 0;
        for (Item item : BuiltInRegistries.ITEM) if (modRule(BuiltInRegistries.ITEM.getKey(item).getNamespace()) == r) n++;
        return n;
    }

    /** Regle de bloc applicable a ce bloc, ou null. */
    public static MetiersConfig.RegleBloc blockRule(Block block) {
        String id = BuiltInRegistries.BLOCK.getKey(block).toString();
        for (MetiersConfig.RegleBloc r : MetiersConfig.get().blocs) {
            if (r.blocs != null && r.metiers != null && !r.metiers.isEmpty() && matchesAny(id, r.blocs)) return r;
        }
        return null;
    }

    static boolean matchesAny(String id, Iterable<String> globs) {
        for (String g : globs) {
            if (g == null || g.isBlank()) continue;
            if (!g.contains("*")) { if (g.equalsIgnoreCase(id)) return true; continue; }
            Pattern p = GLOBS.computeIfAbsent(g.toLowerCase(Locale.ROOT), k -> {
                StringBuilder sb = new StringBuilder();
                String[] parts = k.split("\\*", -1);
                for (int i = 0; i < parts.length; i++) { if (i > 0) sb.append(".*"); sb.append(Pattern.quote(parts[i])); }
                return Pattern.compile(sb.toString());
            });
            if (p.matcher(id.toLowerCase(Locale.ROOT)).matches()) return true;
        }
        return false;
    }

    /** minuscules sans accents, pour comparer les secteurs. */
    public static String normalize(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return n.toLowerCase(Locale.ROOT);
    }

    private Rules() { }
}
