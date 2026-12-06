package cn.opengatelab.camera;

import android.graphics.RectF;
import android.os.Build;
import android.os.SystemClock;
import android.view.SurfaceView;
import org.json.JSONObject;
import java.lang.reflect.*;
import java.util.*;

/** Public Android 17 compositor blur, confined to the display SurfaceView.
 * API 35 builds resolve the documented API 37 types at runtime. No hidden API,
 * camera readback, encoder texture, or global system setting is involved. */
final class FrostedRegions {
    private Method setter;
    private Constructor<?> rounded;
    private final float[] specs=new float[320];private int count;
    private SurfaceView target;
    private int signature=1,appliedSignature=Integer.MIN_VALUE,appliedCount;
    private long updates,maxCommitNanos;
    private String failure="";
    private float originX,originY,right,bottom,blur;

    FrostedRegions(){
        if(Build.VERSION.SDK_INT<37)return;
        try{
            rounded=Class.forName("android.view.RoundedRectBlurRegion").getConstructor(RectF.class,float[].class,float.class,float.class);
            setter=SurfaceView.class.getMethod("setBlurRegions",Collection.class);
        }catch(Exception e){failure=e.toString();}
    }
    void begin(SurfaceView view,float radius){
        target=view;count=0;blur=radius;
        originX=view.getLeft();originY=view.getTop();right=view.getRight();bottom=view.getBottom();
        signature=Objects.hash(view.getLeft(),view.getTop(),view.getWidth(),view.getHeight(),radius);
    }
    void add(RectF bounds,float corner){
        if(setter==null||rounded==null||!failure.isEmpty()||target==null||count+5>specs.length
            ||bounds.left>=right||bounds.right<=originX||bounds.top>=bottom||bounds.bottom<=originY)return;
        float[] values={bounds.left-originX,bounds.top-originY,bounds.right-originX,bounds.bottom-originY,corner};
        for(float value:values){specs[count++]=value;signature=31*signature+Float.floatToIntBits(value);}
    }
    void commit(){
        final SurfaceView view=target;
        if(view==null||setter==null||!failure.isEmpty()||signature==appliedSignature)return;
        final int hash=signature;final ArrayList<Object> snapshot=new ArrayList<>();
        try{for(int k=0;k<count;k+=5){float[] corners=new float[8];Arrays.fill(corners,specs[k+4]);snapshot.add(rounded.newInstance(new RectF(specs[k],specs[k+1],specs[k+2],specs[k+3]),corners,1f,blur));}}
        catch(Exception e){failure=e.toString();return;}
        appliedSignature=hash;
        view.post(()->{
            if(target!=view||appliedSignature!=hash||!view.isAttachedToWindow())return;
            long started=System.nanoTime();
            try{setter.invoke(view,snapshot);appliedCount=snapshot.size();updates++;}
            catch(Exception e){failure=e.toString();}
            maxCommitNanos=Math.max(maxCommitNanos,System.nanoTime()-started);
        });
    }
    void clear(SurfaceView view){
        target=null;count=0;appliedSignature=Integer.MIN_VALUE;appliedCount=0;
        if(setter!=null&&view!=null)try{setter.invoke(view,Collections.emptyList());}catch(Exception ignored){}
    }
    JSONObject report(){JSONObject j=new JSONObject();try{
        j.put("material","rounded neutral frosted glass");j.put("publicCompositorBlur",setter!=null&&failure.isEmpty());
        j.put("activeRegions",appliedCount);j.put("geometryUpdates",updates);j.put("blurRadiusPx",blur);
        j.put("maxGeometryCommitMs",maxCommitNanos/1e6);j.put("cameraReadbackForUi",false);j.put("error",failure);
    }catch(Exception ignored){}return j;}
}
