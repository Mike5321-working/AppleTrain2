package com.mike5321.appletrain.client.window;

final class WindowShaders {
    private WindowShaders() {}
    static final String SKY_VERTEX = """
        #version 150
        uniform mat4 inverseView;
        out vec3 ray;
        void main(){
            vec2 p = vec2((gl_VertexID << 1) & 2,gl_VertexID & 2)*2.0-1.0;
            ray=(inverseView*vec4(p,1.,1.)).xyz;
            gl_Position=vec4(p,.99999,1.);
        }
        """;

    static final String ATMOSPHERE = """
        #version 150
        uniform vec4 climate;
        uniform float clock;
        uniform float road;
        uniform float darkness;
        out vec4 frag;
        float rand(vec3 p){
            p=fract(p*.1031);
            p+=dot(p,p.yzx+33.33);
            return fract((p.x+p.y)*p.z);
        }
        vec3 haze(){
            return mix(mix(vec3(.97,.91,.77),vec3(1.,.59,.35),climate.y),vec3(.14,.18,.31),climate.z);
        }
        vec3 lightDir(){
            return normalize(vec3(-.44,.48-.12*climate.y,-1.));
        }
        """;

    static final String SKY = ATMOSPHERE + """
        in vec3 ray;
        void main(){
            vec3 v=normalize(ray);
            float frost=climate.x, dusk=climate.y;
            vec3 zenith=mix(vec3(.12,.62,.82),vec3(.18,.46,.72),frost);
            zenith=mix(zenith,vec3(.39,.28,.55),dusk);
            float sun=max(0.,dot(v,lightDir()));
            vec3 c=mix(haze(),mix(zenith,vec3(.035,.058,.13),climate.z),smoothstep(.02,.52,v.y));
            c+=vec3(1.,.85,.57)*(.46*pow(sun,24.)+.35*pow(sun,160.)+.53*smoothstep(.9982,.9987,sun))*(1.-climate.z);
            if(v.y<0.){
                vec3 p=-8.*v/v.y;
                p.x+=road;
                float r=rand(floor(p*vec3(.75,1.,4.)+vec3(clock*.6,0.,clock*.53)));
                float bands=rand(floor(p*vec3(.17,1.,1.1)+vec3(0.,0.,clock*.37)));
                vec3 water=mix(vec3(.025,.34,.39),vec3(.21,.53,.69),frost);
                water=mix(water,vec3(.24,.24,.4),dusk);
                water=mix(water,haze(),clamp((abs(p.z)-10.)*.0065,0.,1.));
                float gleam=pow(max(0.,dot(v*vec3(1,-1,1),lightDir())),29.);
                water+=vec3(.73,.85,.81)*((r-.5)*.085+(bands-.5)*.057+.13*step(.97,r));
                water+=vec3(1.,.69,.32)*gleam*(.15+step(.69,r)*.52);
                c=water*(1.-.64*climate.z);
            }
            frag=vec4(c,1.);
        }
        """;

    static final String BOX_VERTEX = """
        #version 150
        uniform mat4 view;
        uniform vec3 origin;
        uniform float side;
        uniform float toStation;
        in vec3 low;
        in vec3 size;
        in vec4 paint;
        out vec3 p;
        out vec3 local;
        flat out vec4 color;
        flat out vec3 normal;
        const vec2 corners[6]=vec2[6](vec2(0,0),vec2(1,0),vec2(0,1),vec2(0,1),vec2(1,0),vec2(1,1));
        void main(){
            int k=gl_VertexID/6;
            vec2 uv=corners[gl_VertexID%6];
            vec3 base=low+origin;
            bool rail=paint.w==7. || paint.w>=9.;
            if(rail)base.z+=12.;
            float high=step(base[k]+.5*size[k],0.);
            vec3 t=k==0?vec3(high,uv):k==1?vec3(uv.x,high,uv.y):vec3(uv,high);
            normal=vec3(0.);
            normal[k]=high*2.-1.;
            p=base+t*size;
            if(rail) {
                float q=mod(toStation+p.x+160.,320.)-160.;
                p.z+=54.*smoothstep(43.,139.,abs(q));
            }
            local=low+t*size;
            if(paint.w>=9.) local=t*size;
            color=paint;
            gl_Position=view*vec4(p*vec3(1,1,-side),1.);
        }
        """;

