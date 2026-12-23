package pl.xmxwwp.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import pl.xmxwwp.InWorldFilter;
import xaero.common.minimap.waypoints.Waypoint;

@Pseudo
@Mixin(targets = "xaero.hud.minimap.waypoint.render.world.WaypointWorldRenderReader", remap = false)
public abstract class WaypointWorldRenderReaderMixin {
    @Inject(
            method = "isHidden(Lxaero/common/minimap/waypoints/Waypoint;Lxaero/hud/minimap/waypoint/render/world/WaypointWorldRenderContext;)Z",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 0
    )
    private void hideSyncedWaypoint(Waypoint waypoint, @Coerce Object context, CallbackInfoReturnable<Boolean> cir) {
        if (InWorldFilter.hides(waypoint.getName())) cir.setReturnValue(true);
    }
}
