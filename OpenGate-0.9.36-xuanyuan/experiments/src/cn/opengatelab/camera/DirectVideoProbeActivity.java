package cn.opengatelab.camera;

import android.app.Activity;
import android.os.*;
import android.hardware.camera2.*;
import android.hardware.camera2.params.*;
import android.graphics.ColorSpace;
import android.util.Range;
import android.widget.TextView;
import java.io.*;
import java.util.*;
import org.json.*;

/** DUMP-only, regular-session producer→hardware-encoder probe. No vendor modes. */
public class DirectVideoProbeActivity extends Activity {
    private HandlerThread thread;private Handler worker;
    private CameraDevice camera;private CameraCaptureSession session;
    private VideoEncoder encoder;private ParcelFileDescriptor fd;
    private boolean finished;private String name;
    private long frames,firstTimestamp,lastTimestamp;
    private final JSONObject report=new JSONObject();
    private final ArrayList<CaptureResult.Key<?>> modeKeys=new ArrayList<>();
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        TextView label=new TextView(this);label.setText("正在核验相机原生读出，约数秒后结束");setContentView(label);
        thread=new HandlerThread("Direct-Video-Probe");thread.start();worker=new Handler(thread.getLooper());worker.post(()->setup());
    }
    private void setup(){try{
        String physical=getIntent().getStringExtra("physical");if(physical==null)physical="2";
        String id=physical.equals("1")?"1":"0";
        int rate=getIntent().getIntExtra("fps",30),dynamic=getIntent().getIntExtra("dynamic",0);
        int width=getIntent().getIntExtra("width",7680),height=getIntent().getIntExtra("height",4320);
        name="direct-"+physical+"-"+width+"-"+dynamic+"-"+rate;
        report.put("camera",id);report.put("physical",physical);report.put("requestedSize",width+"x"+height);report.put("fps",rate);report.put("dynamic",dynamic);
        CameraManager manager=(CameraManager)getSystemService(CAMERA_SERVICE);
        manager.getCameraCharacteristics(id).getPhysicalCameraIds();
        CameraCharacteristics caps=manager.getCameraCharacteristics(physical);
        report.put("nativeModeTable",Arrays.toString(caps.get(new CameraCharacteristics.Key<int[]>("org.quic.camera2.sensormode.info.SensorModeTable",int[].class))));
        fd=ParcelFileDescriptor.open(new File(getExternalFilesDir(null),name+".mp4"),ParcelFileDescriptor.MODE_CREATE|ParcelFileDescriptor.MODE_TRUNCATE|ParcelFileDescriptor.MODE_READ_WRITE);
        encoder=new VideoEncoder(this,fd.getFileDescriptor(),width,height,rate,120000000,dynamic,false,0);encoder.warmup();
        final String selected=physical;
        manager.openCamera(id,new CameraDevice.StateCallback(){
            @Override public void onOpened(CameraDevice device){camera=device;try{
                OutputConfiguration output=new OutputConfiguration(encoder.surface);
                output.setDynamicRangeProfile(dynamic==0?DynamicRangeProfiles.STANDARD:DynamicRangeProfiles.HLG10);
                output.setTimestampBase(OutputConfiguration.TIMESTAMP_BASE_SENSOR);output.setMirrorMode(OutputConfiguration.MIRROR_MODE_NONE);
                if(!id.equals("1"))output.setPhysicalCameraId(selected);
                long[] uses=caps.get(CameraCharacteristics.SCALER_AVAILABLE_STREAM_USE_CASES);
                if(uses!=null)for(long use:uses)if(use==CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_RECORD)output.setStreamUseCase(use);
                CaptureRequest.Builder request=camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);request.addTarget(encoder.surface);
                request.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,new Range<>(rate,rate));request.set(CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO);
                request.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,0);request.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,0);request.set(CaptureRequest.SCALER_ROTATE_AND_CROP,0);request.set(CaptureRequest.CONTROL_AUTOFRAMING,0);request.set(CaptureRequest.CONTROL_ZOOM_RATIO,1f);
                SessionConfiguration config=new SessionConfiguration(SessionConfiguration.SESSION_REGULAR,Collections.singletonList(output),task->worker.post(task),new CameraCaptureSession.StateCallback(){
                    @Override public void onConfigured(CameraCaptureSession configured){session=configured;try{
                        session.setRepeatingRequest(request.build(),new CameraCaptureSession.CaptureCallback(){
                            @Override public void onCaptureCompleted(CameraCaptureSession s,CaptureRequest q,TotalCaptureResult result){try{
                                Long timestamp=result.get(CaptureResult.SENSOR_TIMESTAMP);if(timestamp!=null){encoder.cameraTimestamp(timestamp);if(firstTimestamp==0)firstTimestamp=timestamp;lastTimestamp=timestamp;}frames++;
                                if(modeKeys.isEmpty())for(CaptureResult.Key<?> key:result.getKeys())if(key.getName().contains("current_mode")||key.getName().contains("BinningFactorUsed")||key.getName().contains("modetype"))modeKeys.add(key);
                                JSONObject mode=new JSONObject();for(CaptureResult.Key key:modeKeys){Object value=result.get(key);mode.put(key.getName(),value instanceof int[]?Arrays.toString((int[])value):String.valueOf(value));}
                                report.put("sensorMode",mode);report.put("rollingShutterSkewNs",result.get(CaptureResult.SENSOR_ROLLING_SHUTTER_SKEW));report.put("frameDurationNs",result.get(CaptureResult.SENSOR_FRAME_DURATION));report.put("crop",String.valueOf(result.get(CaptureResult.SCALER_CROP_REGION)));
                            }catch(Exception ignored){}}
                        },worker);
                        worker.postDelayed(()->{if(!finished)try{encoder.begin();}catch(Exception e){finishProbe(e);}},1200);
                        worker.postDelayed(()->finishProbe(null),4700);
                    }catch(Exception e){finishProbe(e);}}
                    @Override public void onConfigureFailed(CameraCaptureSession failed){failed.close();finishProbe(new IllegalStateException("direct encoder configuration rejected"));}
                });
                config.setSessionParameters(request.build());config.setColorSpace(dynamic==0?ColorSpace.Named.SRGB:ColorSpace.Named.BT2020_HLG);camera.createCaptureSession(config);
            }catch(Exception e){finishProbe(e);}}
            @Override public void onDisconnected(CameraDevice device){device.close();finishProbe(new IllegalStateException("camera disconnected"));}
            @Override public void onError(CameraDevice device,int code){device.close();finishProbe(new IllegalStateException("camera error "+code));}
        },worker);
        worker.postDelayed(()->finishProbe(new IllegalStateException("probe timeout")),11000);
    }catch(Exception e){finishProbe(e);}}
    private void finishProbe(Exception error){
        if(finished)return;finished=true;
        try{if(session!=null)session.stopRepeating();}catch(Exception ignored){}
        try{if(session!=null)session.close();}catch(Exception ignored){}
        try{if(camera!=null)camera.close();}catch(Exception ignored){}
        try{if(encoder!=null){if(error==null)report.put("encoding",encoder.finish());else encoder.release();}}catch(Exception e){error=e;}
        try{if(fd!=null)fd.close();}catch(Exception ignored){}
        try{report.put("frames",frames);report.put("captureFps",lastTimestamp>firstTimestamp?(frames-1)*1e9/(lastTimestamp-firstTimestamp):0);if(error!=null)report.put("error",error.toString());
            try(FileOutputStream file=new FileOutputStream(new File(getExternalFilesDir(null),(name==null?"direct-error":name)+".json"))){file.write(report.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));}
        }catch(Exception ignored){}
        runOnUiThread(()->finish());thread.quitSafely();
    }
    @Override public void onStop(){super.onStop();if(worker!=null&&!finished)worker.post(()->finishProbe(new IllegalStateException("left foreground")));}
}
