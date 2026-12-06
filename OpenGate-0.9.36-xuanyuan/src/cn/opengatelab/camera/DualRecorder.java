package cn.opengatelab.camera;

import android.hardware.camera2.*;import android.hardware.camera2.params.*;import android.os.*;import android.view.Surface;import org.json.*;import java.util.*;

/** SDR keeps both sensors open; HDR records the rear sensor only. */
final class DualRecorder implements RecordingController {
    interface Host {void controls(int index,CaptureRequest.Builder request,CameraCharacteristics capabilities)throws Exception;void started();void failed(Exception e);}
    private final CameraManager manager;private final Handler worker;private final Host host;private final CameraCaptureSession.CaptureCallback callback;
    private final CameraDevice[] cameras=new CameraDevice[2];private final CameraCaptureSession[] sessions=new CameraCaptureSession[2];private final CaptureRequest.Builder[] requests=new CaptureRequest.Builder[2];private final CameraCharacteristics[] characteristics=new CameraCharacteristics[2];
    private final Surface[] previews,monitors;private final String physical;private final VideoEncoder encoder;private HdrRouter router;private final long profile;
    private final RecordingWarmup warmup;private long configuredAt,videoReadyAt;private boolean beginning;
    private final int expected;private final boolean solo;private int configured,active;private final int frameRate;private volatile boolean closed;private JSONObject routingReport;private final boolean reusedCamera;
    DualRecorder(CameraManager cm,Handler handler,Host listener,CameraCaptureSession.CaptureCallback captures,VideoEncoder codec,int width,int height,int fps,int dynamic,int initial,String rearPhysical,Surface[] previewSurfaces,Surface[] monitorSurfaces,int rearAngle,int imageAngle,boolean mirror,boolean rearCaptureMirror,boolean single,CameraDevice readyCamera)throws Exception{
        if(dynamic!=VideoEncoder.SDR&&(!single||initial!=0))throw new IllegalArgumentException("HDR录像仅支持后置单镜头");solo=single;expected=single?1:2;reusedCamera=readyCamera!=null;
        warmup=new RecordingWarmup(dynamic!=VideoEncoder.SDR);frameRate=fps;manager=cm;worker=handler;host=listener;callback=captures;encoder=codec;active=initial;physical=rearPhysical;previews=previewSurfaces;monitors=monitorSurfaces;profile=dynamic==VideoEncoder.SDR?DynamicRangeProfiles.STANDARD:DynamicRangeProfiles.HLG10;cameras[initial]=readyCamera;try{encoder.warmup();router=new HdrRouter(codec.surface,width,height,dynamic!=VideoEncoder.SDR);router.fixedPrimary(90);router.timestamps(encoder::cameraTimestamp);router.select(initial);router.mirrorFront(mirror);router.mirrorRearCapture(rearCaptureMirror);router.displays(previews[0],monitors[0],rearAngle);router.orientation(imageAngle,rearAngle);
        // Transfer the already-open preview camera. CameraDevice ownership changes,
        // but the real-frame/AE/AWB barrier still applies to the new recording session.
        for(int index=0;index<2;index++){if(solo&&index!=initial)continue;
            characteristics[index]=manager.getCameraCharacteristics(index==0&&!physical.isEmpty()?physical:String.valueOf(index));
            if(index==initial&&readyCamera!=null){cameras[index]=readyCamera;configure(index);continue;}
            final int i=index;manager.openCamera(String.valueOf(i),new CameraDevice.StateCallback(){
                public void onOpened(CameraDevice d){if(closed){d.close();return;}cameras[i]=d;configure(i);}
                public void onDisconnected(CameraDevice d){if(!closed){d.close();host.failed(new Exception("前后摄并行采集已断开"));}}
                public void onError(CameraDevice d,int code){if(!closed){d.close();host.failed(new Exception("并行镜头 "+i+" 错误 "+code));}}
            },worker);
        }}catch(Exception e){close();throw e;}
        worker.postDelayed(()->{if(!closed&&configured<expected)host.failed(new Exception("系统未能建立前后摄并行采集"));},6000);
    }
    boolean owns(CameraDevice device){return !closed&&(cameras[0]==device||cameras[1]==device);}
    void deviceFailed(CameraDevice device,Exception error){if(owns(device))host.failed(error);}
    private OutputConfiguration output(Surface surface,int index,long dynamic,boolean noMirror){OutputConfiguration result=new OutputConfiguration(surface);result.setDynamicRangeProfile(dynamic);result.setTimestampBase(OutputConfiguration.TIMESTAMP_BASE_SENSOR);if(frameRate>30){long[] useCases=characteristics[index].get(CameraCharacteristics.SCALER_AVAILABLE_STREAM_USE_CASES);if(useCases!=null)for(long use:useCases)if(use==CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_RECORD)result.setStreamUseCase(use);}if(index==0&&!physical.isEmpty())result.setPhysicalCameraId(physical);if(noMirror)result.setMirrorMode(OutputConfiguration.MIRROR_MODE_NONE);return result;}
    private void configure(int index){try{ArrayList<OutputConfiguration> outputs=new ArrayList<>();outputs.add(output(router.input(index),index,profile,true));final CaptureRequest.Builder prepared=cameras[index].createCaptureRequest(CameraDevice.TEMPLATE_RECORD);prepared.addTarget(router.input(index));prepared.setTag(Integer.valueOf(index));host.controls(index,prepared,characteristics[index]);requests[index]=prepared;SessionConfiguration config=new SessionConfiguration(SessionConfiguration.SESSION_REGULAR,outputs,r->worker.post(r),new CameraCaptureSession.StateCallback(){public void onConfigured(CameraCaptureSession session){if(closed){session.close();return;}sessions[index]=session;try{CaptureRequest.Builder request=prepared;session.setRepeatingRequest(request.build(),new CameraCaptureSession.CaptureCallback(){@Override public void onCaptureCompleted(CameraCaptureSession cs,CaptureRequest rq,TotalCaptureResult result){if(index==active)warmup.capture(rq,result);callback.onCaptureCompleted(cs,rq,result);}@Override public void onCaptureFailed(CameraCaptureSession cs,CaptureRequest rq,CaptureFailure failure){callback.onCaptureFailed(cs,rq,failure);}},worker);if(++configured==expected){configuredAt=SystemClock.elapsedRealtime();warmup.start();awaitWarmup();}}catch(Exception e){host.failed(e);}}public void onConfigureFailed(CameraCaptureSession s){s.close();if(!closed)host.failed(new Exception("系统拒绝此画幅、HDR、双摄与监看组合"));}});config.setSessionParameters(prepared.build());config.setColorSpace(profile==DynamicRangeProfiles.STANDARD?android.graphics.ColorSpace.Named.SRGB:android.graphics.ColorSpace.Named.BT2020_HLG);cameras[index].createCaptureSession(config);}catch(Exception e){if(!closed)host.failed(e);}}
    private void awaitWarmup(){if(closed||beginning)return;try{if(warmup.ready(router.inputReadyForRecording())){beginning=true;warmup.finished();router.startEncoding(()->encoder.begin(router.latestReadyTimestamp()),encoder::videoArmed);awaitFirstVideo(0);return;}if(warmup.timedOut())throw new IllegalStateException("采集画面或色彩格式未就绪");worker.postDelayed(this::awaitWarmup,20);}catch(Exception error){host.failed(error);}}
    private void awaitFirstVideo(int attempt){if(closed)return;if(!encoder.failure().isEmpty()||!router.failure().isEmpty()){host.failed(new IllegalStateException(encoder.failure()+router.failure()));return;}if(encoder.hasVideo()){videoReadyAt=SystemClock.elapsedRealtime();host.started();return;}if(attempt>=80){host.failed(new Exception("编码器未收到可保存的首帧"));return;}worker.postDelayed(()->awaitFirstVideo(attempt+1),20);}
    void noiseReduction(boolean value){router.noiseReduction(value);}
    public void colorSnapshot(java.util.function.Consumer<HdrRouter.ColorFrame> listener){router.colorSnapshot(listener);}
    public void analysis(HdrRouter.Analysis listener){router.analysis(listener);}
    public boolean canSelect(int index){return !solo||cameras[index]!=null;}
    public void select(int index){active=index;update(false);router.select(index);}
    public void update(boolean triggerFocus){try{if(closed||sessions[active]==null)return;CaptureRequest.Builder request=requests[active];host.controls(active,request,characteristics[active]);sessions[active].setRepeatingRequest(request.build(),callback,worker);if(triggerFocus){request.set(CaptureRequest.CONTROL_AF_TRIGGER,CaptureRequest.CONTROL_AF_TRIGGER_START);sessions[active].capture(request.build(),callback,worker);request.set(CaptureRequest.CONTROL_AF_TRIGGER,CaptureRequest.CONTROL_AF_TRIGGER_IDLE);}}catch(Exception e){host.failed(e);}}
    public void zoom(float value){try{if(closed||sessions[0]==null||!physical.isEmpty())return;requests[0].set(CaptureRequest.CONTROL_ZOOM_RATIO,value);sessions[0].setRepeatingRequest(requests[0].build(),callback,worker);}catch(Exception e){host.failed(e);}}
    public void monitorErrors(java.util.function.Consumer<String> listener){router.monitorErrors(listener);}
    public void suspendRear(){if(router!=null)router.suspendRear();}
    public void rear(Surface surface,int angle,java.util.function.Consumer<Boolean> result){router.rear(surface,angle,result);}
    public void rearRotation(int angle){router.rearRotation(angle);}
    public void primaryVisible(boolean value){router.primaryVisible(value);}
    public void mirrorRear(boolean value){router.mirrorRear(value);}
    public void mirror(boolean value){router.mirrorFront(value);}
    public String failure(){return router.failure();}
    public JSONObject report(){JSONObject value=routingReport==null?router.report():routingReport;try{value.put("rearOnly",solo);value.put("reusedPreviewCamera",reusedCamera);value.put("startup",warmup.report().put("sessionsToSavedVideoMs",videoReadyAt==0?0:videoReadyAt-configuredAt));}catch(Exception ignored){}return value;}
    public void close(){if(closed)return;closed=true;if(router!=null)router.stopEncoding();for(int index=0;index<2;index++){if(sessions[index]!=null){try{sessions[index].stopRepeating();sessions[index].abortCaptures();}catch(Exception ignored){}sessions[index].close();}if(cameras[index]!=null)cameras[index].close();}if(router!=null){router.release();routingReport=router.report();}}
}
