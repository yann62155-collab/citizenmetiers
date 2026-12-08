package fr.citizen.metiers;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * /metiers statut : verifie que chaque entreprise de Citizen Economy a bien un metier reconnu,
 * que chaque metier a au moins une entreprise active et que les regles trouvent bien des objets.
 */
public final class Status {

    /** Vue d'ensemble de toutes les entreprises et des regles. */
    public static void overview(CommandSourceStack src) {
        MinecraftServer server = src.getServer();
        if (!Jobs.economyAvailable()) { src.sendFailure(Component.literal("Citizen Economy n'est pas disponible : aucune règle n'est appliquée.")); return; }
        Jobs.allCompanies().whenComplete((list, err) -> server.execute(() -> {
            if (err != null || list == null) {
                src.sendFailure(Component.literal("Impossible de lire les entreprises : " + (err == null ? "Citizen Economy absent" : err.getMessage())));
                if (err != null) CitizenMetiers.LOGGER.warn("Citizen Metiers : /metiers statut", err);
                return;
            }
            printOverview(src, list);
        }));
    }

    private static void printOverview(CommandSourceStack src, List<Jobs.Company> list) {
        MetiersConfig.Data d = MetiersConfig.get();
        send(src, title("Statut des métiers — " + list.size() + " entreprise(s)"));

        int ok = 0, libres = 0, problemes = 0, inactives = 0;
        Map<String, Integer> actives = new LinkedHashMap<>();
        for (String m : d.metiers.keySet()) actives.put(m, 0);

        for (Jobs.Company c : list) {
            Jobs.Detection det = c.detection();
            boolean active = "ACTIVE".equals(c.status());
            MutableComponent line;
            if (!active) {
                inactives++;
                line = icon("⏸ ", ChatFormatting.DARK_GRAY).append(head(c, ChatFormatting.GRAY))
                        .append(txt(" — " + statusFr(c.status()) + " : règles non appliquées", ChatFormatting.DARK_GRAY));
            } else if (det.metier() != null) {
                ok++;
                actives.merge(det.metier(), 1, Integer::sum);
                line = icon("✔ ", ChatFormatting.GREEN).append(head(c, ChatFormatting.YELLOW))
                        .append(txt(" → ", ChatFormatting.GRAY)).append(txt(MetiersConfig.metierName(det.metier()), ChatFormatting.GOLD))
                        .append(txt(" (" + sourceFr(det) + ")", ChatFormatting.GRAY));
                if ("secteur".equals(det.source())) { problemes++; line.append(txt("  ⚠ pas d'emblème métier, deviné par le secteur", ChatFormatting.YELLOW)); }
                else if (det.sectorGuess() != null && !det.sectorGuess().equals(det.metier()))
                    line.append(txt("  ⚠ le secteur fait penser à " + MetiersConfig.metierName(det.sectorGuess()), ChatFormatting.YELLOW));
            } else if ("embleme_libre".equals(det.source()) || "force_aucun".equals(det.source())) {
                libres++;
                line = icon("• ", ChatFormatting.AQUA).append(head(c, ChatFormatting.YELLOW))
                        .append(txt(" → sans restriction (" + sourceFr(det) + ")", ChatFormatting.AQUA));
            } else {
                problemes++;
                line = icon("✖ ", ChatFormatting.RED).append(head(c, ChatFormatting.YELLOW))
                        .append(txt(" → aucun métier reconnu", ChatFormatting.RED))
                        .append(txt(" (emblème « " + (det.emblemCode().isEmpty() ? "vide" : det.emblemCode().toUpperCase(Locale.ROOT))
                                + " », secteur « " + c.sector() + " »)", ChatFormatting.GRAY));
            }
            line.append(txt(" ", ChatFormatting.RESET)).append(button("[détails]", "/metiers statut " + c.matricule(), false, "Voir les membres et les règles"));
            if (active) line.append(txt(" ", ChatFormatting.RESET)).append(button("[définir]", "/metiers definir " + c.matricule() + " ", true,
                    "Choisir le métier de cette entreprise"));
            send(src, line);
        }

        send(src, title("Métiers"));
        for (Map.Entry<String, Integer> e : actives.entrySet()) {
            int n = e.getValue();
            List<String> regles = rulesOf(e.getKey());
            MutableComponent l = (n > 0 ? icon("✔ ", ChatFormatting.GREEN) : icon("⚠ ", ChatFormatting.YELLOW))
                    .append(txt(MetiersConfig.metierName(e.getKey()) + " : ", ChatFormatting.GOLD))
                    .append(txt(n + " entreprise(s) active(s)", n > 0 ? ChatFormatting.YELLOW : ChatFormatting.RED));
            if (n == 0 && !regles.isEmpty()) l.append(txt(" — personne ne peut faire : " + String.join(", ", regles), ChatFormatting.RED));
            send(src, l);
        }

        send(src, title("Règles"));
        for (MetiersConfig.RegleMod r : d.modsReserves) {
            int count = Rules.countModItems(r);
            List<String> present = new ArrayList<>(), absent = new ArrayList<>();
            if (r.mods != null) for (String m : r.mods) (net.neoforged.fml.ModList.get().isLoaded(m) ? present : absent).add(m);
            List<String> unknown = unknownMetiers(r.metiers);
            MutableComponent l = (!present.isEmpty() && unknown.isEmpty() ? icon("✔ ", ChatFormatting.GREEN) : icon("⚠ ", ChatFormatting.YELLOW))
                    .append(txt(r.nom + " (mods) : ", ChatFormatting.YELLOW))
                    .append(txt(count + " objet(s), mods installés : " + (present.isEmpty() ? "aucun" : String.join(", ", present)),
                            present.isEmpty() ? ChatFormatting.RED : ChatFormatting.GOLD))
                    .append(txt(" → " + names(r.metiers), ChatFormatting.GRAY));
            if (!absent.isEmpty()) l.append(txt("  (absents : " + String.join(", ", absent) + ")", ChatFormatting.DARK_GRAY));
            if (!unknown.isEmpty()) l.append(txt("  ⚠ métier inconnu : " + String.join(", ", unknown), ChatFormatting.RED));
            send(src, l);
        }
        for (MetiersConfig.Regle r : d.regles) {
            int count = Rules.countItems(r);
            boolean marked = r.donnees != null && !r.donnees.isEmpty();
            boolean good = count > 0 || marked;
            List<String> unknown = unknownMetiers(r.metiers);
            MutableComponent l = (good && unknown.isEmpty() ? icon("✔ ", ChatFormatting.GREEN) : icon("⚠ ", ChatFormatting.YELLOW))
                    .append(txt(r.nom + " : ", ChatFormatting.YELLOW))
                    .append(txt(count + " objet(s) réservé(s)" + (marked ? " + objets Citizen marqués (" + String.join(", ", r.donnees) + ")" : ""),
                            good ? ChatFormatting.GOLD : ChatFormatting.RED))
                    .append(txt(" → " + names(r.metiers), ChatFormatting.GRAY));
            if (!good) l.append(txt("  ⚠ aucun objet trouvé (mod absent ou identifiant faux ?)", ChatFormatting.RED));
            if (!unknown.isEmpty()) l.append(txt("  ⚠ métier inconnu : " + String.join(", ", unknown), ChatFormatting.RED));
            send(src, l);
        }
        for (MetiersConfig.RegleBloc r : d.blocs) {
            int count = Rules.countBlocks(r);
            List<String> unknown = unknownMetiers(r.metiers);
            MutableComponent l = (count > 0 && unknown.isEmpty() ? icon("✔ ", ChatFormatting.GREEN) : icon("⚠ ", ChatFormatting.YELLOW))
                    .append(txt(r.nom + " (bloc) : ", ChatFormatting.YELLOW))
                    .append(txt(count + " bloc(s)", count > 0 ? ChatFormatting.GOLD : ChatFormatting.RED))
                    .append(txt(" → " + names(r.metiers), ChatFormatting.GRAY));
            if (count == 0) l.append(txt("  ⚠ aucun bloc trouvé (mod absent ou identifiant faux ?)", ChatFormatting.RED));
            if (!unknown.isEmpty()) l.append(txt("  ⚠ métier inconnu : " + String.join(", ", unknown), ChatFormatting.RED));
            send(src, l);
        }

        ChatFormatting verdict = problemes == 0 ? ChatFormatting.GREEN : ChatFormatting.RED;
        send(src, txt("Bilan : ", ChatFormatting.GOLD).append(txt(ok + " avec métier, " + libres + " sans restriction, " + inactives
                + " inactive(s), " + problemes + " à vérifier", verdict)));
    }

