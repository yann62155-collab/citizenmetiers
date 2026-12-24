package fr.citizen.metiers.api;

import fr.citizen.metiers.Jobs;
import fr.citizen.metiers.MetiersConfig;
import fr.citizen.metiers.Rules;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * API publique de Citizen Metiers, appelee par reflexion par Citizen Economy (grades d'entreprise).
 * Uniquement des types Java simples.
 */
public final class MetiersApi {
    private static final Map<String, List<String>> OBJETS = new ConcurrentHashMap<>();

    private MetiersApi() { }

    public static int version() { return 1; }

    /** Metier d'une entreprise (emblème, secteur, nom ou forcage admin), ou null si elle n'a aucun metier reserve. */
    public static String metierOf(String matricule, String name, String sector, String emblem) {
        return Jobs.metierFor(matricule, name, sector, emblem);
    }

    public static String metierName(String metier) { return MetiersConfig.metierName(metier); }

    /** Identifiants des objets du jeu reserves a ce metier, tries. */
    public static List<String> objets(String metier) {
        if (metier == null) return List.of();
        return OBJETS.computeIfAbsent(metier, m -> {
            List<String> out = new ArrayList<>();
            for (Item item : BuiltInRegistries.ITEM) {
                if (Rules.allowedFor(item.getDefaultInstance()).contains(m)) out.add(BuiltInRegistries.ITEM.getKey(item).toString());
            }
            Collections.sort(out);
            return List.copyOf(out);
        });
    }

    /** Config rechargee : on recalcule les listes. */
    public static void clearCache() { OBJETS.clear(); }
}
