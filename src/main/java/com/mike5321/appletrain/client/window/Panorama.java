package com.mike5321.appletrain.client.window;

import java.util.Arrays;
import java.util.SplittableRandom;

import static com.mike5321.appletrain.client.window.WindowRoute.*;
import static com.mike5321.appletrain.client.window.WindowRoute.Region.*;
import static java.lang.Math.*;

/** Geometry stream shared by the client and the offline film. Positive Z means depth from the carriage. */
final class Panorama {
    static final int STRIDE = 10, SLICE = 64;
    static final int LAMP = 1, WATER = 2, FOAM = 3, SKY_CLOUD = 4, CAVE = 5, STEAM = 6, TRACK = 7, SNOW = 8, COACH = 9, WINDOW = 10;
    static final int IRON = 0x30414c, BRASS = 0xe8a04c, WOOD = 0x814334, LIGHT = 0xffdf90;
    final long seed;
    final boolean parallel;
    private final boolean outer;
    float[] data = new float[STRIDE*512];
    int used;
    private SplittableRandom rng;

    Panorama(long seed, boolean parallel) {
        this(seed,parallel,false);
    }

    Panorama(long seed, boolean parallel, boolean outer) {
        this.outer = outer;
        this.seed = seed;
        this.parallel = parallel;
    }

    private double r() { return rng.nextDouble(); }
    private int n(int limit) { return rng.nextInt(limit); }
    private int shade(int rgb,double k) {
        int out = 0;
        for (int i=0;i<24;i+=8) out |= min(255,(int)((rgb>>i&255)*k))<<i;
        return out;
    }

    void box(double x,double y,double z,double w,double h,double d,int rgb) { box(x,y,z,w,h,d,rgb,0); }
    void box(double x,double y,double z,double w,double h,double d,int rgb,int kind) {
        if (w<=0 || h<=0 || d<=0) return;
        if (used+STRIDE > data.length) data = Arrays.copyOf(data,data.length*2);
        int i = used;
        data[i++]=(float)x; data[i++]=(float)y; data[i++]=(float)z;
        data[i++]=(float)w; data[i++]=(float)h; data[i++]=(float)d;
        data[i++]=(rgb>>16&255)/255f; data[i++]=(rgb>>8&255)/255f; data[i++]=(rgb&255)/255f;
        data[i++]=kind;
        used=i;
    }

    private double noise(double x,int stream) {
        long i=(long)floor(x);
        if (outer) stream += 300;
        double a=random(seed,i,stream);
        return a + (random(seed,i+1,stream)-a)*smooth(x-i);
    }

    // Each slice owns whole features by their base point, including geometry that crosses a slice seam.
    void slice(long index, int layer) {
        used=0;
        rng=new SplittableRandom(seed ^ (outer ? 0x35ef5ca7748L : 0) ^ index*0x9e3779b97f4a7c15L ^ layer*13807L);
        double center=index*(double)SLICE;
        long district = district(center);
        Region region=biome(seed,district);
        double local=center-district*DISTRICT;
        if (layer==2) {
            peaks(center);
            return;
        }
        if (layer==1) {
            cliffs(center,local,region);
            if (local==0 && !outer) landmark(center,region);
            if (local==0 && outer) oppositeBank(center,region);
            return;
        }
        boolean two=parallel && region==AMBER;
        foreground(center,local,region,two);
        if (two) rails(center);
        if (local==128) tunnel(mouth(seed,district),exit(seed,district));
    }

