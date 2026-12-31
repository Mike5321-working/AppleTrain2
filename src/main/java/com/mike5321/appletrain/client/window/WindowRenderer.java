package com.mike5321.appletrain.client.window;

import org.joml.Matrix4f;
import org.lwjgl.opengl.GL;
import org.lwjgl.system.MemoryStack;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import static com.mike5321.appletrain.client.window.WindowRoute.*;
import static org.lwjgl.opengl.GL33.*;
import static java.lang.Math.*;

/** Instanced opaque cuboids. Requires an active render context, never accesses a game level. */
public final class WindowRenderer implements AutoCloseable {
    private record Key(long slice,int layer,boolean outer) {}
    private record Batch(int buffer,int count) {}
    private final Map<Key,Batch> cache = new HashMap<>();
    private final int sky,solid,vao,motion;
    private Panorama innerBank,outerBank;

    public WindowRenderer() {
        if (!GL.getCapabilities().OpenGL33) throw new IllegalStateException("OpenGL 3.3 required");
        sky = program(WindowShaders.SKY_VERTEX,WindowShaders.SKY);
        solid = program(WindowShaders.BOX_VERTEX,WindowShaders.BOX);
        vao=glGenVertexArrays();
        motion=glGenBuffers();
    }

    private static int compile(int type,String source) {
        int shader=glCreateShader(type);
        glShaderSource(shader,source);
        glCompileShader(shader);
        if(glGetShaderi(shader,GL_COMPILE_STATUS)==0)throw new IllegalStateException(glGetShaderInfoLog(shader));
        return shader;
    }
    static int program(String vert,String frag) {
        int id=glCreateProgram();
        int v=compile(GL_VERTEX_SHADER,vert),f=compile(GL_FRAGMENT_SHADER,frag);
        glAttachShader(id,v);
        glAttachShader(id,f);
        glBindAttribLocation(id,0,"low");
        glBindAttribLocation(id,1,"size");
        glBindAttribLocation(id,2,"paint");
        glLinkProgram(id);
        glDeleteShader(v);
        glDeleteShader(f);
        if(glGetProgrami(id,GL_LINK_STATUS)==0)throw new IllegalStateException(glGetProgramInfoLog(id));
        return id;
    }

    private void use(int id,Matrix4f matrix,Frame f,float dark) {
        glUseProgram(id);
        glUniform4f(glGetUniformLocation(id,"climate"),f.snow(),f.dusk(),f.night(),f.fog());
        glUniform1f(glGetUniformLocation(id,"clock"),(float)(f.seconds()%4096));
        glUniform1f(glGetUniformLocation(id,"road"),(float)(f.metres()%8192));
        glUniform1f(glGetUniformLocation(id,"darkness"),dark);
        try(var stack=MemoryStack.stackPush()) {
            glUniformMatrix4fv(glGetUniformLocation(id,id==sky?"inverseView":"view"),false,matrix.get(stack.mallocFloat(16)));
        }
    }

    private Batch upload(Panorama builder,int buffer,boolean streaming) {
        glBindBuffer(GL_ARRAY_BUFFER,buffer);
        glBufferData(GL_ARRAY_BUFFER,Arrays.copyOf(builder.data,builder.used),streaming?GL_STREAM_DRAW:GL_STATIC_DRAW);
        return new Batch(buffer,builder.used/Panorama.STRIDE);
    }
    private void draw(Batch batch,float dx,float eye,float dz) {
        if(batch.count==0)return;
        glBindBuffer(GL_ARRAY_BUFFER,batch.buffer);
        int stride=Panorama.STRIDE*Float.BYTES;
        glVertexAttribPointer(0,3,GL_FLOAT,false,stride,0);
        glVertexAttribPointer(1,3,GL_FLOAT,false,stride,12);
        glVertexAttribPointer(2,4,GL_FLOAT,false,stride,24);
        glUniform3f(glGetUniformLocation(solid,"origin"),dx,-eye,dz);
        glDrawArraysInstanced(GL_TRIANGLES,0,18,batch.count);
    }

