package fr.citizen.metiers;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.neoforged.fml.loading.FMLPaths;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Fichier config/citizenmetiers.json : metiers, regles d'objets, blocs reserves, entreprises forcees. */
public final class MetiersConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public static final class Metier {
        public String nom;
        public List<String> motsCles = new ArrayList<>();
        Metier() { }
        Metier(String nom, String... mots) { this.nom = nom; this.motsCles = new ArrayList<>(List.of(mots)); }
    }

    public static final class Regle {
        public String nom;
        public List<String> metiers = new ArrayList<>();
        /** armure, nourriture, poisson, potion */
        public List<String> categories = new ArrayList<>();
        /** identifiants d'objets, joker * accepte (ex. "drinkbeer:*", "*totem*") */
        public List<String> objets = new ArrayList<>();
        public List<String> exceptions = new ArrayList<>();
        /** objets marques par un mod Citizen : cle de custom_data (ex. "citizenrealisme_sac"), ou "cle=valeur" */
        public List<String> donnees = new ArrayList<>();
        /** si rempli : la regle ne vaut que pour les objets de ces mods (ex. "iceandfire") */
        public List<String> mods = new ArrayList<>();
        Regle() { }
        Regle(String nom, List<String> metiers, List<String> categories, List<String> objets, List<String> exceptions) {
            this.nom = nom; this.metiers = new ArrayList<>(metiers); this.categories = new ArrayList<>(categories);
            this.objets = new ArrayList<>(objets); this.exceptions = new ArrayList<>(exceptions);
        }
    }

    public static final class RegleBloc {
        public String nom;
        public List<String> metiers = new ArrayList<>();
        public List<String> blocs = new ArrayList<>();
        /** "toujours" ou "nourriture_en_main" */
        public String mode = "toujours";
        RegleBloc() { }
        RegleBloc(String nom, List<String> metiers, List<String> blocs, String mode) {
            this.nom = nom; this.metiers = new ArrayList<>(metiers); this.blocs = new ArrayList<>(blocs); this.mode = mode;
        }
    }

    /** Parchemin de teleportation (vendu par les potionnistes). */
    public static final class ParcheminConfig {
        public List<String> metiers = new ArrayList<>(List.of("potionniste"));
        public int utilisations = 25;
        /** temps d'incantation sans bouger avant la teleportation */
        public int incantationSecondes = 5;
        /** delai entre deux teleportations */
        public int delaiSecondes = 30;
        /** [x, y, z] dans l'Overworld ; vide = point de spawn du monde */
        public List<Double> destination = new ArrayList<>();
    }

    /** Mod entier reserve : fabriquer, poser, utiliser ses blocs/objets, monter dans ses vehicules. */
    public static final class RegleMod {
        public String nom;
        public List<String> metiers = new ArrayList<>();
        /** identifiants de mods (namespace), ex. "create", "immersive_aircraft" */
        public List<String> mods = new ArrayList<>();
        RegleMod() { }
        RegleMod(String nom, List<String> metiers, List<String> mods) {
            this.nom = nom; this.metiers = new ArrayList<>(metiers); this.mods = new ArrayList<>(mods);
        }
    }

    public static final class Data {
        /** version du format (0 si absent du fichier -> regles ajoutees par migration) */
        public int version;
        public boolean adminsPassent = true;
        public Map<String, Metier> metiers = new LinkedHashMap<>();
        public List<Regle> regles = new ArrayList<>();
        public List<RegleBloc> blocs = new ArrayList<>();
        /** mods entiers reserves a un metier (Create, Aeronautics, Immersive Aircraft -> concessionnaire) */
        public List<RegleMod> modsReserves = new ArrayList<>();
        /** metier qui seul peut appliquer un livre enchante a l'enclume ("" = libre) */
        public String enchantementEnclume = "librairie";
        /** les monstres et animaux ne laissent plus tomber d'armes a leur mort */
        public boolean retirerArmesDesMobs = true;
        /** matricule (E-0003) -> id de metier, ou "aucun" */
        public Map<String, String> entreprisesForcees = new LinkedHashMap<>();
        /** menus jamais bloques (classe Java, nom complet ou simple) */
        public List<String> menusIgnores = new ArrayList<>(List.of("net.minecraft.world.inventory.MerchantMenu"));
        public ParcheminConfig parchemin = new ParcheminConfig();
    }

    private static volatile Data data = defaults();

    public static Data get() { return data; }

    private static Path file() { return FMLPaths.CONFIGDIR.get().resolve("citizenmetiers.json"); }

    public static synchronized void load() {
        Path f = file();
        try {
            if (Files.exists(f)) {
                try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
                    Data d = GSON.fromJson(r, Data.class);
                    if (d != null) {
                        if (d.metiers == null) d.metiers = new LinkedHashMap<>();
                        if (d.regles == null) d.regles = new ArrayList<>();
                        if (d.blocs == null) d.blocs = new ArrayList<>();
                        if (d.modsReserves == null) d.modsReserves = new ArrayList<>();
                        if (d.entreprisesForcees == null) d.entreprisesForcees = new LinkedHashMap<>();
                        if (d.menusIgnores == null) d.menusIgnores = new ArrayList<>();
                        if (d.parchemin == null) d.parchemin = new ParcheminConfig();
                        boolean changed = migrate(d);
                        data = d;
                        if (changed) save();
                    }
                }
            } else {
                data = defaults();
                save();
            }
        } catch (Exception e) {
            CitizenMetiers.LOGGER.error("Citizen Metiers : config illisible ({}), valeurs par defaut utilisees", f, e);
            data = defaults();
        }
        Rules.clearCache();
        Jobs.clearAll();
    }

    public static synchronized void save() {
        try {
            Files.createDirectories(file().getParent());
            try (Writer w = Files.newBufferedWriter(file(), StandardCharsets.UTF_8)) { GSON.toJson(data, w); }
        } catch (Exception e) {
            CitizenMetiers.LOGGER.error("Citizen Metiers : impossible d'ecrire la config", e);
        }
    }

    public static String metierName(String id) {
        Metier m = data.metiers.get(id);
        return m == null || m.nom == null ? id : m.nom;
    }

    /** Fours de forgeron (Citizen Fonderie et fours de forge) : reserves au personnel de la forge. */
    static RegleBloc forgeFurnaces() {
        return new RegleBloc("Fours de forgeron", List.of("forgeron"),
                List.of("citizenforgerons:*", "citizenfonderie:*", "*fonderie*", "*forge_furnace*", "*smith*furnace*", "*forgeron*"), "toujours");
    }

    /** Arcs (vanilla, mods et arcs de Citizen Menuiserie) et toutes les fleches : menuisier. */
    static Regle bowsAndArrows() {
        return new Regle("Arcs et flèches", List.of("menuisier"), List.of("arc", "fleche"), List.of(), List.of());
    }

    /** Sacs (Sophisticated Backpacks + sacs de Citizen Realisme), tonneau et verre a biere DrinkBeer : menuisier. */
    /** Tout Macaw's Furniture et tout Sophisticated Storage : fabrication reservee au menuisier. */
    static Metier librairie() {
        return new Metier("Librairie", "librairie", "libraire", "bibliotheque", "scribe", "imprimerie", "enchant");
    }

    /** Tous les livres (vanilla et mods) et les affiches de Citizen Affiches : librairie. */
    static Regle booksAndPosters() {
        return new Regle("Livres et affiches vierges", List.of("librairie"), List.of(),
                List.of("minecraft:book", "minecraft:writable_book", "minecraft:written_book", "*book*", "*livre*", "citizenaffiches:affiche"),
                List.of("*bookshelf*", "citizenrunes:*"));
    }

    /** Tables d'enchantement (vanilla et mods) : librairie. */
    static RegleBloc enchantingTables() {
        return new RegleBloc("Tables d'enchantement", List.of("librairie"),
                List.of("minecraft:enchanting_table", "*enchanting_table*", "*enchantment_table*"), "toujours");
    }

    /** Toutes les armes, armures et outils d'Ice and Fire : forgeron. */
    static Regle iceAndFireGear() {
        Regle r = new Regle("Armes, armures et outils Ice and Fire", List.of("forgeron"), List.of("arme", "armure", "outil"), List.of(), List.of());
        r.mods = new ArrayList<>(List.of("iceandfire"));
        return r;
    }

    /** Tous les objets d'Immersive Melodies (instruments, partitions) : menuisier et librairie. */
    static Regle melodies() {
        return new Regle("Instruments Immersive Melodies", List.of("menuisier", "librairie"), List.of(),
                List.of("immersive_melodies:*"), List.of());
    }

    /** Cartes à collectionner de Citizen Carte (boosters, livre de collection) : librairie. */
    static Regle cartes() {
        return new Regle("Cartes à collectionner", List.of("librairie"), List.of(),
                List.of("citizencarte:*"), List.of());
    }

    static Regle furnitureAndStorage() {
        return new Regle("Meubles et rangements", List.of("menuisier"), List.of(),
                List.of("mcwfurnitures:*", "sophisticatedstorage:*"), List.of());
    }

    static Regle bagsAndBarrels() {
        Regle r = new Regle("Sacs, tonneaux et verres à bière", List.of("menuisier"), List.of(),
                List.of("sophisticatedbackpacks:*backpack", "drinkbeer:beer_barrel", "drinkbeer:empty_beer_mug"), List.of());
        r.donnees = new ArrayList<>(List.of("citizenrealisme_sac"));
        return r;
    }

    /** Le tonneau et le verre vide ne sont plus « nourriture » (taverne) mais menuiserie. */
    static void excludeWoodworkFromFood(Data d) {
        for (Regle r : d.regles) {
            if (r == null || r.objets == null || !r.objets.contains("drinkbeer:*")) continue;
            if (r.exceptions == null) r.exceptions = new ArrayList<>();
            for (String id : List.of("drinkbeer:beer_barrel", "drinkbeer:empty_beer_mug")) if (!r.exceptions.contains(id)) r.exceptions.add(id);
        }
    }

    static Metier concessionnaire() {
        return new Metier("Concessionnaire", "concessionnaire", "concession", "garage", "aeronaut", "aviat", "mecani", "ingenieur", "vehicule");
    }

    /** Create (et ses extensions), Create Aeronautics, Immersive Aircraft : reserves au concessionnaire. */
    static RegleMod vehicleMods() {
        return new RegleMod("Create et véhicules", List.of("concessionnaire"), List.of(
                "create", "create_new_age", "createaddition", "aeronautics", "simulated", "offroad"));
    }

    /** Les objets Immersive Aircraft restent fabriquables uniquement par le concessionnaire, sans bloquer leur utilisation. */
    static Regle aircraftCrafting() {
        return new Regle("Fabrication Immersive Aircraft", List.of("concessionnaire"), List.of(),
                List.of("immersive_aircraft:*"), List.of());
    }

    /** Ajoute aux anciennes configs les regles apparues depuis. @return true si la config a change */
    static boolean migrate(Data d) {
        boolean changed = false;
        if (d.version < 2) {
            boolean present = false;
            for (RegleBloc r : d.blocs) if (r != null && "Fours de forgeron".equals(r.nom)) present = true;
            if (!present) d.blocs.add(0, forgeFurnaces());
            d.version = 2;
            changed = true;
        }
        if (d.version < 3) { // les fours sont dans le mod citizenforgerons
            for (RegleBloc r : d.blocs) {
                if (r != null && "Fours de forgeron".equals(r.nom) && r.blocs != null && !r.blocs.contains("citizenforgerons:*")) r.blocs.add(0, "citizenforgerons:*");
            }
            d.version = 3;
            changed = true;
        }
        if (d.version < 4) { // parchemin de teleportation : on ecrit ses reglages dans le fichier
            d.version = 4;
            changed = true;
        }
        if (d.version < 5) { // arcs et fleches : reserves a la menuiserie
            boolean present = false;
            for (Regle r : d.regles) if (r != null && "Arcs et flèches".equals(r.nom)) present = true;
            if (!present) d.regles.add(bowsAndArrows());
            d.version = 5;
            changed = true;
        }
        if (d.version < 6) { // sacs, tonneaux et verres a biere : menuiserie
            boolean present = false;
            for (Regle r : d.regles) if (r != null && "Sacs, tonneaux et verres à bière".equals(r.nom)) present = true;
            if (!present) d.regles.add(bagsAndBarrels());
            excludeWoodworkFromFood(d);
            d.version = 6;
            changed = true;
        }
        if (d.version < 7) { // concessionnaire : Create, Create Aeronautics, Immersive Aircraft
            if (d.modsReserves == null) d.modsReserves = new ArrayList<>();
            if (!d.metiers.containsKey("concessionnaire")) d.metiers.put("concessionnaire", concessionnaire());
            boolean present = false;
            for (RegleMod r : d.modsReserves) if (r != null && "Create et véhicules".equals(r.nom)) present = true;
            if (!present) d.modsReserves.add(vehicleMods());
            d.version = 8;
            changed = true;
        }
        if (d.version < 8) { // Immersive Aircraft : fabrication concessionnaire, utilisation libre pour tous
            if (d.modsReserves != null) {
                for (RegleMod r : d.modsReserves) {
                    if (r != null && "Create et véhicules".equals(r.nom) && r.mods != null) {
                        r.mods.removeIf(m -> m != null && "immersive_aircraft".equalsIgnoreCase(m));
                    }
                }
            }
            boolean present = false;
            for (Regle r : d.regles) if (r != null && "Fabrication Immersive Aircraft".equals(r.nom)) present = true;
            if (!present) d.regles.add(aircraftCrafting());
            d.version = 8;
            changed = true;
        }
        if (d.version < 9) { // Macaw's Furniture et Sophisticated Storage : fabrication menuiserie
            boolean present = false;
            for (Regle r : d.regles) if (r != null && "Meubles et rangements".equals(r.nom)) present = true;
            if (!present) d.regles.add(furnitureAndStorage());
            d.version = 9;
            changed = true;
        }
        if (d.version < 10) { // librairie : livres, affiches vierges, enchantements
            if (!d.metiers.containsKey("librairie")) d.metiers.put("librairie", librairie());
            boolean present = false;
            for (Regle r : d.regles) if (r != null && "Livres et affiches vierges".equals(r.nom)) present = true;
            if (!present) d.regles.add(booksAndPosters());
            boolean bloc = false;
            for (RegleBloc r : d.blocs) if (r != null && "Tables d'enchantement".equals(r.nom)) bloc = true;
            if (!bloc) d.blocs.add(enchantingTables());
            if (d.enchantementEnclume == null || d.enchantementEnclume.isBlank()) d.enchantementEnclume = "librairie";
            d.version = 10;
            changed = true;
        }
        if (d.version < 11) { // Ice and Fire : armes, armures et outils au forgeron ; plus d'armes lachees par les mobs
            boolean present = false;
            for (Regle r : d.regles) if (r != null && "Armes, armures et outils Ice and Fire".equals(r.nom)) present = true;
            if (!present) d.regles.add(iceAndFireGear());
            d.retirerArmesDesMobs = true;
            d.version = 11;
            changed = true;
        }
        if (d.version < 12) { // Immersive Melodies : instruments au menuisier et a la librairie
            boolean present = false;
            for (Regle r : d.regles) if (r != null && "Instruments Immersive Melodies".equals(r.nom)) present = true;
            if (!present) d.regles.add(melodies());
            d.version = 12;
            changed = true;
        }
        if (d.version < 13) { // Citizen Carte : boosters et livre de collection a la librairie
            boolean present = false;
            for (Regle r : d.regles) if (r != null && "Cartes à collectionner".equals(r.nom)) present = true;
            if (!present) d.regles.add(cartes());
            d.version = 13;
            changed = true;
        }
        return changed;
    }

    static Data defaults() {
        Data d = new Data();
        d.version = 7;
        d.blocs.add(forgeFurnaces());
        d.metiers.put("forgeron", new Metier("Forgeron", "forgeron", "forge", "armurier", "armure", "ferronn", "smith"));
        d.metiers.put("menuisier", new Metier("Menuisier", "menuisier", "menuiserie", "charpent", "ebenist", "bois"));
        d.metiers.put("restaurant", new Metier("Restaurant", "restaurant", "restau", "cuisin", "boulang", "patiss"));
        d.metiers.put("taverne", new Metier("Taverne", "taverne", "tavern", "auberge", "brasserie"));
        d.metiers.put("potionniste", new Metier("Potionniste", "potion", "alchim", "apothic", "herbor"));
        d.metiers.put("poissonnier", new Metier("Poissonnier", "poisson", "pecheur", "peche", "poissonn"));
        d.metiers.put("concessionnaire", concessionnaire());
        d.modsReserves.add(vehicleMods());

        List<String> cuisiniers = List.of("restaurant", "taverne");
        d.regles.add(new Regle("Armures", List.of("forgeron"), List.of("armure"), List.of(), List.of()));
        d.regles.add(bowsAndArrows());
        d.regles.add(bagsAndBarrels());
        d.regles.add(aircraftCrafting());
        d.regles.add(new Regle("Beuglantes et cartons", List.of("forgeron", "menuisier"), List.of(),
                List.of("hiboupostal:blank_beuglante", "hiboupostal:beuglante", "hiboupostal:parcel", "hiboupostal:sealed_parcel"), List.of()));
        d.regles.add(new Regle("Portes a cle, cles et outils de menuiserie", List.of("menuisier"), List.of(),
                List.of("citizenmenuiserie:*"), List.of()));
        d.regles.add(new Regle("Nourriture et boissons", cuisiniers, List.of("nourriture"),
                List.of("drinkbeer:*"), List.of("*raw*")));
        d.regles.add(new Regle("Preparation du poisson", List.of("poissonnier", "restaurant", "taverne"), List.of("poisson"), List.of(), List.of()));
        d.regles.add(new Regle("Potions et totems", List.of("potionniste"), List.of("potion"),
                List.of("minecraft:totem_of_undying", "*totem*", "minecraft:tipped_arrow"), List.of()));

        List<String> cuisine = List.of("restaurant", "taverne", "poissonnier");
        d.blocs.add(new RegleBloc("Alambic", List.of("potionniste"), List.of("minecraft:brewing_stand"), "toujours"));
        d.blocs.add(new RegleBloc("Ustensiles de cuisine", cuisine, List.of("minecraft:smoker", "farmersdelight:cooking_pot",
                "farmersdelight:skillet", "farmersdelight:stove", "farmersdelight:cutting_board", "drinkbeer:*"), "toujours"));
        d.blocs.add(new RegleBloc("Feux de camp", cuisine, List.of("minecraft:campfire", "minecraft:soul_campfire"), "nourriture_en_main"));
        excludeWoodworkFromFood(d);
        migrate(d); // regles ajoutees depuis la version 7
        return d;
    }

    private MetiersConfig() { }
}