    private void peaks(double center) {
        for(int layer=0;layer<3;layer++){
            int stream=20+layer*6;
            for(double x=center-32;x<center+32;x+=4){
                double a = abs(2*noise(x/91,stream)-1);
                double ridge = 1-abs(2*noise(x/47,stream+1)-1);
                double z=282-layer*68+floor(noise(x/73,stream+2)*14)*3+2*n(3);
                double h=round((.05+.31*a+.23*ridge+.08*noise(x/12,stream+3)-layer*.088)*z/2)*2+n(3);
                h=max(8,h);
                double cap=max(0,h-(.21+layer*.02)*z+4*r());
                int rock=shade(layer==0?0x776884:layer==1?0x536078:0x344b54,.78+r()*.45);
                box(x,-12,z,4,h+12,48,rock);
                if(cap>0)box(x,h-cap,z-.5,4,cap+1,49,shade(0xeef3f6,.85+.16*r()));
                for(int j=0;j<3;j++){
                    double b=round(h*(.25+.64*r()));
                    box(x,-10,z-4-j*3,4,b+10,11,shade(rock,.9+.3*r()));
                    if(b>h-cap) box(x,b-2,z-4.1-j*3,4,3,11,0xd3e5ed);
                }
            }
        }
        for(int c=0;c<2;c++){
            double x=center-32+64*r(), y=47+75*r(), z=160+90*r();
            for(int j=0;j<6;j++)box(x+32*r(),y+floor(4*r())*2,z+6*r(),12+35*r(),1+4*r(),12,0xfff3df,SKY_CLOUD);
        }
    }

    private void cliffs(double center,double local,Region region) {
        boolean cold=region==ALPINE, green=region==JUNGLE;
        int stone=green?0x495c59:cold?0x64788b:0x644653;
        for(double x=center-32;x<center+32;x+=2){
            double stationX=local+x-center;
            double z=86+floor(20*noise(x/31,47)+5*r());
            double open=smooth((abs(stationX)-28)/57);
            double h=floor(4+open*20+13*noise(x/39,49)+7*noise(x/9,53)+3*r());
            if (green && abs(stationX)<41) h=max(h,34+floor(7*noise(x/8,51)));
            if(green&&abs(stationX)>40) h+=floor(23*noise(x/14,102));
            double edge=z-16-6*noise(x/11,50);
            for(int j=0;j<3;j++){
                double top=j==2?h:floor(h*(.05+j*.31+.24*r()));
                double depth=floor(edge+(z-edge)*j/2);
                box(x,-11,depth,2,top+11,28,shade(stone,.7+.5*r()));
                box(x,top,depth-.1,2,cold?1:2,26,cold?0xe7f7ff:shade(green?0x548242:0x9c6438,.78+.44*r()));
                for(int k=0;k<2;k++){
                    double y=-6+(top+4)*r();
                    box(x,y,depth-.5,1+n(2),.6+1.7*r(),.7,shade(stone,.65+.54*r()));
                }
                if (green&&r()<.65)box(x,top-7*r(),depth-.65,.8,7,1,shade(0x4f802e,.7+r()*.5));
                if(r()<.52 && (j==2||abs(stationX)>33))tree(x,top+1,depth+2,3+r()*8,region,false);
            }
        }
        if(green && abs(local)==64){
            double a=center+8;
            for(int k=0;k<6;k++){
                box(a+k*1.2,-8,52+random(seed,(long)a,k),1.2,35+4*random(seed,k,8),4,0x67d4dc,WATER);
                box(a+k*1.2,-7.8,51,1.8,2+random(seed,k,1),4,0xbff4f8,FOAM);
            }
            for(int k=-3;k<7;k++){
                double h=35+9*random(seed,(long)a+k,99);
                box(a+2*k,-9,56,2,h+9,31,shade(0x3f524e,.77+random(seed,(long)a+k,61)*.5));
                double edge=abs(k-1.2);
                if(edge>1.7){
                    for(int j=0;j<4;j++){
                        double height=h*(.14+j*.21)+random(seed,(long)a+k,j)*6;
                        double front=44+j*3+random(seed,(long)a+k,j)*3;
                        box(a+2*k,-9,front,2,height+9,14,shade(0x445954,.7+random(seed,k,j)*.45));
                        box(a+2*k,height,front-.2,2,1.6,10,0x507339);
                        box(a+2*k,height-3,front-.42,.42,4.4,.8,0x48752c);
                    }
                }
                box(a+2*k,h,55.7,2,2,19,0x5f8834);
                if(edge<1.7)box(a+2*k,27,53,2,9,4,0x78dce3,WATER);
            }
        }
        // Broken shoreline, leaving a deep opening around the landmark.
        for(double x=center-32;x<center+32;x+=3.2){
            double q=local+x-center;
            if(abs(q)<30 || green&&q-local>4&&q-local<20)continue;
            double d=44+floor(18*noise(x/16,70)), y=floor(-7+7*noise(x/23,72)+2*r());
            box(x,-9,d,3.21,y+9,34,shade(stone,.8+.4*r()));
            box(x,y,d,3.21,.65,34,cold?0xe4f6fc:green?0x71993e:0xb97838);
            if(r()<.85)tree(x,y+.5,d+3,4+11*r(),region,true);
        }
    }