    /** Detail d'une entreprise : detection, membres, ce qui leur est ouvert. */
    public static void detail(CommandSourceStack src, String matriculeArg) {
        String mat = normalizeMatricule(matriculeArg);
        if (mat == null) { src.sendFailure(Component.literal("Matricule invalide (exemple : E-0003).")); return; }
        MinecraftServer server = src.getServer();
        Jobs.allCompanies().thenCompose(list -> {
            Jobs.Company found = null;
            if (list != null) for (Jobs.Company c : list) if (mat.equalsIgnoreCase(c.matricule())) found = c;
            Jobs.Company f = found;
            if (f == null) return java.util.concurrent.CompletableFuture.completedFuture(new Object[]{null, List.of()});
            return Jobs.members(f.id()).thenApply(m -> new Object[]{f, m});
        }).whenComplete((res, err) -> server.execute(() -> {
            if (err != null) { src.sendFailure(Component.literal("Lecture impossible : " + err.getMessage())); return; }
            Jobs.Company c = (Jobs.Company) res[0];
            if (c == null) { src.sendFailure(Component.literal("Aucune entreprise avec le matricule " + mat + ".")); return; }
            @SuppressWarnings("unchecked") List<Jobs.Member> members = (List<Jobs.Member>) res[1];
            Jobs.Detection det = c.detection();
            send(src, title(c.matricule() + " — " + c.name()));
            send(src, txt("État : ", ChatFormatting.GRAY).append(txt(statusFr(c.status()), "ACTIVE".equals(c.status()) ? ChatFormatting.GREEN : ChatFormatting.RED)));
            send(src, txt("Emblème : ", ChatFormatting.GRAY).append(txt(c.emblem().isEmpty() ? "aucun" : c.emblem(), ChatFormatting.YELLOW))
                    .append(txt("   Secteur : ", ChatFormatting.GRAY)).append(txt(c.sector(), ChatFormatting.YELLOW)));
            send(src, txt("Métier appliqué : ", ChatFormatting.GRAY).append(det.metier() == null
                    ? txt("aucun — fabrication libre", ChatFormatting.AQUA)
                    : txt(MetiersConfig.metierName(det.metier()), ChatFormatting.GOLD)).append(txt(" (" + sourceFr(det) + ")", ChatFormatting.GRAY)));
            if (det.metier() != null) {
                List<String> r = rulesOf(det.metier());
                send(src, txt("Ouvert aux membres : ", ChatFormatting.GRAY).append(txt(r.isEmpty() ? "aucune règle" : String.join(", ", r), ChatFormatting.GOLD)));
            }
            if (!"ACTIVE".equals(c.status())) send(src, txt("⚠ Entreprise inactive : ses membres n'ont pas les droits du métier.", ChatFormatting.RED));
            send(src, txt("Membres (" + members.size() + ") :", ChatFormatting.GRAY));
            if (members.isEmpty()) send(src, txt("  aucun", ChatFormatting.DARK_GRAY));
            for (Jobs.Member m : members) send(src, txt("  • " + m.name() + " — " + roleFr(m.role()) + (m.grade() == null || m.grade().equals("null") ? "" : " (" + m.grade() + ")"), ChatFormatting.YELLOW));
            send(src, button("[changer le métier]", "/metiers definir " + c.matricule() + " ", true, "auto = revenir à l'emblème"));
        }));
    }

