package cn.opengatelab.camera;

/** Measures source timestamps; it never generates or retimes video frames. */
final class FrameMeter {
    private final java.util.ArrayDeque<Long> window=new java.util.ArrayDeque<>();
    private long last=-1,maxGap,minGap=Long.MAX_VALUE,frames,estimatedMissing,lastArrival;private final int target;
    FrameMeter(int fps){target=fps;}
    synchronized void add(long ns){
        if(last>=0&&ns>last){long gap=ns-last;maxGap=Math.max(maxGap,gap);minGap=Math.min(minGap,gap);if(gap>1500000000L/target)estimatedMissing+=Math.max(0,Math.round(gap*target/1e9)-1);}
        if(ns<=last)return;last=ns;lastArrival=System.nanoTime();frames++;window.addLast(ns);while(window.size()>2&&ns-window.peekFirst()>2000000000L)window.removeFirst();
    }
    synchronized double fps(){if(window.size()<2)return 0;long idle=System.nanoTime()-lastArrival;if(idle>2000000000L)return 0;long denominator=window.peekLast()-window.peekFirst();if(idle>Math.max(100000000L,2000000000L/target))denominator+=idle;return (window.size()-1)*1e9/denominator;}
    synchronized long missing(){return estimatedMissing;}
    synchronized long minGapUs(){return minGap==Long.MAX_VALUE?0:minGap/1000;}
    synchronized long maxGapUs(){return maxGap/1000;}
    synchronized long count(){return frames;}
}
