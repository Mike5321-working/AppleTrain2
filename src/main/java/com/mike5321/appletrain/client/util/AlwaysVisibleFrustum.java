package com.mike5321.appletrain.client.util;

import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.config.ClientConfig;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;

/**
 * Custom frustum used while the train is moving so scrolling scenery chunks outside the
 * camera frustum remain visible and do not pop in or out.
 */
public class AlwaysVisibleFrustum extends Frustum {
    public AlwaysVisibleFrustum(Matrix4f frustumMatrix, Matrix4f projectionMatrix) {
        super(frustumMatrix, projectionMatrix);
    }

    public AlwaysVisibleFrustum(Frustum frustum) {
        super(frustum);
    }

    @Override
    public boolean isVisible(AABB box) {
        if (ClientStateCache.usesLegacyScrolling()) {
            double centerY = box.getCenter().y();
            if (ClientConfig.isUltraPerfMode()) {
                return super.isVisible(box) && centerY < 148.0 && centerY > 112.0;
            }
            return centerY < 148.0 && centerY > -64.0;
        }
        return super.isVisible(box);
    }
}