    // ---------- outils ----------

    private static List<String> rulesOf(String metier) {
        List<String> out = new ArrayList<>();
        for (MetiersConfig.Regle r : MetiersConfig.get().regles) if (r.metiers != null && r.metiers.contains(metier)) out.add(r.nom);
        for (MetiersConfig.RegleBloc r : MetiersConfig.get().blocs) if (r.metiers != null && r.metiers.contains(metier)) out.add(r.nom);
        for (MetiersConfig.RegleMod r : MetiersConfig.get().modsReserves) if (r.metiers != null && r.metiers.contains(metier)) out.add(r.nom);
        return out;
    }

    private static List<String> unknownMetiers(List<String> ids) {
        List<String> out = new ArrayList<>();
        if (ids != null) for (String id : ids) if (!MetiersConfig.get().metiers.containsKey(id)) out.add(id);
        return out;
    }

    private static String names(List<String> ids) {
        List<String> out = new ArrayList<>();
        if (ids != null) for (String id : ids) out.add(MetiersConfig.metierName(id));
        return String.join(", ", out);
    }

    static String normalizeMatricule(String s) {
        if (s == null) return null;
        String t = s.trim().toUpperCase(Locale.ROOT);
        if (t.startsWith("E-")) t = t.substring(2); else if (t.startsWith("E")) t = t.substring(1);
        if (t.isEmpty() || t.length() > 9 || !t.chars().allMatch(Character::isDigit)) return null;
        return String.format("E-%04d", Long.parseLong(t));
    }