    private void tree(double x,double y,double z,double h,Region region,boolean detail){
        double u=h/10;
        boolean frost=region==ALPINE, broad=region==JUNGLE || region==AMBER&&r()<.38;
        int leaf=shade(frost?0x205260:region==AMBER?(broad?(r()<.6?0xea7130:0xf3ad42):0x304442):
                (r()<.48?0x347a42:0x71952d),.68+.52*r());
        box(x-.34*u,y,z-.34*u,.68*u,h*.86,.68*u,0x533936);
        if(!broad){
            for(int i=0;i<4;i++) {
                double w=(4.9-1.04*i)*u, b=y+(2.1+2*i)*u;
                box(x-w/2,b,z-w/2,w,2.5*u,w,shade(leaf,.77+i*.1));
                if(frost)box(x-w*.52,b+2*u,z-w*.52,w*1.04,.63*u,w*1.04,0xf0fbff);
                if(detail)box(x-w*.64,b,z-w*.29,w*1.28,1.4*u,w*.58,leaf);
            }
            return;
        }
        for(int j=0;j<(detail?7:4);j++){
            double w=u*(2.4+2.8*r()), a=x-w*.5+(r()-.5)*5*u, b=y+h*(.58+.29*r()), c=z-w*.5+(r()-.5)*4*u;
            box(a,b,c,w,u*(1.7+1.4*r()),w,shade(leaf,.74+.5*r()));
            if(detail&&region==JUNGLE) box(a,b-u*3,c,.35*u,u*3.3,.4*u,leaf);
        }
    }

    private void foreground(double center,double local,Region region,boolean two) {
        boolean frost=region==ALPINE;
        if(!two)for(int i=0;i<6;i++){
            double x=center-32+64*r(), q=local+x-center;
            if(abs(q)<53 || abs(q)>115)continue;
            double z=23+r()*12, y=-6+floor(r()*3);
            box(x-4,-10,z,9,y+10,14,0x474655);
            box(x-4,y,z,9,.5,14,frost?0xecfaff:0x678e3c);
            tree(x,y+.4,z+2,5+8*r(),region,true);
            for(int j=0;j<10;j++){
                double a=x-4+r()*8, w=.5+2*r(), b=y-3*r(), d=z-r()*3;
                box(a,-9,d,w,b+9,5,shade(0x495360,.84+r()*.36));
                box(a,b,d,w,.45,4,frost?0xe1edf6:0x536827);
                if(!frost){
                    box(a,b+.42,d,w,.38+r(),1.4,shade(0x6b913b,.75+.54*r()));
                    if(r()<.7)box(a+.2,b+1.3,d+.1,.36,.31,.35,r()<.6?0xffad2d:0xe74339);
                }
            }
        }
        // Edge of the near viaduct. The deck remains horizontal even above sheer drops.
        box(center-32,-5.6,5,64,2,1.7,IRON);
        box(center-32,-3.64,5,64,.14,1.7,0x956444);
        box(center-32,-2.35,5.5,64,.1,.1,0x463332);
        for(int i=0;i<8;i++)box(center-32+i*8,-3.6,5.5,.17,1.38,.17,IRON);
        if(abs(local)>38){
            double x=center-18+12*r();
            box(x,-5,9,.23,7,.23,IRON);
            box(x-.1,-2.4,8.9,.43,2,.43,0x485460);
            box(x-.28,1.45,8.77,.78,.8,.7,LIGHT,LAMP);
            box(x-.38,2.25,8.67,.98,.18,.9,IRON);
            box(x-.24,1.27,8.8,.7,.18,.6,BRASS);
        }
    }

