package fr.citizen.metiers;

import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

/** Citizen Metiers : reserve certaines fabrications aux membres des entreprises Citizen Economy. */
@Mod(CitizenMetiers.MOD_ID)
public final class CitizenMetiers {
    public static final String MOD_ID = "citizenmetiers";
    public static final Logger LOGGER = LogUtils.getLogger();

    public CitizenMetiers(IEventBus modBus, ModContainer container) {
        MetiersConfig.load();
        NeoForge.EVENT_BUS.addListener((ServerStartingEvent e) -> MetiersConfig.load());
        NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent e) -> MetiersCommands.register(e.getDispatcher()));
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer sp) Jobs.refresh(sp.getUUID());
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            Jobs.forget(e.getEntity().getUUID());
            Parchemin.forget(e.getEntity().getUUID());
        });
        NeoForge.EVENT_BUS.addListener(Parchemin::onRightClickItem);
        NeoForge.EVENT_BUS.addListener(Parchemin::onDamage);
        NeoForge.EVENT_BUS.addListener(Parchemin::onAnvil);
        NeoForge.EVENT_BUS.addListener(Parchemin::onGrindstone);
        NeoForge.EVENT_BUS.addListener(Parchemin::onServerTick);
        NeoForge.EVENT_BUS.addListener((PlayerInteractEvent.RightClickBlock e) -> Guard.onRightClickBlock(e));
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.living.LivingDropsEvent e) -> Guard.onMobDrops(e));
        NeoForge.EVENT_BUS.addListener((PlayerInteractEvent.RightClickItem e) -> Guard.onRightClickItem(e));
        NeoForge.EVENT_BUS.addListener((PlayerInteractEvent.EntityInteract e) -> Guard.onEntityInteract(e));
        NeoForge.EVENT_BUS.addListener((PlayerInteractEvent.EntityInteractSpecific e) -> Guard.onEntityInteractSpecific(e));
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.level.BlockEvent.EntityPlaceEvent e) -> Guard.onPlace(e));
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.EntityMountEvent e) -> Guard.onMount(e));
        LOGGER.info("Citizen Metiers charge.");
    }
}
