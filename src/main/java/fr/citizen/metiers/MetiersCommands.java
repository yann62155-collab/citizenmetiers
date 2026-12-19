package fr.citizen.metiers;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** /metiers : voir ses metiers ; admins : definir le metier d'une entreprise, mode test, recharger. */
public final class MetiersCommands {

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("metiers")
                .executes(MetiersCommands::mine)
                .then(Commands.literal("joueur").requires(s -> s.hasPermission(2))
                        .then(Commands.argument("cible", EntityArgument.player()).executes(c -> show(c, EntityArgument.getPlayer(c, "cible")))))
                .then(Commands.literal("definir").requires(s -> s.hasPermission(2))
                        .then(Commands.argument("matricule", StringArgumentType.word())
                                .then(Commands.argument("metier", StringArgumentType.word())
                                        .suggests((c, b) -> {
                                            List<String> ids = new ArrayList<>(MetiersConfig.get().metiers.keySet());
                                            ids.add("aucun"); ids.add("auto");
                                            return SharedSuggestionProvider.suggest(ids, b);
                                        })
                                        .executes(MetiersCommands::define))))
                .then(Commands.literal("regles").executes(MetiersCommands::rules))
                .then(Commands.literal("statut").requires(s -> s.hasPermission(2))
                        .executes(c -> { Status.overview(c.getSource()); return 1; })
                        .then(Commands.argument("matricule", StringArgumentType.word())
                                .executes(c -> { Status.detail(c.getSource(), StringArgumentType.getString(c, "matricule")); return 1; })))
                .then(Commands.literal("parchemin").requires(s -> s.hasPermission(2))
                        .executes(c -> giveScroll(c, c.getSource().getPlayerOrException()))
                        .then(Commands.argument("cible", EntityArgument.player()).executes(c -> giveScroll(c, EntityArgument.getPlayer(c, "cible")))))
                .then(Commands.literal("test").requires(s -> s.hasPermission(2)).executes(MetiersCommands::test))
                .then(Commands.literal("recharger").requires(s -> s.hasPermission(2)).executes(c -> {
                    MetiersConfig.load();
                    c.getSource().sendSuccess(() -> gold("Configuration de Citizen Métiers rechargée."), true);
                    return 1;
                })));
    }

    private static int mine(CommandContext<CommandSourceStack> c) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        return show(c, c.getSource().getPlayerOrException());
    }

    private static int show(CommandContext<CommandSourceStack> c, ServerPlayer target) {
        CommandSourceStack src = c.getSource();
        if (!Jobs.economyAvailable()) { src.sendFailure(Component.literal("Citizen Economy n'est pas disponible : aucun métier n'est vérifié.")); return 0; }
        Jobs.forget(target.getUUID());
        List<Jobs.CompanyInfo> list = Jobs.companiesOf(target.getUUID());
        src.sendSuccess(() -> gold("✦ Métiers de " + target.getGameProfile().getName() + " ✦"), false);
        if (list.isEmpty()) {
            src.sendSuccess(() -> Component.literal("Aucune entreprise : pas de fabrication réservée.").withStyle(ChatFormatting.GRAY), false);
            return 1;
        }
        for (Jobs.CompanyInfo i : list) {
            String metier = i.metier() == null ? "aucun métier reconnu" : MetiersConfig.metierName(i.metier());
            String etat = "ACTIVE".equals(i.status()) ? "" : " (inactive : ne compte pas)";
            src.sendSuccess(() -> Component.literal(i.matricule() + " " + i.name() + " — secteur « " + i.sector() + " » → ")
                    .withStyle(ChatFormatting.YELLOW)
                    .append(Component.literal(metier + etat).withStyle(i.metier() == null ? ChatFormatting.GRAY : ChatFormatting.GOLD)), false);
        }
        return 1;
    }

    private static int define(CommandContext<CommandSourceStack> c) {
        String mat = StringArgumentType.getString(c, "matricule").toUpperCase(Locale.ROOT);
        if (!mat.startsWith("E-")) mat = mat.startsWith("E") ? "E-" + mat.substring(1) : "E-" + mat;
        String digits = mat.substring(2);
        if (digits.isEmpty() || !digits.chars().allMatch(Character::isDigit)) {
            c.getSource().sendFailure(Component.literal("Matricule invalide (exemple : E-0003)."));
            return 0;
        }
        mat = String.format("E-%04d", Long.parseLong(digits));
        String metier = StringArgumentType.getString(c, "metier").toLowerCase(Locale.ROOT);
        MetiersConfig.Data d = MetiersConfig.get();
        if (metier.equals("auto")) d.entreprisesForcees.remove(mat);
        else if (metier.equals("aucun") || d.metiers.containsKey(metier)) d.entreprisesForcees.put(mat, metier);
        else {
            c.getSource().sendFailure(Component.literal("Métier inconnu. Choix : " + String.join(", ", d.metiers.keySet()) + ", aucun, auto"));
            return 0;
        }
        MetiersConfig.save();
        Jobs.clearAll();
        String m = mat, label = metier.equals("auto") ? "détection automatique par le secteur" : metier.equals("aucun") ? "aucun métier" : MetiersConfig.metierName(metier);
        c.getSource().sendSuccess(() -> gold("L'entreprise " + m + " est maintenant : " + label + "."), true);
        return 1;
    }

    private static int rules(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        src.sendSuccess(() -> gold("✦ Fabrications réservées ✦"), false);
        for (MetiersConfig.Regle r : MetiersConfig.get().regles) {
            src.sendSuccess(() -> Component.literal("• " + r.nom + " : ").withStyle(ChatFormatting.YELLOW)
                    .append(Component.literal(names(r.metiers)).withStyle(ChatFormatting.GOLD)), false);
        }
        src.sendSuccess(() -> Component.literal("• Parchemin de téléportation : ").withStyle(ChatFormatting.YELLOW)
                .append(Component.literal(names(new ArrayList<>(Parchemin.metiers()))).withStyle(ChatFormatting.GOLD)), false);
        for (MetiersConfig.RegleMod r : MetiersConfig.get().modsReserves) {
            src.sendSuccess(() -> Component.literal("• " + r.nom + " (mods " + String.join(", ", r.mods) + " : fabriquer, poser, utiliser, piloter) : ").withStyle(ChatFormatting.YELLOW)
                    .append(Component.literal(names(r.metiers)).withStyle(ChatFormatting.GOLD)), false);
        }
        if (MetiersConfig.get().retirerArmesDesMobs) src.sendSuccess(() -> Component.literal("• Les mobs ne laissent plus tomber d'armes").withStyle(ChatFormatting.YELLOW), false);
        String enclume = MetiersConfig.get().enchantementEnclume;
        if (enclume != null && !enclume.isBlank()) src.sendSuccess(() -> Component.literal("• Enchanter avec un livre à l'enclume : ").withStyle(ChatFormatting.YELLOW)
                .append(Component.literal(MetiersConfig.metierName(enclume)).withStyle(ChatFormatting.GOLD)), false);
        for (MetiersConfig.RegleBloc r : MetiersConfig.get().blocs) {
            src.sendSuccess(() -> Component.literal("• " + r.nom + " (bloc) : ").withStyle(ChatFormatting.YELLOW)
                    .append(Component.literal(names(r.metiers)).withStyle(ChatFormatting.GOLD)), false);
        }
        return 1;
    }

    private static int giveScroll(CommandContext<CommandSourceStack> c, ServerPlayer target) {
        net.minecraft.world.item.ItemStack st = Parchemin.create();
        if (!target.getInventory().add(st)) target.drop(st, false);
        c.getSource().sendSuccess(() -> gold("Parchemin de téléportation donné à " + target.getGameProfile().getName() + "."), true);
        return 1;
    }

    private static int test(CommandContext<CommandSourceStack> c) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        Set<java.util.UUID> t = Guard.TEST_MODE;
        boolean on = t.add(p.getUUID()) || !t.remove(p.getUUID());
        c.getSource().sendSuccess(() -> gold(on ? "Mode test activé : les règles des métiers s'appliquent à vous comme à un joueur."
                : "Mode test désactivé : vous passez de nouveau outre les règles (admin)."), false);
        return 1;
    }

    private static String names(List<String> ids) {
        List<String> out = new ArrayList<>();
        for (String id : ids) out.add(MetiersConfig.metierName(id));
        return String.join(", ", out);
    }

    private static Component gold(String s) { return Component.literal(s).withStyle(ChatFormatting.GOLD); }

    private MetiersCommands() { }
}