    private void tunnel(double start,double end) {
        double len=end-start;
        // A sealed bore with recessed lit niches and structural ribs. No camera cut.
        box(start,-9,5.4,len,20,2,0x232432,CAVE);
        box(start,4,0,len,2,6,0x171b24,CAVE);
        box(start,-6,0,len,3.4,6,0x1d2331,CAVE);
        for(int j=0;j<2;j++){
            double x=j==0?start:end-4;
            for(int i=0;i<9;i++){
                double w=4+r()*2;
                box(x-i*.8,-10,6+i*4,w+i*1.6,26+4*i,5,shade(0x555463,.7+r()*.45));
                for(int k=0;k<4;k++){
                    double b=x-i*.8-(j==0?1:-1)*(i+k+1)*.91, y=round(3+i*3+9*r()-k*2);
                    box(b,-10,6+i*4,3,y+10,4,shade(0x555463,.7+.4*r()));
                    box(b,y,6+i*4,3,.64,4,0x475745);
                }
            }
        }
        for(int i=0;i<len-1;i++){
            double x=start+i;
            for(int k=0;k<8;k++)box(x,-3+k,5.2,.99,.98,.25,shade(0x343744,.73+r()*.47),CAVE);
            if(i%6==0) {
                box(x,-3,4.78,.48,7,.9,0x252637,CAVE);
                box(x-.18,1.03,4.64,.83,.63,.26,0x2b2534,CAVE);
                box(x+.06,1.45,4.57,.31,.36,.3,0xffcc7b,LAMP);
                for(int k=0;k<3;k++)box(x-.1,-1+k,4.66,.66,.16,.21,0x8e5b32,CAVE);
                box(x-.16,2.7,4.15,.8,1.4,1.2,0x40404a,CAVE);
                box(x,1.26,4.58,.45,.19,.3,0xf6a556,LAMP);
            }
        }
        for(int i=0;i<3;i++)box(start,-1.7+i*.25,4.94,len,.105,.12,i==2?0xa36333:0x181822,CAVE);
    }

    private void oppositeBank(double center,Region region) {
        // The opposite window shares the same climate and portals, but looks across a forested bank.
        for (int i=-7;i<=7;i++) {
            double x=center+4*i, d=44+4*r(), y=2+floor(noise(x/16,54)*8);
            box(x,-9,d,4,9+y,36,0x50575b);
            box(x,y,d,4,1,36,region==ALPINE?0xe6f4ff:0x608034);
            tree(x+1,y+.8,d+3,6+r()*9,region,true);
        }
    }

    private void landmark(double x, Region region){
        if(region==JUNGLE) {
            power(x);
            return;
        }
        boolean alpine=region==ALPINE;
        int wall=alpine?0xa14d39:0x973d2e;
        for(int i=-4;i<=4;i++){
            double z=57+5*r()+5*abs(i);
            double a=x+i*10, b=-5+n(3);
            box(a-6,-10,z,12,10+b,27,0x655665);
            box(a-6,b,z,12,1,27,alpine?0xecfcff:0xb88253);
            if(i==0)continue;
            int floors=1+n(3);
            blockHouse(a,b+1,z+1,4,floors,i%2==0?0xe1b570:wall,alpine);
            if(i%2==0)chimney(a+2,b+floors*3.7+3,z+5,6,1.4);
        }
        blockHouse(x,-4,54,4,alpine?5:3,wall,alpine);
        if(alpine) {
            box(x-3.5,14.2,53,7,6.5,8,0x633e38);
            box(x-3.3,14.5,52.9,6.6,6,1,0xd88d5b);
            box(x-2.4,15,52.5,4.8,4.8,1,IRON);
            box(x-2.1,15.3,52.4,4.2,4.2,.6,LIGHT,LAMP);
            box(x-.17,17.25,52.2,.34,1.96,.5,IRON);
            box(x-.12,17.24,52.16,1.56,.32,.45,IRON);
            for(int i=0;i<7;i++) {
                double w=10-1.45*i;
                box(x-w/2,20.7+i,57-w/2,w,1.1,w,i%2==0?0xf6ffff:0x536275);
            }
            box(x-.24,27,56,.48,3,.48,BRASS);
            box(x-.41,29.6,55.85,.82,.84,.8,LIGHT,LAMP);
        } else {
            for(int i=0;i<2;i++) {
                double a=x+(i==0?20:-24);
                blockHouse(a,-5,47,3,5,0xe9ab75,false);
                box(a-.6,14,44,1.2,1.2,4,BRASS);
            }
        }
        for(int i=0;i<13;i++)tree(x-53+106*r(),-4,62+r()*17,5+10*r(),region,true);
        for(int i=-6;i<=6;i++){
            double a=x+i*8;
            box(a-1,-9,44,2,6,4,0x725958);
            box(a-4,-3.75,44,8,.85,4,WOOD);
            box(a-2,-4.6,44,4,1.1,4,0x62454a);
            box(a-.25,-3,44,.5,1.7,.5,IRON);
            box(a-.4,-1.4,43.85,.8,.75,.8,LIGHT,LAMP);
        }
    }

