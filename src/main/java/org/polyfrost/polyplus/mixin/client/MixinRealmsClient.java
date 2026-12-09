package org.polyfrost.polyplus.mixin.client;

//? if >= 1.21.5 {
import com.mojang.realmsclient.client.RealmsClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import org.polyfrost.polyplus.client.utils.SessionTokens;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

@Mixin(RealmsClient.class)
public class MixinRealmsClient {
    @Inject(method = "fetchFeatureFlags", at = @At("HEAD"), cancellable = true)
    private void polyplus$skipOfflineFeatureFlags(CallbackInfoReturnable<Set<String>> cir) {
        Minecraft mc = Minecraft.getInstance();
        User user = mc != null ? mc.getUser() : null;
        if (user == null || !SessionTokens.isLikelyMojangToken(user.getAccessToken())) {
            cir.setReturnValue(Set.of());
        }
    }
}
//?}
