package pl.xmxwwp.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import pl.xmxwwp.InWorldFilter;

@Pseudo
@Mixin(targets = "com.wwaypoints.render.WaypointOverlayLabelRenderer", remap = false)
public abstract class WWaypointsLabelMixin {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void hideLabels(CallbackInfo ci) {
        if (InWorldFilter.isAllHidden()) ci.cancel();
    }
}
