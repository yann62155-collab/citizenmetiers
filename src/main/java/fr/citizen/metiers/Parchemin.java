package fr.citizen.metiers;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.AnvilUpdateEvent;
import net.neoforged.neoforge.event.GrindstoneEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Parchemin de teleportation : papier vanilla marque (custom_data), donc aucun mod requis chez les joueurs.
 * Clic droit -> incantation (ne pas bouger, ne pas etre blesse) -> teleportation au spawn du monde.
 * Nombre d'utilisations porte par la durabilite (max_damage). Fabrication reservee au potionniste (Guard).
 */
public final class Parchemin {
    public static final String TAG_KEY = "citizenmetiers";
    public static final String TAG_VALUE = "parchemin_teleportation";

    private record Cast(InteractionHand hand, Vec3 start, int ticksLeft, int total) { }

    private static final Map<UUID, Cast> CASTS = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> COOLDOWN = new ConcurrentHashMap<>();

    public static boolean isScroll(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.is(Items.PAPER)) return false;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && TAG_VALUE.equals(data.copyTag().getString(TAG_KEY));
    }

    public static Set<String> metiers() {
        MetiersConfig.ParcheminConfig p = MetiersConfig.get().parchemin;
        return p == null || p.metiers == null ? Set.of("potionniste") : Set.copyOf(p.metiers);
    }

    private static MetiersConfig.ParcheminConfig cfg() {
        MetiersConfig.ParcheminConfig p = MetiersConfig.get().parchemin;
        return p == null ? new MetiersConfig.ParcheminConfig() : p;
    }

    private static int maxUses() { return Math.max(1, cfg().utilisations); }

    /** Un parchemin neuf (meme aspect que celui de la recette). */
    public static ItemStack create() {
        ItemStack st = new ItemStack(Items.PAPER);
        CompoundTag tag = new CompoundTag();
        tag.putString(TAG_KEY, TAG_VALUE);
        st.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        st.set(DataComponents.MAX_STACK_SIZE, 1);
        st.set(DataComponents.MAX_DAMAGE, maxUses());
        st.set(DataComponents.DAMAGE, 0);
        st.set(DataComponents.CUSTOM_NAME, Component.literal("Parchemin de téléportation")
                .withStyle(s -> s.withItalic(false).withColor(ChatFormatting.LIGHT_PURPLE)));
        st.set(DataComponents.RARITY, Rarity.RARE);
        st.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        updateLore(st);
        return st;
    }

    private static int remaining(ItemStack st) {
        int max = st.getOrDefault(DataComponents.MAX_DAMAGE, maxUses());
        return Math.max(0, max - st.getOrDefault(DataComponents.DAMAGE, 0));
    }

    private static void updateLore(ItemStack st) {
        int max = st.getOrDefault(DataComponents.MAX_DAMAGE, maxUses());
        st.set(DataComponents.LORE, new ItemLore(List.of(
                line("Vendu par les potionnistes du royaume", ChatFormatting.DARK_PURPLE),
                line("Clic droit : téléportation au spawn", ChatFormatting.GRAY),
                line("Restez immobile pendant l'incantation", ChatFormatting.GRAY),
                line("Utilisations restantes : " + remaining(st) + "/" + max, ChatFormatting.GOLD))));
    }

    private static Component line(String s, ChatFormatting c) {
        return Component.literal(s).withStyle(st -> st.withItalic(false).withColor(c));
    }

    // ---------------------------------------------------------------- evenements

    public static void onRightClickItem(PlayerInteractEvent.RightClickItem e) {
        if (!isScroll(e.getItemStack())) return;
        e.setCanceled(true);
        e.setCancellationResult(InteractionResult.SUCCESS);
        if (!(e.getEntity() instanceof ServerPlayer sp)) return;
        if (CASTS.containsKey(sp.getUUID())) return;
        // un parchemin cree par une ancienne version ou une recette modifiee : on remet le texte a jour
        updateLore(e.getItemStack());
        long now = System.currentTimeMillis();
        Long until = COOLDOWN.get(sp.getUUID());
        if (until != null && until > now) {
            actionBar(sp, "Le parchemin se recharge encore " + (int) Math.ceil((until - now) / 1000.0) + " s…", ChatFormatting.RED);
            return;
        }
        int ticks = Math.max(0, cfg().incantationSecondes) * 20;
        CASTS.put(sp.getUUID(), new Cast(e.getHand(), sp.position(), ticks, ticks));
        sp.serverLevel().playSound(null, sp.blockPosition(), SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.PLAYERS, 1f, 0.8f);
        if (ticks > 0) actionBar(sp, "Incantation… ne bougez pas (" + cfg().incantationSecondes + " s)", ChatFormatting.LIGHT_PURPLE);
    }

    public static void onDamage(LivingIncomingDamageEvent e) {
        if (e.getEntity() instanceof ServerPlayer sp && CASTS.remove(sp.getUUID()) != null) {
            actionBar(sp, "Incantation interrompue : vous avez été blessé !", ChatFormatting.RED);
        }
    }

    /** Empeche de reparer/combiner les parchemins a l'enclume ou a la meule. */
    public static void onAnvil(AnvilUpdateEvent e) {
        if (isScroll(e.getLeft()) || isScroll(e.getRight())) e.setCanceled(true);
    }

    public static void onGrindstone(GrindstoneEvent.OnPlaceItem e) {
        if (isScroll(e.getTopItem()) || isScroll(e.getBottomItem())) e.setCanceled(true);
    }

    public static void onServerTick(ServerTickEvent.Post e) {
        if (CASTS.isEmpty()) return;
        MinecraftServer server = e.getServer();
        Iterator<Map.Entry<UUID, Cast>> it = CASTS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Cast> en = it.next();
            ServerPlayer sp = server.getPlayerList().getPlayer(en.getKey());
            Cast c = en.getValue();
            if (sp == null || !sp.isAlive()) { it.remove(); continue; }
            ItemStack held = sp.getItemInHand(c.hand());
            if (!isScroll(held)) { it.remove(); actionBar(sp, "Incantation interrompue.", ChatFormatting.RED); continue; }
            if (sp.position().distanceToSqr(c.start()) > 0.36) {
                it.remove();
                actionBar(sp, "Incantation interrompue : vous avez bougé.", ChatFormatting.RED);
                continue;
            }
            ServerLevel lvl = sp.serverLevel();
            lvl.sendParticles(ParticleTypes.PORTAL, sp.getX(), sp.getY() + 1, sp.getZ(), 12, 0.4, 0.8, 0.4, 0.4);
            if (c.ticksLeft() > 0) {
                if (c.ticksLeft() % 20 == 0) {
                    actionBar(sp, "Incantation… " + (c.ticksLeft() / 20) + " s", ChatFormatting.LIGHT_PURPLE);
                }
                en.setValue(new Cast(c.hand(), c.start(), c.ticksLeft() - 1, c.total()));
                continue;
            }
            it.remove();
            teleport(sp, held);
        }
    }

    private static void teleport(ServerPlayer sp, ItemStack held) {
        MetiersConfig.ParcheminConfig p = cfg();
        ServerLevel overworld = sp.server.overworld();
        double x, y, z;
        if (p.destination != null && p.destination.size() >= 3) {
            x = p.destination.get(0); y = p.destination.get(1); z = p.destination.get(2);
        } else {
            BlockPos spawn = overworld.getSharedSpawnPos();
            BlockPos top = overworld.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, spawn);
            x = spawn.getX() + 0.5; y = Math.max(top.getY(), overworld.getMinBuildHeight() + 1); z = spawn.getZ() + 0.5;
        }
        ServerLevel from = sp.serverLevel();
        from.sendParticles(ParticleTypes.REVERSE_PORTAL, sp.getX(), sp.getY() + 1, sp.getZ(), 60, 0.5, 1, 0.5, 0.2);
        from.playSound(null, sp.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1f, 1f);

        sp.teleportTo(overworld, x, y, z, sp.getYRot(), sp.getXRot());
        sp.fallDistance = 0;
        overworld.playSound(null, BlockPos.containing(x, y, z), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1f, 1f);
        overworld.sendParticles(ParticleTypes.REVERSE_PORTAL, x, y + 1, z, 60, 0.5, 1, 0.5, 0.2);

        if (!sp.isCreative()) {
            int dmg = held.getOrDefault(DataComponents.DAMAGE, 0) + 1;
            int max = held.getOrDefault(DataComponents.MAX_DAMAGE, maxUses());
            if (dmg >= max) {
                held.shrink(1);
                overworld.playSound(null, sp.blockPosition(), SoundEvents.ITEM_BREAK, SoundSource.PLAYERS, 1f, 1f);
                sp.sendSystemMessage(line("✦ Votre parchemin de téléportation s'est consumé (" + max + "/" + max + " utilisations).", ChatFormatting.GOLD));
            } else {
                held.set(DataComponents.DAMAGE, dmg);
                updateLore(held);
                actionBar(sp, "Téléporté au spawn — " + (max - dmg) + "/" + max + " utilisations restantes", ChatFormatting.GOLD);
            }
        }
        int cd = Math.max(0, p.delaiSecondes);
        if (cd > 0) COOLDOWN.put(sp.getUUID(), System.currentTimeMillis() + cd * 1000L);
    }

    public static void forget(UUID id) { CASTS.remove(id); }

    private static void actionBar(ServerPlayer sp, String msg, ChatFormatting c) {
        sp.displayClientMessage(Component.literal(msg).withStyle(c), true);
    }

    private Parchemin() { }
}
