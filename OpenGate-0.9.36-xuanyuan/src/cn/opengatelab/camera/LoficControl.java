package cn.opengatelab.camera;

import android.hardware.camera2.*;
import org.json.*;

/** Vendor request only: echoed flags do not verify sensor activation or HDR gain. */
final class LoficControl {
    static final String NAME="com.xiaomi.sessionparams.enableLofic";
    private final CaptureRequest.Key<Integer> request;
    final boolean available;
    LoficControl(CameraCharacteristics main){boolean declared=false,listed=false;try{int[] support=main.get(new CameraCharacteristics.Key<int[]>("com.xiaomi.camera.supportedfeatures.supportVideoLofic",int[].class));declared=support!=null&&support.length>0&&support[0]==1;}catch(Exception ignored){}for(CaptureRequest.Key<?> key:main.getAvailableCaptureRequestKeys())if(NAME.equals(key.getName()))listed=true;available=declared&&listed;request=available?new CaptureRequest.Key<Integer>(NAME,Integer.class):null;}
    void apply(CaptureRequest.Builder builder,int mode,boolean mainLens,boolean logicalRear){if(request!=null&&(mainLens||logicalRear))builder.set(request,mode<0?null:(mode==1&&!mainLens?null:mode));}
    private static final CaptureResult.Key<int[]> ACTUAL=new CaptureResult.Key<int[]>(NAME,int[].class);
    private static final CaptureResult.Key<byte[]> RATIO=new CaptureResult.Key<byte[]>("com.xiaomi.stats.internal.perFrame.loficAERatioInfo",byte[].class);
    static void result(CaptureResult capture,JSONObject value){try{int[] mode=capture.get(new CaptureResult.Key<int[]>("org.codeaurora.qcamera3.sensor_meta_data.current_mode",int[].class));int[] type=capture.get(new CaptureResult.Key<int[]>("com.xiaomi.sensor.sensormode.modetype",int[].class));if(mode!=null&&mode.length>0)value.put("loficSensorMode",mode[0]);if(type!=null&&type.length>0)value.put("loficSensorModeType",type[0]);int[] actual=capture.get(ACTUAL);if(actual!=null&&actual.length>0)value.put("loficFlagReadback",actual[0]);value.put("loficActivationVerified",false);value.put("loficSignatureExclusiveToLofic",false);byte[] ratio=capture.get(RATIO);if(ratio!=null){value.put("loficNativeAeRatio",java.util.Arrays.toString(ratio));if(ratio.length>=8){float r=java.nio.ByteBuffer.wrap(ratio).order(java.nio.ByteOrder.LITTLE_ENDIAN).getFloat(4);if(Float.isFinite(r)){value.put("loficRatioSecondValue",r);value.put("loficStockSensorSignatureMatched",mode!=null&&mode.length>0&&(mode[0]==12||mode[0]==27)&&type!=null&&type.length>0&&type[0]==23&&r>0);}}}}catch(Exception ignored){}}
}
