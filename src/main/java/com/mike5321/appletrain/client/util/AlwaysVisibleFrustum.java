package com.mike5321.appletrain.client.util;

import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.AABB;

/**
 * Wraps the active camera {@link Frustum} while real-chunk scenery scrolling is active so
 * staged chunks outside the unshifted camera cone still reach the chunk-offset renderer, while
 * exposing {@link #isActuallyVisible(AABB)} to cull sections accurately at their shifted positions.
 */
public final class AlwaysVisibleFrustum extends Frustum {
    private final Frustum delegate;

    public AlwaysVisibleFrustum(Frustum delegate) {
        super(delegate);
        this.delegate = delegate;
    }

    @Override
    public boolean isVisible(AABB aabb) {
        return true;
    }

    public boolean isActuallyVisible(AABB shiftedWorldBox) {
        return delegate.isVisible(shiftedWorldBox);
    }
}
