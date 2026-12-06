package cn.opengatelab.camera;

import android.hardware.camera2.*;
import android.os.SystemClock;
import org.json.JSONObject;

/** Wait for real input and settled automatic controls, rather than always sleeping. */
final class RecordingWarmup {
    private final boolean hdr;
    private long started,finished;
    private int frames,settled,stableExposure,stableGains;private double previousExposure;private float[] previousGains;
    private boolean deadline;
    RecordingWarmup(boolean highDynamicRange){hdr=highDynamicRange;}
    void start(){started=SystemClock.elapsedRealtime();frames=settled=0;}
    void capture(CaptureRequest request,CaptureResult result){
        if(started==0||finished!=0)return;
        frames++;
        Integer aeMode=request.get(CaptureRequest.CONTROL_AE_MODE),awbMode=request.get(CaptureRequest.CONTROL_AWB_MODE);
        Integer ae=result.get(CaptureResult.CONTROL_AE_STATE),awb=result.get(CaptureResult.CONTROL_AWB_STATE);
        Long duration=result.get(CaptureResult.SENSOR_EXPOSURE_TIME);Integer iso=result.get(CaptureResult.SENSOR_SENSITIVITY);
        double measured=duration==null||iso==null?0:duration.doubleValue()*iso;
        stableExposure=measured>0&&previousExposure>0&&Math.abs(measured/previousExposure-1)<.015?stableExposure+1:0;previousExposure=measured;
        android.hardware.camera2.params.RggbChannelVector vector=result.get(CaptureResult.COLOR_CORRECTION_GAINS);
        float[] gains=vector==null?null:new float[]{vector.getRed(),vector.getGreenEven(),vector.getGreenOdd(),vector.getBlue()};boolean matching=gains!=null&&previousGains!=null;
        if(matching)for(int k=0;k<4;k++)if(gains[k]<=0||previousGains[k]<=0||Math.abs(gains[k]/previousGains[k]-1)>.01)matching=false;
        stableGains=matching?stableGains+1:0;previousGains=gains;
        boolean exposure=Integer.valueOf(CaptureRequest.CONTROL_AE_MODE_OFF).equals(aeMode)
            ||Integer.valueOf(CaptureResult.CONTROL_AE_STATE_CONVERGED).equals(ae)
            ||Integer.valueOf(CaptureResult.CONTROL_AE_STATE_LOCKED).equals(ae)
            ||Integer.valueOf(CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED).equals(ae);
        if(ae==null||ae==CaptureResult.CONTROL_AE_STATE_INACTIVE)exposure|=stableExposure>=4;
        boolean whiteBalance=awbMode!=null&&awbMode!=CaptureRequest.CONTROL_AWB_MODE_AUTO
            ||Integer.valueOf(CaptureResult.CONTROL_AWB_STATE_CONVERGED).equals(awb)
            ||Integer.valueOf(CaptureResult.CONTROL_AWB_STATE_LOCKED).equals(awb);
        if(awb==null||awb==CaptureResult.CONTROL_AWB_STATE_INACTIVE)whiteBalance|=stableGains>=4;
        settled=exposure&&whiteBalance?settled+1:0;
    }
    boolean ready(boolean inputReady){
        long elapsed=SystemClock.elapsedRealtime()-started;
        deadline=elapsed>=1200;
        return started>0&&inputReady&&frames>=3&&(deadline||elapsed>=(hdr?350:100)&&settled>=3);
    }
    boolean timedOut(){return started>0&&SystemClock.elapsedRealtime()-started>4000;}
    void finished(){finished=SystemClock.elapsedRealtime();}
    JSONObject report(){JSONObject j=new JSONObject();try{j.put("waitMs",finished==0?0:finished-started);j.put("captureFrames",frames);j.put("consecutiveSettledFrames",settled);j.put("stableExposureFrames",stableExposure);j.put("stableGainFrames",stableGains);j.put("boundedFallback",deadline);j.put("minimumWaitMs",hdr?350:100);j.put("policy","real rendered input plus settled AE/AWB, or stable applied exposure/gains when state is inactive; retain 1200ms fallback");}catch(Exception ignored){}return j;}
}
