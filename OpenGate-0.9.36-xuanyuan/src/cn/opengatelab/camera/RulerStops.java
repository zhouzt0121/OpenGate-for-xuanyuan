package cn.opengatelab.camera;

import java.util.ArrayList;
import java.util.Arrays;

/** Values shown on a manual ruler are the values it can select. */
final class RulerStops {
    static double[] uniform(double min,double max,double step){
        if(!Double.isFinite(min)||!Double.isFinite(max)||!Double.isFinite(step)||max<min||step<=0)throw new IllegalArgumentException("Invalid ruler range");
        ArrayList<Double> out=new ArrayList<>();out.add(min);
        long first=(long)Math.ceil(min/step-1e-9),last=(long)Math.floor(max/step+1e-9);
        if(last-first>100000)throw new IllegalArgumentException("Too many ruler steps");
        double epsilon=Math.max(1e-9,step*1e-7);
        for(long i=first;i<=last;i++){double value=i*step;if(value>min+epsilon&&value<max-epsilon)out.add(value);}
        if(max>min+epsilon)out.add(max);double[] result=new double[out.size()];for(int i=0;i<result.length;i++)result[i]=out.get(i);return result;
    }
    static double[] within(double min,double max,double[] source){
        ArrayList<Double> out=new ArrayList<>();out.add(min);
        for(double v:source)if(v>min&&v<max)out.add(v);
        if(max>min)out.add(max);double[] result=new double[out.size()];for(int i=0;i<result.length;i++)result[i]=out.get(i);return result;
    }
    static double nearest(double value,double[] stops){
        int at=Arrays.binarySearch(stops,value);if(at>=0)return stops[at];at=-at-1;
        if(at==0)return stops[0];if(at==stops.length)return stops[stops.length-1];
        return value-stops[at-1]<=stops[at]-value?stops[at-1]:stops[at];
    }
}
