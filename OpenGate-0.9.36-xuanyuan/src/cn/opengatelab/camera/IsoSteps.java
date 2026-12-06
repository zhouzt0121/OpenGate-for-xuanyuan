package cn.opengatelab.camera;

import java.util.Arrays;

/** ISO steps remain within the device range and include both endpoints. */
final class IsoSteps {
    static double[] values(double min,double max){
        if(!Double.isFinite(min)||!Double.isFinite(max)||min<=0||max<min)throw new IllegalArgumentException("Invalid ISO range");
        int size=(int)Math.min(1_000_000,Math.ceil((max-min)/50.0)+2);double[] out=new double[size];int n=0;out[n++]=min;
        for(double value=Math.ceil(min/50.0)*50;value<max&&n<size-1;value+=50)if(value>min)out[n++]=value;
        if(max>min)out[n++]=max;return Arrays.copyOf(out,n);
    }
    static double nearest(double value,double min,double max,double[] values){
        int at=Arrays.binarySearch(values,value);if(at>=0)return values[at];at=-at-1;double low=at>0?values[at-1]:min,high=at<values.length?values[at]:max;
        return Math.max(min,Math.min(max,Math.abs(value-low)<=Math.abs(high-value)?low:high));
    }
}
