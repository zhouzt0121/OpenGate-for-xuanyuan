package cn.opengatelab.camera;

import android.hardware.camera2.*;
import android.util.Range;
import java.util.*;

/** Reads advertised/native metadata. Never substitutes a requested value for measured AWB. */
final class CameraFacts {
    static final String CCT="android.colorCorrection.colorTemperature";
    static final String AWB_CCT="org.quic.camera2.statsconfigs.AWBFrameControlCCT";
    final CameraCharacteristics characteristics;final String id;
    private CaptureResult.Key<?> cctResult,awbResult;private boolean searchedResult;
    private final CaptureRequest.Key<Integer> cctRequest,tintRequest;
    final Range<Integer> kelvinRange;final float equivalentMm;
    final boolean supportsKelvin;
    @SuppressWarnings({"unchecked","rawtypes"})
    CameraFacts(String name,CameraCharacteristics c){this(name,c,null);}
 CameraFacts(String name,CameraCharacteristics c,CameraCharacteristics parent){id=name;characteristics=c;Range<Integer> range=null;float eq=0;int[] modes=null;
        for(CameraCharacteristics.Key<?> key:c.getKeys())try{String keyName=key.getName();if(!keyName.equals("android.colorCorrection.colorTemperatureRange")&&!keyName.equals("android.colorCorrection.availableModes")&&!keyName.equals("com.xiaomi.sensor.info.focalLength35mm"))continue;Object value=c.get((CameraCharacteristics.Key)key);if(key.getName().equals("android.colorCorrection.colorTemperatureRange")&&value instanceof Range)range=(Range<Integer>)value;if(key.getName().equals("android.colorCorrection.availableModes")&&value instanceof int[])modes=(int[])value;if(key.getName().equals("com.xiaomi.sensor.info.focalLength35mm"))eq=(float)number(value);}catch(Exception ignored){}
        boolean mode=false;if(modes!=null)for(int m:modes)if(m==3)mode=true;
        CaptureRequest.Key<Integer> request=null,tint=null;for(CaptureRequest.Key<?> key:c.getAvailableCaptureRequestKeys()){if(CCT.equals(key.getName()))request=(CaptureRequest.Key<Integer>)key;if("android.colorCorrection.colorTint".equals(key.getName()))tint=(CaptureRequest.Key<Integer>)key;}
 if(parent!=null){if(request==null)request=findRequestKey(parent,CCT);if(tint==null)tint=findRequestKey(parent,"android.colorCorrection.colorTint");if(range==null){Object v=byName(parent,"android.colorCorrection.colorTemperatureRange");if(v instanceof Range)range=(Range<Integer>)v;}if(modes==null){Object v=byName(parent,"android.colorCorrection.availableModes");if(v instanceof int[])modes=(int[])v;}}
        cctRequest=request;tintRequest=tint;// Some OEM HALs expose colorTemperature without advertising TRANSFORM_MATRIX (mode 3).
 supportsKelvin=request!=null&&(mode||range!=null);kelvinRange=range==null?new Range<>(1500,10000):range;
        if(eq<=0)try{eq=(float)number(c.get(new CameraCharacteristics.Key<float[]>("com.xiaomi.sensor.info.focalLength35mm",float[].class)));}catch(Exception ignored){}
        if(eq<=0&&"pandora".equals(android.os.Build.DEVICE)){if(name.equals("3"))eq=17;if(name.equals("0")||name.equals("2"))eq=23;if(name.equals("4"))eq=115;if(name.equals("1"))eq=21;}
        if(eq<=0){float[] focal=c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);android.util.SizeF sensor=c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);if(focal!=null&&focal.length>0&&sensor!=null)eq=(float)(focal[0]*43.2666153/Math.hypot(sensor.getWidth(),sensor.getHeight()));}equivalentMm=eq;
        List<CaptureResult.Key<?>> keys=c.getAvailableCaptureResultKeys();if(keys!=null)discover(keys);
    }
    @SuppressWarnings({"unchecked","rawtypes"})
 static Object byName(CameraCharacteristics c,String name){for(CameraCharacteristics.Key<?> key:c.getKeys())if(name.equals(key.getName()))try{return c.get((CameraCharacteristics.Key)key);}catch(Exception ignored){}return null;}
 static CaptureRequest.Key<Integer> findRequestKey(CameraCharacteristics c,String name){for(CaptureRequest.Key<?> key:c.getAvailableCaptureRequestKeys())if(name.equals(key.getName()))try{return (CaptureRequest.Key<Integer>)key;}catch(Exception ignored){}return null;}
 private void discover(List<CaptureResult.Key<?>> keys){for(CaptureResult.Key<?> key:keys){if(CCT.equals(key.getName()))cctResult=key;if(AWB_CCT.equals(key.getName()))awbResult=key;}}
    @SuppressWarnings({"unchecked","rawtypes"})
    int kelvin(CaptureResult result,boolean manual){if(!searchedResult){discover(result.getKeys());searchedResult=true;}int measured=readTemperature(result,awbResult);if(measured>0)return measured;return manual?readTemperature(result,cctResult):-1;}
    @SuppressWarnings({"rawtypes","unchecked"}) private int readTemperature(CaptureResult result,CaptureResult.Key key){if(key==null)return -1;try{int value=(int)Math.round(number(result.get(key)));return value>=1000&&value<=40000?value:-1;}catch(Exception ignored){return -1;}}
    void whiteBalance(CaptureRequest.Builder request,boolean manual,int kelvin,boolean locked){if(manual){if(!supportsKelvin)throw new IllegalArgumentException("此镜头未公开原生数值白平衡控制");request.set(CaptureRequest.CONTROL_AWB_MODE,CaptureRequest.CONTROL_AWB_MODE_OFF);request.set(CaptureRequest.COLOR_CORRECTION_MODE,CaptureRequest.COLOR_CORRECTION_MODE_FAST);request.set(cctRequest,kelvinRange.clamp(kelvin));if(tintRequest!=null)request.set(tintRequest,0);request.set(CaptureRequest.CONTROL_AWB_LOCK,false);}else{request.set(CaptureRequest.CONTROL_AWB_MODE,CaptureRequest.CONTROL_AWB_MODE_AUTO);request.set(CaptureRequest.COLOR_CORRECTION_MODE,CaptureRequest.COLOR_CORRECTION_MODE_FAST);if(cctRequest!=null)request.set(cctRequest,null);if(tintRequest!=null)request.set(tintRequest,null);if(Boolean.TRUE.equals(characteristics.get(CameraCharacteristics.CONTROL_AWB_LOCK_AVAILABLE)))request.set(CaptureRequest.CONTROL_AWB_LOCK,locked);}}
    static double number(Object value){if(value instanceof Number)return ((Number)value).doubleValue();if(value instanceof int[]&&((int[])value).length>0)return ((int[])value)[0];if(value instanceof float[]&&((float[])value).length>0)return ((float[])value)[0];if(value instanceof long[]&&((long[])value).length>0)return ((long[])value)[0];if(value instanceof double[]&&((double[])value).length>0)return ((double[])value)[0];return 0;}
}
