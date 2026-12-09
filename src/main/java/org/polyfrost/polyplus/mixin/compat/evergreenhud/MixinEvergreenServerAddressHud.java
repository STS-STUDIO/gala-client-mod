package org.polyfrost.polyplus.mixin.compat.evergreenhud;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "org.polyfrost.evergreenhud.client.hud.ServerAddressHud", remap = false)
public abstract class MixinEvergreenServerAddressHud {

    @Inject(method = "getText", at = @At("RETURN"), cancellable = true, require = 0)
    private void polyplus$overrideReturnedText(CallbackInfoReturnable<String> cir) {
        String ret = cir.getReturnValue();
        if (ret == null || "polyfrost.org".equalsIgnoreCase(ret) || ret.contains("polyfrost")) {
            cir.setReturnValue("galaclient.com");
        }
    }

    @Inject(method = "getDefaultText", at = @At("RETURN"), cancellable = true, require = 0)
    private void polyplus$overrideDefaultText(CallbackInfoReturnable<String> cir) {
        String ret = cir.getReturnValue();
        if (ret == null || "polyfrost.org".equalsIgnoreCase(ret) || "127.0.0.1".equals(ret) || ret.contains("polyfrost")) {
            cir.setReturnValue("galaclient.com");
        }
    }
}