    static final String BOX = ATMOSPHERE + """
        in vec3 p;
        in vec3 local;
        flat in vec4 color;
        flat in vec3 normal;
        void main(){
            int kind=int(color.w+.5);
            float d=length(p);
            float dusk=climate.y;
            vec3 rgb=color.rgb;
            float light=dot(normal,vec3(-.52,.89,-.34));
            float grain=rand(floor(local*4.));
            float mottling=rand(floor(local));
            vec3 shade=mix(vec3(.44,.53,.70),vec3(.44,.36,.56),dusk);
            vec3 tint=mix(vec3(1.22,1.14,.95),vec3(1.35,.98,.68),dusk);
            vec3 c=rgb*mix(shade,tint,clamp(.18+.74*light,0.,1.));
            c+=rgb*(.095*(grain-.5)+.084*(mottling-.5));
            c*=mix(vec3(1.),vec3(.26,.31,.55),climate.z);
            if(kind==1 || kind==10) {
                c=rgb*vec3(1.22,1.1,.93);
            } else if(kind==2) {
                float wave=rand(floor(vec3(local.x*4.,(local.y+clock*12.)*.32,0.)));
                float streak=rand(floor(vec3(local.x*2.,0.,0.)));
                c=mix(rgb*.85,vec3(.97,1.,1.),.53*wave+.28*streak);
                c+=.14*smoothstep(20.,25.,local.y);
                c*=1.-climate.z*.65;
            } else if(kind==3||kind==6||kind==8) {
                c=rgb*(.93+.1*grain)*(1.-climate.z*.47);
            } else if(kind==4) {
                c=mix(vec3(.98,.97,.98),vec3(1.,.64,.4),dusk)*(.88+.1*light)*(1.-climate.z*.76);
            } else if(kind==5) {
                float f=mod(local.x,6.);
                float a=min(f,6.-f);
                c=rgb*(.26+grain*.16+mottling*.16)+vec3(.8,.38,.105)*1.3/(1.5+a*a+pow(abs(p.y-1.3),2.));
            }
            if(kind==0 && p.z>38. && p.y>-8. && p.y<1.) {
                c+=vec3(.18,.22,.19)*max(0.,.95-abs(p.y+7.9)*1.9);
            }
            if(kind==0 && p.z>33. && p.y<0.) c*=.72+.28*smoothstep(-8.,-1.,p.y);
            if(kind!=5 && kind!=8 && kind!=1) {
                c*=1.-darkness*.8*(1.-smoothstep(4.,11.,p.z));
            }
            vec3 fog=mix(vec3(.62,.82,.9),vec3(.99,.57,.34),dusk);
            fog=mix(fog,vec3(.13,.16,.29),climate.z);
            float mist=1.-exp(-max(0.,d-15.)*(.0038+.005*climate.w));
            mist+=.14*(1.-smoothstep(0.,27.,p.y))*smoothstep(28.,120.,d);
            if(kind==4)mist*=.38;
            if(kind==1||kind==2||kind==3||kind==10)mist*=.56;
            vec3 dir=normalize(p*vec3(1.,1.,-1.));
            float glow=pow(max(0.,dot(dir,lightDir())),12.);
            c=mix(c,fog,min(.95,mist));
            c+=vec3(1.,.67,.32)*glow*min(1.,d*.009)*(.16+.17*dusk)*(1.-climate.z);
            frag=vec4(c,1.);
        }
        """;
}
