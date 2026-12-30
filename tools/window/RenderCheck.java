import com.mike5321.appletrain.client.window.WindowRoute;
import com.mike5321.appletrain.client.window.WindowRenderer;
import java.nio.ByteBuffer;
import org.lwjgl.system.MemoryUtil;
import org.joml.Matrix4f;
import static org.lwjgl.opengl.GL33.*;

/** Exercise camera mirroring, state restoration and the rolling cache with a real OpenGL context. */
public final class RenderCheck {
    private static final int W = 320, H = 180;
    private static int image(WindowRenderer r, double time, boolean dual, boolean reverse) {
        var f = WindowRoute.cabin(WindowRoute.SAMPLE,time,dual);
        Matrix4f view=WindowRenderer.sideView((float)W/H);
        if(reverse) view.rotateY((float)Math.PI);
        r.render(f,view,true,0,0);
        ByteBuffer buf = MemoryUtil.memAlloc(W*H*4);
        try {
            glReadPixels(0,0,W,H,GL_RGBA,GL_UNSIGNED_BYTE,buf);
            int first = buf.getInt(0);
            int changed = 0;
            for(int i = 4; i < buf.capacity(); i+=4) if(buf.getInt(i)!=first) changed++;
            if (changed < W*H/3) throw new AssertionError("empty backdrop");
            if(glGetError()!=GL_NO_ERROR || !glIsEnabled(GL_CULL_FACE) || !glIsEnabled(GL_BLEND)
                || glIsEnabled(GL_DEPTH_TEST) || glGetBoolean(GL_DEPTH_WRITEMASK)
                || glGetInteger(GL_DEPTH_FUNC)!=GL_LEQUAL || glGetInteger(GL_CURRENT_PROGRAM)!=0
                || glGetInteger(GL_VERTEX_ARRAY_BINDING)!=0 || glGetInteger(GL_ARRAY_BUFFER_BINDING)!=0)
                throw new AssertionError("state leak");
            return buf.hashCode();
        } finally {
            MemoryUtil.memFree(buf);
        }
    }
    public static void main(String[] args) {
        try(var context=new Surface(W,H); var renderer=new WindowRenderer()){
            glEnable(GL_BLEND);
            glEnable(GL_CULL_FACE);
            glDisable(GL_DEPTH_TEST);
            glDepthMask(false);
            glDepthFunc(GL_LEQUAL);
            int train=image(renderer,28,true,false);
            int outer=image(renderer,28,true,true);
            if(train==outer) throw new AssertionError("mirrored train");
            if(train==image(renderer,28,false,false))throw new AssertionError("missing pass");
            if(outer!=image(renderer,28,false,true))throw new AssertionError("outer track leak");
            for(double t:new double[]{0,4.4,5,7,12,15.5,19,21.3,23,26,32.5})image(renderer,t,true,false);
            if(train!=image(renderer,28,true,false))throw new AssertionError("cache drift");
            System.out.println("PASS: both window directions, mode isolation, GL state and cache replay.");
        }
    }
}
