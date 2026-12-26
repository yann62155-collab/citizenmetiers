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

    /** Grade du joueur dans une entreprise (Citizen Economy) : 0 apprenti, 1 employe, 2 confirme / gerant / patron. */
    public record Grade(int level, Set<String> apprenti, Set<String> employe, boolean configured) { }

    private record Entry(Set<String> metiers, List<CompanyInfo> companies, Map<String, Grade> grades, boolean student, long at) { }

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

    /** Eleve de l'Academie : il peut exercer tous les metiers. */
    public static boolean isStudent(UUID player) {
        if (!economyAvailable()) return false;
        Entry e = CACHE.get(player);
        if (e == null) {
            try { e = load(player).get(1500, java.util.concurrent.TimeUnit.MILLISECONDS); }
            catch (Exception ex) { return false; }
            if (e == null) return false;
        } else if (System.currentTimeMillis() - e.at > MAX_AGE_MS) {
            refresh(player);
        }
        return e.student;
    }

    /** Statut d'eleve lu dans Citizen Economy 0.4.4+ (faux si plus ancien). */
    private static boolean student(UUID player) {
        try {
            Class<?> api = Class.forName("fr.citizen.economy.api.Entreprises");
            return Boolean.TRUE.equals(api.getMethod("estEleve", UUID.class).invoke(null, player));
        } catch (NoSuchMethodException | ClassNotFoundException ex) {
            return false;
        } catch (Throwable t) {
            CitizenMetiers.LOGGER.warn("Citizen Metiers : lecture du statut d'eleve impossible pour {}", player, t);
            return false;
        }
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
            return f.thenApplyAsync(list -> {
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
                Entry e = new Entry(Collections.unmodifiableSet(metiers), List.copyOf(infos), grades(player), student(player), System.currentTimeMillis());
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

    /** Grades par matricule, lus dans Citizen Economy 0.4.2+ (vide si plus ancien : aucun grade ne bride). */
    private static Map<String, Grade> grades(UUID player) {
        try {
            Class<?> api = Class.forName("fr.citizen.economy.api.Entreprises");
            Object rows = api.getMethod("grades", UUID.class).invoke(null, player);
            Map<String, Grade> out = new java.util.HashMap<>();
            for (Object o : (List<?>) rows) {
                String[] r = (String[]) o;
                out.put(r[0], new Grade(Integer.parseInt(r[1]), split(r[2]), split(r[3]), "1".equals(r[4])));
            }
            return Map.copyOf(out);
        } catch (NoSuchMethodException | ClassNotFoundException e) {
            return Map.of();
        } catch (Throwable t) {
            CitizenMetiers.LOGGER.warn("Citizen Metiers : lecture des grades impossible pour {}", player, t);
            return Map.of();
        }
    }

    private static Set<String> split(String csv) {
        if (csv == null || csv.isBlank()) return Set.of();
        return Set.of(csv.split(","));
    }

    /**
     * Le grade bloque-t-il cet objet ? Le joueur a le metier ; on regarde ses entreprises de ce metier :
     * confirme / gerant / patron, entreprise sans choix du patron, ou objet ouvert a son grade = autorise.
     * @return null si autorise, sinon le nom du grade qui bloque (« Apprenti » ou « Employé »)
     */
    public static String gradeBlock(UUID player, Set<String> allowedMetiers, String itemId) {
        Entry e = CACHE.get(player);
        if (e == null || e.grades.isEmpty()) return null;
        String block = null;
        for (CompanyInfo ci : e.companies) {
            if (!"ACTIVE".equals(ci.status()) || ci.metier() == null || !allowedMetiers.contains(ci.metier())) continue;
            Grade g = e.grades.get(ci.matricule());
            if (g == null || !g.configured() || g.level() >= 2) return null;
            if (g.apprenti().contains(itemId)) return null;
            if (g.level() == 1 && g.employe().contains(itemId)) return null;
            if (block == null || g.level() == 0) block = g.level() == 0 ? "Apprenti" : "Employé";
        }
        return block;
    }

    /** Resultat de detection : metier (null = aucune restriction), d'ou il vient, et ce que suggerent secteur/nom. */
    public record Detection(String metier, String source, String emblemCode, String sectorGuess) { }

    public static String metierFor(String matricule, String name, String sector, String emblem) {
        return detect(matricule, name, sector, emblem).metier();
    }

    /**
     * Metier d'une entreprise : forcage admin par matricule, puis emblème de l'entreprise (defini dans Citizen Economy),
     * sinon mots-cles dans le secteur puis le nom. Emblèmes "banque" et "aucun" = aucune restriction.
     * source : "force", "force_aucun", "embleme", "embleme_libre", "embleme_inconnu", "secteur", "aucun".
     */
    public static Detection detect(String matricule, String name, String sector, String emblem) {
        MetiersConfig.Data d = MetiersConfig.get();
        String guess = byKeywords(d, sector, name);
        String raw = Rules.normalize(emblem == null ? "" : emblem).trim();
        if (raw.equals("null")) raw = "";
        String forced = matricule == null ? null : d.entreprisesForcees.get(matricule.toUpperCase(java.util.Locale.ROOT));
        if (forced != null) {
            if ("aucun".equalsIgnoreCase(forced)) return new Detection(null, "force_aucun", raw, guess);
            return new Detection(forced, "force", raw, guess);
        }
        String e = raw;
        if (!e.isEmpty()) {
            // codes à 3 lettres de Citizen Economy -> métier (les anciens noms complets restent acceptés)
            switch (e) {
                case "for" -> e = "forgeron";
                case "men" -> e = "menuisier";
                case "res" -> e = "restaurant";
                case "tav" -> e = "taverne";
                case "pot" -> e = "potionniste";
                case "poi" -> e = "poissonnier";
                case "con" -> e = "concessionnaire";
                case "lib" -> e = "librairie";
                case "ban" -> e = "banque";
                case "imm", "jou", "aca" -> e = "aucun"; // agent immobilier, journal, academie : aucune restriction de fabrication
                case "auc", "hop", "hopital" -> e = "aucun"; // HOP : hopital (Citizen Medical), aucune restriction de fabrication
                default -> { }
            }
            if (e.equals("aucun") || e.equals("banque")) return new Detection(null, "embleme_libre", raw, guess);
            for (String key : d.metiers.keySet()) if (Rules.normalize(key).equals(e)) return new Detection(key, "embleme", raw, guess);
            // emblème inconnu (ancien texte libre) : on retombe sur la detection par secteur
            return new Detection(guess, guess == null ? "embleme_inconnu" : "secteur", raw, guess);
        }
        return new Detection(guess, guess == null ? "aucun" : "secteur", raw, guess);
    }

    private static String byKeywords(MetiersConfig.Data d, String sector, String name) {
        String s = Rules.normalize(sector), n = Rules.normalize(name);
        for (String text : new String[]{s, n}) {
            for (Map.Entry<String, MetiersConfig.Metier> m : d.metiers.entrySet()) {
                if (Rules.normalize(m.getKey()).equals(text.trim())) return m.getKey();
                for (String k : m.getValue().motsCles) if (!k.isBlank() && text.contains(Rules.normalize(k))) return m.getKey();
            }
        }
        return null;
    }

    /** Une entreprise complete pour /metiers statut. */
    public record Company(long id, String matricule, String name, String sector, String emblem, String status, Detection detection) { }
    /** Un membre d'entreprise. */
    public record Member(String name, String role, String grade) { }

    /** Toutes les entreprises de Citizen Economy (vue Conseil royal). null si Citizen Economy est absent. */
    public static CompletableFuture<List<Company>> allCompanies() {
        try {
            Object cm = companyManager();
            if (cm == null) return CompletableFuture.completedFuture(null);
            Object council = councilActor();
            Method m = findMethod(cm.getClass(), "listAll", 1);
            CompletableFuture<?> f = (CompletableFuture<?>) m.invoke(cm, council);
            return f.thenApply(list -> {
                List<Company> out = new ArrayList<>();
                for (Object c : (List<?>) list) {
                    Object idObj = call(c, "id");
                    long id = idObj instanceof Number num ? num.longValue() : -1;
                    String mat = String.valueOf(call(c, "matricule")), name = String.valueOf(call(c, "name"));
                    String sector = String.valueOf(call(c, "sector"));
                    Object emb = call(c, "emblem");
                    String emblem = emb == null ? "" : String.valueOf(emb);
                    out.add(new Company(id, mat, name, sector, emblem, String.valueOf(call(c, "status")), detect(mat, name, sector, emblem)));
                }
                return out;
            });
        } catch (Throwable t) {
            return CompletableFuture.failedFuture(t);
        }
    }

    /** Membres actifs (patron, gerant, employes) d'une entreprise. */
    public static CompletableFuture<List<Member>> members(long companyId) {
        try {
            Object rtEco = economy();
            if (rtEco == null) return CompletableFuture.completedFuture(List.of());
            Object em = rtEco.getClass().getField("employees").get(rtEco);
            Method m = findMethod(em.getClass(), "members", 2);
            CompletableFuture<?> f = (CompletableFuture<?>) m.invoke(em, councilActor(), companyId);
            return f.thenApply(list -> {
                List<Member> out = new ArrayList<>();
                for (Object o : (List<?>) list) out.add(new Member(String.valueOf(call(o, "name")), String.valueOf(call(o, "role")), String.valueOf(call(o, "grade"))));
                return out;
            });
        } catch (Throwable t) {
            return CompletableFuture.failedFuture(t);
        }
    }

    private static Object councilActor() throws Exception {
        Class<?> actor = Class.forName("fr.citizen.economy.domain.Actor");
        return actor.getMethod("council").invoke(null);
    }

    private static Method findMethod(Class<?> c, String name, int params) throws NoSuchMethodException {
        for (Method m : c.getMethods()) if (m.getName().equals(name) && m.getParameterCount() == params) return m;
        throw new NoSuchMethodException(c.getName() + "#" + name);
    }

    private static Object economy() throws Exception {
        Class<?> rt;
        try { rt = Class.forName("fr.citizen.economy.platform.EconomyRuntime"); }
        catch (ClassNotFoundException e) { return null; }
        Object cur = rt.getMethod("current").invoke(null);
        return cur == null ? null : rt.getMethod("economy").invoke(cur);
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
