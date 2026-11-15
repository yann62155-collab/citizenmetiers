package fr.citizen.metiers.mixin;

import fr.citizen.metiers.Guard;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Empeche de retirer un objet reserve d'une case de sortie (etabli, four, fumoir, enclume, marmite...). */
@Mixin(AbstractContainerMenu.class)
public abstract class AbstractContainerMenuMixin {
    @Inject(method = "clicked", at = @At("HEAD"), cancellable = true)
    private void citizenmetiers$clicked(int slotId, int button, ClickType clickType, Player player, CallbackInfo ci) {
        if (Guard.blockClick((AbstractContainerMenu) (Object) this, slotId, clickType, player)) ci.cancel();
    }
}
