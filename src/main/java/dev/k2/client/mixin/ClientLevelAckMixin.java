package dev.k2.client.mixin;

import dev.k2.client.BreakAcknowledgements;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.prediction.BlockStatePredictionHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
abstract class ClientLevelAckMixin implements BreakAcknowledgements {
    @Shadow abstract BlockStatePredictionHandler getBlockStatePredictionHandler();
    @Unique private int k2$lastAck=-1;

    @Override public int k2$currentSequence(){return getBlockStatePredictionHandler().currentSequence();}
    @Override public int k2$acknowledgedSequence(){return k2$lastAck;}

    @Inject(method="handleBlockChangedAck",at=@At("TAIL"))
    private void k2$acknowledged(int sequence,CallbackInfo ci){
        k2$lastAck=Math.max(k2$lastAck,sequence);
    }
}