    private void blockHouse(double x,double y,double z,int radius,int floors,int wall,boolean snow){
        double w=radius*2;
        box(x-radius,y,z,w,3.7*floors,9,wall);
        for(int j=0;j<floors;j++) {
            double b=y+j*3.7;
            box(x-radius-.35,b,z-.4,w+.7,.4,9.8,0x523941);
            for(double a=x-radius+1;a<x+radius-1;a+=2.4) {
                box(a-.2,b+.85,z-.15,1.75,2.5,.25,IRON);
                box(a,b+1,z-.25,1.35,2,.35,r()<.16?0xdc8746:LIGHT,LAMP);
                box(a+.57,b+.95,z-.4,.18,2.1,.3,0x664139);
                box(a-.1,b+2.23,z-.4,1.5,.16,.35,0x664139);
            }
        }
        for(int j=0;j<=radius;j++){
            double a=x-radius-1+j,b=y+floors*3.7+j*.87;
            box(a,b,z-.9,w+2-j*2,1,10.8,snow?0x4b4349:0x266761);
            if(snow)box(a,b+.95,z-1,w+2-j*2,.35,11,0xfefeff);
        }
    }

    private void chimney(double x,double base,double z,double h,double w){
        box(x,base,z,w,h,w,0x83423b);
        for(int j=1;j<=3;j++)box(x-.2,base+h-j*1.55,z-.2,w+.4,.48,w+.4,j==2?0xd4bb93:IRON);
        box(x-.3,base+h,z-.3,w+.6,.4,w+.6,IRON);
    }

    private void power(double x) {
        // Deep reservoir, iron trusses and three independent spillways.
        box(x-39,-10,67,78,39,35,0x5e6870);
        for(int j=-1;j<=1;j++){
            double a=x+j*10;
            box(a-4.55,-9,63.4,9.1,35,4,0x65c9da,WATER);
            for(int k=0;k<7;k++)
                box(a-4.5+k*1.3,-8,63-r()*.5,1.35,33+r(),2,k%2==0?0x8ee6e4:0x5cb9ce,WATER);
            box(a-5,25,62,10,1.4,9,0x9cebea,FOAM);
            box(a-5,-8,59,10,2.8,6,0xe1ffff,FOAM);
        }
        for(int j=-2;j<2;j++){
            double a=x+j*10+5;
            box(a-1.1,-9,61,2.2,38,7,0x404955);
            for(int k=0;k<6;k++)box(a-1.35,-6+6*k,60.8,2.7,.72,7.2,0xa09076);
            box(a-.75,28,60.9,1.5,2,1.5,LIGHT,LAMP);
        }
        box(x-19,27,61,38,1.15,8,0x9a6242);
        for(int s : new int[]{-1,1}) {
            double a=x+s*24;
            int floors=4+n(2);
            double top=4.35*floors+1;
            box(a-9,-9,51,18,10,34,0x4b4c54);
            box(a-8,1,52,16,top-1,23,0xaa5137);
            for(int i=0;i<floors;i++){
                double b=1+i*4.35;
                box(a-8.5,b,51,17,.6,25,IRON);
                box(a-8.55,b+.55,50.9,17.1,.18,24,BRASS);
                for(int j=-3;j<=3;j++){
                    double c=a+j*2.12;
                    box(c-.85,b+1.1,51.52,1.7,2.8,1,0x4b393a);
                    box(c-.65,b+1.3,51.42,1.3,2.35,1,r()<.22?0xef9753:LIGHT,LAMP);
                    box(c-.8,b+2.84,51.25,1.6,.2,.3,IRON);
                    box(c-.08,b+1.17,51.25,.16,2.6,.3,IRON);
                }
            }
            for(int i=0;i<5;i++)box(a-9+i*.55,top+i*.74,50+i,18-i*1.1,.83,26-2*i,shade(0x267c74,1+i*.065));
            for(int k : new int[]{-1,1}){
                box(a+k*7.55-.5,0,50,1,top,2,0x654037);
                box(a+k*7.55-.37,0,49.7,.74,top,1,0xc88643);
                for(int j=1;j<top;j+=4)box(a+k*7.55-.6,j,49.5,1.2,.4,1.2,IRON);
            }
            chimney(a+s*4,top+1,59,10,2.8);
            chimney(a-s*1,top+2,63,6,2);
            box(a-.9,4.6,47,1.8,1.8,7,IRON);
            box(a-10,-5,52,20,1.2,4,0x473638);
            for(int k=0;k<8;k++)tree(a+s*(10+8*r()),-5,54+r()*9,6+r()*9,JUNGLE,true);
        }
    }