    private static String sourceFr(Jobs.Detection d) {
        String code = d.emblemCode().isEmpty() ? "" : " " + d.emblemCode().toUpperCase(Locale.ROOT);
        return switch (d.source()) {
            case "force" -> "forcé par un admin";
            case "force_aucun" -> "forcé « aucun » par un admin";
            case "embleme" -> "emblème" + code;
            case "embleme_libre" -> "emblème" + code;
            case "secteur" -> "secteur / nom";
            case "embleme_inconnu" -> "emblème" + code + " inconnu";
            default -> "rien de reconnu";
        };
    }

    private static String statusFr(String s) {
        return switch (s) {
            case "ACTIVE" -> "active";
            case "SUSPENDED" -> "suspendue";
            case "CLOSED" -> "fermée";
            case "PENDING" -> "en attente";
            default -> s.toLowerCase(Locale.ROOT);
        };
    }

    private static String roleFr(String r) {
        return switch (r) {
            case "OWNER" -> "patron";
            case "MANAGER" -> "gérant";
            case "EMPLOYEE" -> "employé";
            default -> r;
        };
    }

    private static MutableComponent head(Jobs.Company c, ChatFormatting color) { return txt(c.matricule() + " " + c.name(), color); }
    private static MutableComponent icon(String s, ChatFormatting color) { return txt(s, color); }
    private static MutableComponent txt(String s, ChatFormatting color) { return Component.literal(s).withStyle(color); }
    private static MutableComponent title(String s) { return Component.literal("✦ " + s + " ✦").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD); }

    private static MutableComponent button(String label, String command, boolean suggest, String hover) {
        return Component.literal(label).withStyle(st -> st.withColor(ChatFormatting.AQUA)
                .withClickEvent(new ClickEvent(suggest ? ClickEvent.Action.SUGGEST_COMMAND : ClickEvent.Action.RUN_COMMAND, command))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(hover))));
    }

    private static void send(CommandSourceStack src, Component c) { src.sendSuccess(() -> c, false); }

    private Status() { }
}
