package com.mike5321.appletrain.client.window;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import net.minecraft.client.Minecraft;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryStack;
import static org.lwjgl.opengl.GL33.*;

/** Keep the vanilla/Create colour and depth of the cabin. Only replace the view beyond it. */
final class CabinPass implements AutoCloseable {
    private static final String VERTEX = """
        #version 150
        void main() {
            vec2 p=vec2((gl_VertexID << 1)&2,gl_VertexID&2);
            gl_Position=vec4(p*2.-1.,0.,1.);
        }
        """;
    private static final String FOREGROUND = """
        #version 150
        uniform sampler2D scene;
        uniform sampler2D depth;
        uniform mat4 inverseCamera;
        uniform vec3 tint;
        out vec4 frag;
        void main() {
            ivec2 pixel = ivec2(gl_FragCoord.xy);
            float z = texelFetch(depth,pixel,0).r;
            vec2 uv = gl_FragCoord.xy / vec2(textureSize(depth,0));
            vec4 pos = inverseCamera * vec4(uv*2.-1.,z*2.-1.,1.);
            vec3 rel = pos.xyz / pos.w;
            // The Valley coach runs along X. Its walls span three blocks.
            if (z>=1. || abs(rel.x)>7.75 || abs(rel.z)>2.05 || rel.y < -2.15 || rel.y > 2.75) discard;
            frag=vec4(texelFetch(scene,pixel,0).rgb*tint,1.);
        }
        """;

    private final int program = WindowRenderer.program(VERTEX, FOREGROUND);
    private final int vao = glGenVertexArrays();
    private RenderTarget output;

    void draw(WindowRenderer renderer, WindowRoute.Frame frame, Matrix4f projection, Matrix4f rotation, int side) {
        RenderTarget scene = Minecraft.getInstance().getMainRenderTarget();
        int width = scene.width, height = scene.height;
        if (width<=0 || height<=0) return;
        int oldRead = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
        int oldDraw = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        int oldProgram = glGetInteger(GL_CURRENT_PROGRAM), oldArray = glGetInteger(GL_VERTEX_ARRAY_BINDING);
        int active = glGetInteger(GL_ACTIVE_TEXTURE);
        boolean depth = glIsEnabled(GL_DEPTH_TEST), blend = glIsEnabled(GL_BLEND), cull = glIsEnabled(GL_CULL_FACE);
        glActiveTexture(GL_TEXTURE0);
        int texture0 = glGetInteger(GL_TEXTURE_BINDING_2D);
        glActiveTexture(GL_TEXTURE1);
        int texture1 = glGetInteger(GL_TEXTURE_BINDING_2D);
        glActiveTexture(active);
        try {
            if (output==null) output = new TextureTarget(width,height,true,Minecraft.ON_OSX);
            else if (output.width!=width || output.height!=height) output.resize(width,height,Minecraft.ON_OSX);
            output.bindWrite(false);
            Matrix4f vp = new Matrix4f(projection).m22(-1.0001f).mul(rotation).rotateY((float)Math.PI);
            renderer.render(frame,vp,true,0,0,side);
            glDisable(GL_DEPTH_TEST);
            glDisable(GL_BLEND);
            glDisable(GL_CULL_FACE);
            glUseProgram(program);
            glBindVertexArray(vao);
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D,scene.getColorTextureId());
            glUniform1i(glGetUniformLocation(program,"scene"),0);
            glActiveTexture(GL_TEXTURE1);
            glBindTexture(GL_TEXTURE_2D,scene.getDepthTextureId());
            glUniform1i(glGetUniformLocation(program,"depth"),1);
            try (var stack=MemoryStack.stackPush()) {
                Matrix4f inv = new Matrix4f(projection).mul(rotation).invert();
                glUniformMatrix4fv(glGetUniformLocation(program,"inverseCamera"),false,inv.get(stack.mallocFloat(16)));
            }
            float bore=WindowRoute.enclosure(frame.seed(),frame.metres());
            float warm=frame.dusk()*(1-bore);
            float lamp=(float)(.09*Math.cos(frame.metres()*Math.PI/3))*bore;
            glUniform3f(glGetUniformLocation(program,"tint"),1+.14f*warm-.41f*bore+lamp,
                    1-.08f*warm-.56f*bore+lamp*.58f,1-.22f*warm-.61f*bore+lamp*.2f);
            glDrawArrays(GL_TRIANGLES,0,3);
            glBindFramebuffer(GL_READ_FRAMEBUFFER,output.frameBufferId);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,scene.frameBufferId);
            glBlitFramebuffer(0,0,width,height,0,0,width,height,GL_COLOR_BUFFER_BIT,GL_NEAREST);
        } finally {
            glBindFramebuffer(GL_READ_FRAMEBUFFER,oldRead);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,oldDraw);
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D,texture0);
            glActiveTexture(GL_TEXTURE1);
            glBindTexture(GL_TEXTURE_2D,texture1);
            glActiveTexture(active);
            glUseProgram(oldProgram);
            glBindVertexArray(oldArray);
            if(depth)glEnable(GL_DEPTH_TEST); else glDisable(GL_DEPTH_TEST);
            if(blend)glEnable(GL_BLEND); else glDisable(GL_BLEND);
            if(cull)glEnable(GL_CULL_FACE); else glDisable(GL_CULL_FACE);
        }
    }

    @Override public void close() {
        if (output!=null) output.destroyBuffers();
        glDeleteProgram(program);
        glDeleteVertexArrays(vao);
    }
}