    private void rails(double center){
        // Deform track and carriage vertices with the same curve in the vertex shader.
        for(int i=0;i<64;i++){
            double x=center-32+i;
            box(x,-4.55,-2,1,1.05,4,IRON,TRACK);
            box(x,-3.5,-1.85,.81,.21,3.7,0x84594a,TRACK);
            for(double sign:new double[]{-1,1})box(x,-3.3,sign*1.13-.1,1,.24,.2,0xb9a9a2,TRACK);
            if(i%12==0)box(x,-10,-1.35,1.6,5.5,2.7,0x544e54,TRACK);
        }
    }

    // Dynamic props use the animation clock, independently of train speed.
    void moving(Frame f) {
        used=0;
        double t=f.seconds(), x=f.metres();
        long d=district(x);
        double delta=d*DISTRICT-x;
        Region biome=biome(seed,d);
        rng=new SplittableRandom(seed+d);
        if(!outer && biome==JUNGLE) {
            for(int s:new int[]{-1,1}){
                double a=delta+s*24;
                rotor(a,5.5,46.4,t*.48*s,7.6,true);
                for(int j=0;j<12;j++){
                    double u=(r()+t*.16)%1, w=.6+u*2;
                    box(a+s*4+1+u*u*11,28+u*12,59,w,w*.78,w,0xc3d3cd,STEAM);
                }
            }
            for(int i=0;i<90;i++) {
                double u=(r()+t*(.4+r()*.45))%1, w=.25+r()*.92;
                box(delta-15+r()*30,-7.4+sin(PI*u)*r()*3,54+8*r(),w,w*.82,w,0xd2f7f9,FOAM);
            }
        } else if(!outer && biome==AMBER) {
            for(int i=0;i<2;i++)rotor(delta+(i==0?20:-24),14.5,44,t*.65+2*i,10,false);
            if(parallel)train(x-d*DISTRICT);
        }
        long tunnel=(long)floor(x/DISTRICT);
        if(f.snow()>.001 && (x<mouth(seed,tunnel) || x>exit(seed,tunnel)))for(int i=0;i<1050*f.snow();i++){
            double z=3+38*r(), w=.025+r()*.078;
            double a=90*((r()-x/90-t*.022)%1+1)%90-45;
            double b=50*((r()-t*(.04+.065*r()))%1+1)%50-25;
            box(a,b,z,w,w*1.1,w,0xf7ffff,SNOW);
        }
    }

