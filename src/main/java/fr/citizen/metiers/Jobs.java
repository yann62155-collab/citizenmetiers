package fr.citizen.metiers;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Metiers d'un joueur, lus dans Citizen Economy (entreprises ACTIVES ou il est patron, gerant ou employe).
 * Acces par reflexion : Citizen Metiers reste chargeable meme sans Citizen Economy.
 */
public final class Jobs {
    /** Une entreprise vue par Citizen Metiers. */
    public record CompanyInfo(String matricule, String name, String sector, String status, String metier) { }

    private record Entry(Set<String> metiers, List<CompanyInfo> companies, long at) { }

    private static final long MAX_AGE_MS = 20_000;
    private static final Map<UUID, Entry> CACHE = new ConcurrentHashMap<>();
    private static final Set<UUID> LOADING = ConcurrentHashMap.newKeySet();
    private static volatile boolean warned;

    /** Metiers du joueur ; null si Citizen Economy est indisponible (on ne bloque alors personne). */
    public static Set<String> of(UUID player) {
        if (!economyAvailable()) return null;
        Entry e = CACHE.get(player);
        if (e == null) {
            // premiere lecture : on attend brievement la base (lecture SQLite rapide)
            try { e = load(player).get(1500, java.util.concurrent.TimeUnit.MILLISECONDS); }
            catch (Exception ex) { return Collections.emptySet(); }
            if (e == null) return null;
        } else if (System.currentTimeMillis() - e.at > MAX_AGE_MS) {
            refresh(player);
        }
        return e.metiers;
    }

    public static List<CompanyInfo> companiesOf(UUID player) {
        Entry e = CACHE.get(player);
        if (e == null) {
            try { e = load(player).get(3, java.util.concurrent.TimeUnit.SECONDS); } catch (Exception ex) { return List.of(); }
        }
        return e == null ? List.of() : e.companies;
    }

    public static void refresh(UUID player) {
        if (!LOADING.add(player)) return;
        load(player).whenComplete((r, t) -> LOADING.remove(player));
    }

    public static void forget(UUID player) { CACHE.remove(player); }
    public static void clearAll() { CACHE.clear(); }

    private static CompletableFuture<Entry> load(UUID player) {
        try {
            Object companies = companyManager();
            if (companies == null) return CompletableFuture.completedFuture(null);
            Method m = companies.getClass().getMethod("companiesOf", UUID.class);
            CompletableFuture<?> f = (CompletableFuture<?>) m.invoke(companies, player);
            return f.thenApply(list -> {
                Set<String> metiers = new LinkedHashSet<>();
                List<CompanyInfo> infos = new ArrayList<>();
                for (Object c : (List<?>) list) {
                    String status = String.valueOf(call(c, "status"));
                    String matricule = String.valueOf(call(c, "matricule"));
                    String name = String.valueOf(call(c, "name"));
                    String sector = String.valueOf(call(c, "sector"));
                    Object emb = call(c, "emblem");
                    String metier = metierFor(matricule, name, sector, emb == null ? "" : String.valueOf(emb));
                    infos.add(new CompanyInfo(matricule, name, sector, status, metier));
                    if ("ACTIVE".equals(status) && metier != null) metiers.add(metier);
                }
                Entry e = new Entry(Collections.unmodifiableSet(metiers), List.copyOf(infos), System.currentTimeMillis());
                CACHE.put(player, e);
                return e;
            }).exceptionally(t -> {
                CitizenMetiers.LOGGER.warn("Citizen Metiers : lecture des entreprises impossible pour {}", player, t);
                return null;
            });
        } catch (Throwable t) {
            if (!warned) { warned = true; CitizenMetiers.LOGGER.warn("Citizen Metiers : Citizen Economy injoignable", t); }
            return CompletableFuture.completedFuture(null);
        }
    }

    /**
     * Metier d'une entreprise : forcage admin par matricule, puis emblème de l'entreprise (defini dans Citizen Economy),
     * sinon mots-cles dans le secteur puis le nom. Emblèmes "banque" et "aucun" = aucune restriction.
     */
    public static String metierFor(String matricule, String name, String sector, String emblem) {
        MetiersConfig.Data d = MetiersConfig.get();
        String forced = matricule == null ? null : d.entreprisesForcees.get(matricule.toUpperCase(java.util.Locale.ROOT));
        if (forced != null) return "aucun".equalsIgnoreCase(forced) ? null : forced;
        String e = Rules.normalize(emblem == null ? "" : emblem).trim();
        if (!e.isEmpty() && !e.equals("null")) {
            // codes à 3 lettres de Citizen Economy -> métier (les anciens noms complets restent acceptés)
            switch (e) {
                case "for" -> e = "forgeron";
                case "men" -> e = "menuisier";
                case "res" -> e = "restaurant";
                case "tav" -> e = "taverne";
                case "pot" -> e = "potionniste";
                case "poi" -> e = "poissonnier";
                case "ban" -> e = "banque";
                case "auc", "hop", "hopital" -> e = "aucun"; // HOP : hopital (Citizen Medical), aucune restriction de fabrication
                default -> { }
            }
            if (e.equals("aucun") || e.equals("banque")) return null;
            for (String key : d.metiers.keySet()) if (Rules.normalize(key).equals(e)) return key;
            // emblème inconnu (ancien texte libre) : on retombe sur la detection par secteur
        }
        String s = Rules.normalize(sector), n = Rules.normalize(name);
        for (String text : new String[]{s, n}) {
            for (Map.Entry<String, MetiersConfig.Metier> m : d.metiers.entrySet()) {
                if (Rules.normalize(m.getKey()).equals(text.trim())) return m.getKey();
                for (String k : m.getValue().motsCles) if (!k.isBlank() && text.contains(Rules.normalize(k))) return m.getKey();
            }
        }
        return null;
    }

    private static Object call(Object o, String method) {
        try { return o.getClass().getMethod(method).invoke(o); } catch (Exception e) { return null; }
    }

    static boolean economyAvailable() {
        try { return companyManager() != null; } catch (Throwable t) { return false; }
    }

    private static Object companyManager() throws Exception {
        Class<?> rt;
        try { rt = Class.forName("fr.citizen.economy.platform.EconomyRuntime"); }
        catch (ClassNotFoundException e) { return null; }
        Object cur = rt.getMethod("current").invoke(null);
        if (cur == null) return null;
        Object eco = rt.getMethod("economy").invoke(cur);
        return eco.getClass().getField("companies").get(eco);
    }

    private Jobs() { }
}
