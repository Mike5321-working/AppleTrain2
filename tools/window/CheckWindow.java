package com.mike5321.appletrain.client.window;

import java.util.Arrays;
import static com.mike5321.appletrain.client.window.WindowRoute.*;

public final class CheckWindow {
    private static void check(boolean ok,String reason) {
        if (!ok) throw new AssertionError(reason);
    }

    private static int signature(Panorama p, long slice, int layer) {
        p.slice(slice,layer);
        check(p.used % Panorama.STRIDE == 0, "incomplete instance");
        for (int i=0;i<p.used;i+=Panorama.STRIDE) {
            for(int k=0;k<3;k++){
                check(Float.isFinite(p.data[i+k]),"non-finite position");
                check(p.data[i+3+k]>0,"invalid box");
            }
        }
        return Arrays.hashCode(Arrays.copyOf(p.data,p.used));
    }

    public static void main(String[] args) {
        // /atview review and its chapter shortcuts must sample the same world and rail positions.
        int crossings = 0;
        boolean covered = false;
        double last = 28;
        for (int tick = 0; tick <= REVIEW_SECONDS * 20; tick++) {
            Frame f = cabin(SAMPLE, tick / 20.0, true);
            double step = f.metres() - last;
            check(step >= 0 && step <= 1.20001, "cabin discontinuity");
            boolean inside = enclosure(SAMPLE, f.metres()) >= .5f;
            if (inside && !covered) crossings++;
            last = f.metres();
            covered = inside;
        }
        check(crossings == 2 && !covered, "missing tunnel or exit");
        for (Stop stop : Stop.values()) {
            double start = stop.tick() / 20.0;
            check(start >= 0 && start < REVIEW_SECONDS, "invalid jump");
            check(enclosure(SAMPLE, cabin(SAMPLE, start, true).metres()) == 0, "jump obscured");
        }
        double falls = cabin(SAMPLE, Stop.FALLS.tick() / 20.0 + 3, true).metres();
        check(Math.abs(falls - DISTRICT) < 10 && biome(SAMPLE, 1) == Region.JUNGLE, "waterfall jump");
        double tunnel = cabin(SAMPLE, Stop.TUNNEL.tick() / 20.0 + 3, true).metres();
        check(enclosure(SAMPLE, tunnel) == 1, "tunnel jump");
        double parallel = cabin(SAMPLE, Stop.PARALLEL.tick() / 20.0 + 5, true).metres();
        check(parallelDepth(parallel - 2 * DISTRICT) == 12 && biome(SAMPLE, 2) == Region.AMBER, "parallel jump");
        check(advance(108,0,5)==108,"pause");
        check(advance(advance(108,72,2),36,1)==158,"speed transition");
        for (long seed : new long[]{0,1,-981,82761,Long.MAX_VALUE,Long.MIN_VALUE}){
            var scene = new Panorama(seed,true);
            for(int i=-15;i<=15;i++) {
                check(mouth(seed,i)<exit(seed,i),"tunnel length");
                check(exit(seed,i)<mouth(seed,i+1),"tunnel overlap");
                for(int layer=0;layer<3;layer++){
                    int hash=signature(scene,i,layer);
                    scene.moving(preview(seed,i+15,true));
                    signature(scene,i-1,layer);
                    check(hash==signature(scene,i,layer),"slice depends on generation order");
                }
            }
        }
        check(signature(new Panorama(3,true),3,2)!=signature(new Panorama(6,true),3,2),"seed ignored");
        var dual = new Panorama(SAMPLE,true);
        var solo = new Panorama(SAMPLE,false);
        check(signature(dual,10,0)!=signature(solo,10,0),"missing secondary track");
        check(signature(dual,10,1)==signature(solo,10,1),"track changed landscape");
        check(signature(dual,10,2)==signature(solo,10,2),"track changed peaks");
        for(int i=-1600;i<=1600;i++){
            double q=i*.1;
            double depth=parallelDepth(q);
            check(depth>=12 && depth<=66 && depth==parallelDepth(-q),"track spacing");
            if(Math.abs(q)<43)check(depth==12,"not parallel");
        }
        int tunnels=0;
        boolean inTunnel=false;
        double previous=preview(SAMPLE,0,true).metres();
        for(int i=0;i<=PREVIEW_SECONDS*48;i++){
            var f=preview(SAMPLE,i/48.,true);
            double x=f.metres();
            check(x>=previous-1e-6 && x-previous<=21./48+1e-6,"route jumped");
            if(i>=22*48 && i<=24*48)check(Math.abs(x-320)<1e-6,"drift while stopped");
            previous=x;
            long j=(long)Math.floor(x/DISTRICT);
            boolean inside = x>=mouth(SAMPLE,j) && x<exit(SAMPLE,j);
            if(inside && !inTunnel)tunnels++;
            inTunnel=inside;
        }
        check(tunnels==2,"preview must traverse two tunnels");
        dual.moving(preview(SAMPLE,22,true));
        float[] still=Arrays.copyOf(dual.data,dual.used);
        dual.moving(preview(SAMPLE,23,true));
        check(!Arrays.equals(still,Arrays.copyOf(dual.data,dual.used)),"props stopped");
        System.out.println("PASS: review shortcuts, 558 reproducible slices, two tunnel crossings, continuous mileage, live props and double-track clearance.");
    }
}
