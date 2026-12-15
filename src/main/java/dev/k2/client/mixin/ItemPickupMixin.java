package dev.k2.client.mixin;
import dev.k2.client.PickupGuard;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(ItemEntity.class)
abstract class ItemPickupMixin {
    @Inject(method="playerTouch",at=@At("HEAD"),cancellable=true)
    private void k2$filterPickup(Player player,CallbackInfo ci){
        if(PickupGuard.denies(player,((ItemEntity)(Object)this).getItem()))ci.cancel();
    }
}