    private void rotor(double x,double y,double z,double angle,double radius,boolean wheel){
        if(wheel)for(int i=0;i<52;i++){
            double a=angle+i*PI/26;
            double u=x+radius*cos(a), v=y+radius*sin(a);
            box(u-.68,v-.68,z,1.36,1.36,2.8,i%2==0?0x542e28:0x7b4326);
            box(u-.53,v-.53,z-.23,1.06,1.06,.3,0xdd9144);
        }
        int count=wheel?8:4;
        for(int i=0;i<count;i++){
            double a=angle+i*2*PI/count;
            for(double b=0;b<radius;b+=.62){
                double u=x+b*cos(a)-.4,v=y+b*sin(a)-.4;
                box(u,v,z,.85,.85,1.4,0x753d27);
                if(!wheel && b>2)for(double j=.68;j<2.4;j+=.73)
                    box(u-sin(a)*j,v+cos(a)*j,z,.89,.89,.45,0xffe0a3);
            }
        }
        box(x-1.45,y-1.45,z-.5,2.9,2.9,2.5,IRON);
        box(x-.87,y-.87,z-.84,1.74,1.74,.5,BRASS);
    }

    private void train(double q){
        // Visual overtaking event, driven by mileage rather than wall time.
        double nose=15+q*.32+copySign(max(0,abs(q)-18)*.66,q);
        for(int i=0;i<3;i++){
            double x=nose-17.4*i;
            double z=0;
            if(abs(x-8)>155)continue;
            int first=used;
            int paint=i==0?0x126563:0x8b2e29;
            box(x-17,-2.28,z-1.54,17,.61,3.08,0x1e202c);
            box(x-16.8,-1.7,z-1.55,16.6,3.77,3.1,paint);
            box(x-16.98,2.04,z-1.69,16.96,.32,3.38,0x313242);
            box(x-16.84,2.36,z-1.31,16.68,.23,2.62,0x475359);
            box(x-16.8,-.43,z-1.58,16.6,2.15,3.16,0xefd297);
            for(double y:new double[]{-1.52,-.64,1.8})box(x-16.87,y,z-1.62,16.7,.092,3.24,0xe6a452);
            for(int j=0;j<8;j++){
                double u=x-16.23+2*j;
                box(u,-.22,z-1.65,1.49,1.75,.14,0x473338);
                box(u+.09,-.12,z-1.68,1.31,1.53,.12,j%4==1?0xee9145:LIGHT,LAMP);
                box(u+.02,1.04,z-1.73,1.42,.086,.1,IRON);
                if(j%3!=0) {
                    box(u+.46,.25,z-1.72,.45,.42,.08,0x533839);
                    box(u+.37,-.09,z-1.72,.65,.38,.08,0x3a343e);
                }
            }
            for(double k:new double[]{-15,-12.7,-4.3,-2}){
                box(x+k-.88,-3.08,z-1.34,1.76,1.21,2.68,0x1a1e29);
                box(x+k-.5,-2.88,z-1.39,1,.86,.1,0x62616b);
            }
            if(i==0){
                box(x-.01,-1.7,z-1.4,.45,1.55,2.8,BRASS);
                box(x-3,2.53,z-.61,1.4,1.05,1.22,IRON);
                box(x-3.17,3.49,z-.73,1.74,.22,1.46,BRASS);
                box(x-.21,-.74,z-1.58,.56,.48,.35,LIGHT,LAMP);
                box(x-.35,-1.91,z-1.68,.9,.31,3.36,IRON);
                box(x-3.45,2.45,z-1.55,2.07,.32,3.1,BRASS);
            }
            for(int j=0;j<7;j++){
                double u=x-14.5+j*2;
                box(u,-1.15,z-1.618,.16,.16,.08,BRASS);
                box(u,2.58,z-.6,1.35,.27,1.2,IRON);
            }
            box(x-9.55,-1.45,z-1.67,2.1,.78,.14,BRASS);
            box(x-9.42,-1.35,z-1.71,1.84,.57,.14,IRON);
            for(int j=0;j<=i;j++)box(x-8.6+(j-i*.5)*.38,-1.24,z-1.75,.15,.37,.12,LIGHT,LAMP);
            box(x-17.6,-2,z-.4,.8,.35,.8,IRON);
            for(int j=first+9;j<used;j+=STRIDE) {
                data[j]=data[j]==LAMP?WINDOW:COACH;
            }
        }
    }
}