    private void clearCache() {
        cache.values().forEach(b->glDeleteBuffers(b.buffer));
        cache.clear();
    }
    public static Matrix4f sideView(float aspect) {
        return new Matrix4f().perspective((float)toRadians(62),aspect,.1f,850f).rotateX((float)toRadians(-7));
    }
    private static int reach(int layer) { return switch(layer){ case 0 -> 3; case 1 -> 5; default -> 10; }; }

    /** Draw into a background pass. The caller draws the real, stationary train afterwards. */
    public void render(Frame f, Matrix4f view, boolean bothSides, float eye, float lateral) {
        render(f,view,bothSides,eye,lateral,1);
    }

    void render(Frame f, Matrix4f view, boolean bothSides, float eye, float lateral,int adjacentSide) {
        int oldProgram=glGetInteger(GL_CURRENT_PROGRAM),oldArray=glGetInteger(GL_VERTEX_ARRAY_BINDING);
        int oldBuffer=glGetInteger(GL_ARRAY_BUFFER_BINDING),oldFunc=glGetInteger(GL_DEPTH_FUNC);
        boolean cull=glIsEnabled(GL_CULL_FACE), blend=glIsEnabled(GL_BLEND);
        boolean depth=glIsEnabled(GL_DEPTH_TEST),write=glGetBoolean(GL_DEPTH_WRITEMASK);
        try {
            if(innerBank==null || innerBank.seed!=f.seed() || innerBank.parallel!=f.doubleTrack()){
                clearCache();
                innerBank=new Panorama(f.seed(),f.doubleTrack());
                outerBank=new Panorama(f.seed(),false,true);
            }
            long center=round(f.metres()/Panorama.SLICE);
            cache.entrySet().removeIf(e->{
                if(abs(e.getKey().slice-center)<=reach(e.getKey().layer)+1)return false;
                glDeleteBuffers(e.getValue().buffer);
                return true;
            });
            float dark=enclosure(f.seed(),f.metres());
            glBindVertexArray(vao);
            glDisable(GL_CULL_FACE);
            glDisable(GL_BLEND);
            glDisable(GL_DEPTH_TEST);
            glDepthMask(true);
            glClear(GL_DEPTH_BUFFER_BIT);
            use(sky,new Matrix4f(view).invert(),f,dark);
            glDrawArrays(GL_TRIANGLES,0,3);
            glEnable(GL_DEPTH_TEST);
            glDepthFunc(GL_LESS);
            use(solid,view,f,dark);
            glUniform1f(glGetUniformLocation(solid,"toStation"),(float)(f.metres()%DISTRICT));
            for(int i=0;i<3;i++){
                glEnableVertexAttribArray(i);
                glVertexAttribDivisor(i,1);
            }
            for(int side=1;side>=(bothSides?-1:1);side-=2) {
                boolean outer = bothSides && side != adjacentSide;
                Panorama builder = outer ? outerBank : innerBank;
                builder.moving(f);
                Batch animated=upload(builder,motion,true);
                glUniform1f(glGetUniformLocation(solid,"side"),side);
                float dz=lateral*side;
                draw(animated,0,eye,dz);
                for(int layer=0;layer<3;layer++){
                    for(int i=-reach(layer);i<=reach(layer);i++) {
                        Key key=new Key(center+i,layer,outer);
                        Batch batch=cache.computeIfAbsent(key,p->{
                            builder.slice(p.slice,p.layer);
                            return upload(builder,glGenBuffers(),false);
                        });
                        draw(batch,(float)-f.metres(),eye,dz);
                    }
                }
            }
        } finally {
            glClear(GL_DEPTH_BUFFER_BIT);
            glBindVertexArray(oldArray);
            glBindBuffer(GL_ARRAY_BUFFER,oldBuffer);
            glUseProgram(oldProgram);
            glDepthFunc(oldFunc);
            glDepthMask(write);
            if(!depth)glDisable(GL_DEPTH_TEST);
            if(cull)glEnable(GL_CULL_FACE);
            if(blend)glEnable(GL_BLEND);
        }
    }
    @Override public void close() {
        clearCache();
        glDeleteBuffers(motion);
        glDeleteVertexArrays(vao);
        glDeleteProgram(sky);
        glDeleteProgram(solid);
    }
}
