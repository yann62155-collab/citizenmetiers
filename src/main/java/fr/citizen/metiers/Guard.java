package fr.citizen.metiers;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Les deux verrous : sortie de fabrication (etabli, four, fumoir, marmite...) et blocs reserves (alambic...). */
public final class Guard {
    private static final Map<UUID, Long> LAST_MSG = new ConcurrentHashMap<>();
    /** admins qui ont active le mode test (traites comme des joueurs normaux) */
    public static final Set<UUID> TEST_MODE = ConcurrentHashMap.newKeySet();

    /** Appele par le mixin au debut de AbstractContainerMenu#clicked. true = clic annule. */
    public static boolean blockClick(AbstractContainerMenu menu, int slotId, ClickType type, Player player) {
        try {
            if (!(player instanceof ServerPlayer sp)) return false;
            if (ignoredMenu(menu) || bypass(sp)) return false;
            if (type == ClickType.PICKUP_ALL) {
                ItemStack carried = menu.getCarried();
                if (carried.isEmpty()) return false;
                for (Slot s : menu.slots) {
                    if (isOutput(s) && ItemStack.isSameItemSameComponents(s.getItem(), carried) && denied(sp, s.getItem(), "fabriquer")) return true;
                }
                return false;
            }
            if (slotId < 0 || slotId >= menu.slots.size()) return false;
            Slot slot = menu.slots.get(slotId);
            if (menu instanceof AnvilMenu && slotId == 2 && anvilBookDenied(sp, menu, slot)) return true;
            if (!isOutput(slot)) return false;
            return denied(sp, slot.getItem(), "fabriquer");
        } catch (Throwable t) {
            CitizenMetiers.LOGGER.error("Citizen Metiers : erreur pendant la verification d'un clic", t);
            return false;
        }
    }

    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock e) {
        if (e.getLevel().isClientSide() || !(e.getEntity() instanceof ServerPlayer sp) || bypass(sp)) return;
        BlockState state = e.getLevel().getBlockState(e.getPos());
        // mods reserves (Create...) : le bloc vise ou l'objet en main ; s'asseoir sur un siege reste libre pour tous
        net.minecraft.resources.ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        boolean sitting = isSeat(blockId) && e.getItemStack().isEmpty();
        if ((!sitting && modDenied(sp, ns(blockId), "utiliser ce bloc"))
                || modDenied(sp, ns(BuiltInRegistries.ITEM.getKey(e.getItemStack().getItem())), "utiliser cet objet", e.getItemStack())) {
            e.setCanceled(true);
            return;
        }
        MetiersConfig.RegleBloc rule = Rules.blockRule(state.getBlock());
        if (rule == null) return;
        if ("nourriture_en_main".equalsIgnoreCase(rule.mode)) {
            ItemStack held = e.getItemStack();
            if (held.isEmpty() || !held.has(DataComponents.FOOD)) return;
        }
        Set<String> mine = Jobs.of(sp.getUUID());
        if (mine == null) return;
        for (String m : rule.metiers) if (mine.contains(m)) return;
        e.setCanceled(true);
        tell(sp, Set.copyOf(rule.metiers), "utiliser ce bloc");
    }

    // ---------- mods entiers reserves (Create, Create Aeronautics, Immersive Aircraft...) ----------

    public static void onRightClickItem(PlayerInteractEvent.RightClickItem e) {
        if (e.getLevel().isClientSide() || !(e.getEntity() instanceof ServerPlayer sp) || bypass(sp)) return;
        ItemStack held = e.getItemStack();
        if (modDenied(sp, ns(BuiltInRegistries.ITEM.getKey(held.getItem())), "utiliser cet objet", held)) e.setCanceled(true);
    }

    public static void onEntityInteract(PlayerInteractEvent.EntityInteract e) {
        if (e.getLevel().isClientSide() || !(e.getEntity() instanceof ServerPlayer sp) || bypass(sp)) return;
        if (entityDenied(sp, e.getTarget(), e.getItemStack())) e.setCanceled(true);
    }

    public static void onEntityInteractSpecific(PlayerInteractEvent.EntityInteractSpecific e) {
        if (e.getLevel().isClientSide() || !(e.getEntity() instanceof ServerPlayer sp) || bypass(sp)) return;
        if (entityDenied(sp, e.getTarget(), e.getItemStack())) e.setCanceled(true);
    }

    /** Poser un bloc d'un mod reserve. */
    public static void onPlace(BlockEvent.EntityPlaceEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer sp) || bypass(sp)) return;
        if (modDenied(sp, ns(BuiltInRegistries.BLOCK.getKey(e.getPlacedBlock().getBlock())), "poser ce bloc")) e.setCanceled(true);
    }

    /**
     * Monter dans un vehicule (avion, dirigeable, siege ou train Create...) : libre pour tous.
     * Seuls la fabrication, la pose et les objets en main restent reserves au metier.
     */
    public static void onMount(EntityMountEvent e) {
        // volontairement rien : tout le monde peut monter et s'asseoir
    }

    /** Sieges (Create et autres mods) : on peut toujours s'y asseoir. */
    private static boolean isSeat(net.minecraft.resources.ResourceLocation id) {
        if (id == null) return false;
        String p = id.getPath();
        return p.contains("seat") || p.contains("chair") || p.contains("bench") || p.contains("stool");
    }

    private static boolean entityDenied(ServerPlayer sp, Entity target, ItemStack held) {
        // main vide : monter, s'asseoir, piloter un vehicule d'un mod reserve reste libre
        if (target != null && held != null && !held.isEmpty()
                && modDenied(sp, ns(BuiltInRegistries.ENTITY_TYPE.getKey(target.getType())), "utiliser ce véhicule")) return true;
        return held != null && !held.isEmpty() && modDenied(sp, ns(BuiltInRegistries.ITEM.getKey(held.getItem())), "utiliser cet objet", held);
    }

    private static boolean modDenied(ServerPlayer sp, String namespace, String action) { return modDenied(sp, namespace, action, null); }

    private static boolean modDenied(ServerPlayer sp, String namespace, String action, ItemStack held) {
        if (held != null && held.isEmpty()) return false;
        if (held != null && held.has(DataComponents.FOOD)) return false; // manger un aliment de Create reste libre
        MetiersConfig.RegleMod rule = Rules.modRule(namespace);
        if (rule == null) return false;
        Set<String> mine = Jobs.of(sp.getUUID());
        if (mine == null) return false; // Citizen Economy absent : on ne bloque personne
        for (String m : rule.metiers) if (mine.contains(m)) return false;
        tell(sp, new java.util.LinkedHashSet<>(rule.metiers), action);
        return true;
    }

    private static String ns(net.minecraft.resources.ResourceLocation id) { return id == null ? null : id.getNamespace(); }

    /** Enclume : appliquer un livre enchante sur un objet est reserve a la librairie. */
    private static boolean anvilBookDenied(ServerPlayer sp, AbstractContainerMenu menu, Slot result) {
        String metier = MetiersConfig.get().enchantementEnclume;
        if (metier == null || metier.isBlank() || result.getItem().isEmpty()) return false;
        ItemStack book = menu.slots.get(1).getItem();
        if (book.isEmpty() || !book.has(DataComponents.STORED_ENCHANTMENTS)) return false;
        Set<String> mine = Jobs.of(sp.getUUID());
        if (mine == null || mine.contains(metier)) return false;
        tell(sp, Set.of(metier), "enchanter avec un livre");
        return true;
    }

    /** Les mobs (tout sauf les joueurs) ne laissent plus tomber d'armes a leur mort. */
    public static void onMobDrops(LivingDropsEvent e) {
        if (!MetiersConfig.get().retirerArmesDesMobs || e.getEntity() instanceof Player) return;
        if (e.getEntity().level().isClientSide()) return;
        e.getDrops().removeIf(drop -> Rules.isWeapon(drop.getItem().getItem()));
    }

    /** Sortie de fabrication : hors inventaire du joueur et on ne peut pas y deposer d'objet. */
    private static boolean isOutput(Slot slot) {
        if (slot == null || slot.container instanceof Inventory) return false;
        ItemStack st = slot.getItem();
        return !st.isEmpty() && !slot.mayPlace(st);
    }

    private static boolean denied(ServerPlayer sp, ItemStack stack, String verbe) {
        Set<String> allowed = Parchemin.isScroll(stack) ? Parchemin.metiers() : Rules.allowedFor(stack);
        if (allowed.isEmpty()) return false;
        Set<String> mine = Jobs.of(sp.getUUID());
        if (mine == null) return false; // Citizen Economy absent : on ne bloque personne
        boolean hasJob = false;
        for (String m : allowed) if (mine.contains(m)) { hasJob = true; break; }
        if (!hasJob) {
            tell(sp, allowed, verbe + " « " + stack.getHoverName().getString() + " »");
            return true;
        }
        String grade = Jobs.gradeBlock(sp.getUUID(), allowed, BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        if (grade == null) return false;
        tellGrade(sp, grade, verbe + " « " + stack.getHoverName().getString() + " »");
        return true;
    }

    private static void tellGrade(ServerPlayer sp, String grade, String action) {
        long now = System.currentTimeMillis();
        Long last = LAST_MSG.get(sp.getUUID());
        if (last != null && now - last < 2500) return;
        LAST_MSG.put(sp.getUUID(), now);
        sp.sendSystemMessage(Component.literal("✦ ").withStyle(ChatFormatting.GOLD)
                .append(Component.literal("Votre grade (").withStyle(ChatFormatting.RED))
                .append(Component.literal(grade).withStyle(ChatFormatting.GOLD))
                .append(Component.literal(") ne permet pas encore de " + action + ". Demandez à votre patron.").withStyle(ChatFormatting.RED)));
    }

    private static void tell(ServerPlayer sp, Set<String> metiers, String action) {
        long now = System.currentTimeMillis();
        Long last = LAST_MSG.get(sp.getUUID());
        if (last != null && now - last < 2500) return;
        LAST_MSG.put(sp.getUUID(), now);
        StringBuilder names = new StringBuilder();
        int i = 0;
        for (String m : metiers) {
            if (i > 0) names.append(i == metiers.size() - 1 ? " ou " : ", ");
            names.append(MetiersConfig.metierName(m));
            i++;
        }
        sp.sendSystemMessage(Component.literal("✦ ").withStyle(ChatFormatting.GOLD)
                .append(Component.literal("Seuls le patron et les employés d'une entreprise de ").withStyle(ChatFormatting.RED))
                .append(Component.literal(names.toString()).withStyle(ChatFormatting.GOLD))
                .append(Component.literal(" peuvent " + action + ".").withStyle(ChatFormatting.RED)));
    }

    private static boolean bypass(ServerPlayer sp) {
        if (MetiersConfig.get().adminsPassent && sp.hasPermissions(2) && !TEST_MODE.contains(sp.getUUID())) return true;
        return Jobs.isStudent(sp.getUUID()); // les eleves de l'Academie peuvent exercer tous les metiers
    }

    private static boolean ignoredMenu(AbstractContainerMenu menu) {
        String full = menu.getClass().getName(), simple = menu.getClass().getSimpleName();
        for (String s : MetiersConfig.get().menusIgnores) if (s.equals(full) || s.equals(simple)) return true;
        return false;
    }

    private Guard() { }
}
