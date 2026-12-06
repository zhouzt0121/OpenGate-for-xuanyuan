package cn.opengatelab.camera;
import android.app.*;import android.os.*;import android.media.*;import android.hardware.camera2.*;import android.hardware.camera2.params.*;import android.view.*;import android.widget.*;import android.util.*;import org.json.*;import java.io.*;import java.util.*;
/** Bounded engineering-only video probe. Never changes normal recording or preferences. */
public class LoficPipelineProbeActivity extends Activity {
 HandlerThread thread;Handler worker;CameraDevice camera;CameraCaptureSession session;
 ImageReader preview,jpeg;MediaCodec codec;Surface video;MediaMuxer muxer;MediaFormat pendingFormat;
 boolean done,armed,writing,stockHdr,stockSurface,texturePreview,snapshotRequested;HdrRouter monitor;Surface previewSurface;int frames,encodedFrames,skippedPackets,track=-1,value,operation,warmupMs,recordMs,noiseMode;
 long firstSensor=-1,lastSensor=-1,minimumPts=Long.MAX_VALUE,firstPts=-1,lastPts=-1,firstCodecPts=-1,lastCodecPts=-1;
 JSONObject report=new JSONObject();JSONArray timeline=new JSONArray();String name;
 public void onCreate(Bundle state){super.onCreate(state);getWindow().addFlags(128);TextView label=new TextView(this);label.setText("原生成像短录检查\n结束后自动关闭");setContentView(label);
  noiseMode=getIntent().getIntExtra("noiseMode",1);value=getIntent().getIntExtra("lofic",1);operation=getIntent().getIntExtra("operation",32772);stockHdr=getIntent().getBooleanExtra("stockHdr",false);stockSurface=getIntent().getBooleanExtra("stockSurface",false);texturePreview=getIntent().getBooleanExtra("texturePreview",false);
  warmupMs=Math.max(0,Math.min(3000,getIntent().getIntExtra("warmupMs",2000)));recordMs=Math.max(1500,Math.min(5000,getIntent().getIntExtra("recordMs",4000)));
  String tag=getIntent().getStringExtra("tag");if(tag==null||!tag.matches("[a-zA-Z0-9_-]{1,40}"))tag="bounded";name="lofic-pipeline-"+tag+".json";
  thread=new HandlerThread("NativeVideoProbe");thread.start();worker=new Handler(thread.getLooper());worker.post(()->{try{startProbe();}catch(Exception error){finishProbe(error);}});
 }
 void startProbe()throws Exception{
  if(noiseMode!=1)throw new IllegalArgumentException("此原生组合的高质量降噪已实测失败，试验停用");
  if(!"pandora".equals(Build.DEVICE)||!"OS4.0.5.0.XBLCNXM".equals(Build.VERSION.INCREMENTAL))throw new IllegalArgumentException("设备或系统未验证");
  if(getIntent().getIntExtra("width",3840)!=3840||getIntent().getBooleanExtra("hdr",false)||getIntent().getBooleanExtra("pqDolby",false)||getIntent().getBooleanExtra("nativeCodec",false))throw new IllegalArgumentException("此前不兼容、标记错误或引发镜头错误的组合已停用");
  if((operation!=32772&&operation!=32804)||getIntent().getIntExtra("fps",30)!=30||!getIntent().getBooleanExtra("dolbySurface",false)||!getIntent().getBooleanExtra("videoHlg",false))throw new IllegalArgumentException("本轮仅检查主摄4K30杜比三路组合");
  if(stockSurface&&!stockHdr)throw new IllegalArgumentException("STANDARD视频输出只有在已观察到的HDRVideoMode1组合中允许检查");
  report.put("noiseReductionRequested",noiseMode);report.put("videoProfile",stockSurface?1:2);report.put("texturePreview",texturePreview);report.put("loficRequest",value);report.put("operation",operation);report.put("stockHdrVideoModeRequested",stockHdr);report.put("width",3840);report.put("height",2160);report.put("targetFps",30);report.put("warmupMs",warmupMs);report.put("recordMs",recordMs);report.put("nativeColorParityVerified",false);
  report.put("topology","1920x1080 PRIVATE preview + 3840x2160 codec + STANDARD unused JPEG");
  if(texturePreview){monitor=new HdrRouter(null,1920,1080,true);monitor.select(0);monitor.enable();previewSurface=monitor.input(0);}else{preview=ImageReader.newInstance(1920,1080,34,3);preview.setOnImageAvailableListener(r->{try(Image image=r.acquireLatestImage()){if(image!=null){report.put("previewDataspace",image.getDataSpace());android.hardware.HardwareBuffer hardware=image.getHardwareBuffer();if(hardware!=null){report.put("previewHardwareFormat",hardware.getFormat());hardware.close();}}}catch(Exception ignored){}},worker);previewSurface=preview.getSurface();}
  jpeg=ImageReader.newInstance(3840,2160,256,2);MediaFormat format=VideoEncoder.format(3840,2160,30,80000000,VideoEncoder.DOLBY);boolean nativeCodec=getIntent().getBooleanExtra("nativeCodec",false);if(nativeCodec)format.removeKey("feature-"+MediaCodecInfo.CodecCapabilities.FEATURE_HdrEditing);report.put("hdrEditingFeatureRequested",!nativeCodec);String selected=VideoEncoder.findEncoder(format);if(selected==null)throw new IllegalStateException("没有支持此格式的编码器");
  codec=MediaCodec.createByCodecName(selected);codec.configure(format,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);report.put("encoderName",codec.getName());report.put("encoderInputBefore",codec.getInputFormat().toString());video=codec.createInputSurface();muxer=new MediaMuxer(new File(getExternalFilesDir(null),name.replace(".json",".mp4")).getAbsolutePath(),0);muxer.setOrientationHint(90);codec.start();worker.post(drain);
  CameraManager manager=(CameraManager)getSystemService(CAMERA_SERVICE);int[] modes=manager.getCameraCharacteristics("2").get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES);boolean noiseSupported=false;if(modes!=null)for(int mode:modes)if(mode==noiseMode)noiseSupported=true;if(!noiseSupported)throw new IllegalArgumentException("系统未声明所选降噪模式");
  if(stockHdr){boolean available=false;for(CaptureRequest.Key<?> k:manager.getCameraCharacteristics("2").getAvailableCaptureRequestKeys())if("org.codeaurora.qcamera3.sessionParameters.HDRVideoMode".equals(k.getName()))available=true;if(!available)throw new IllegalArgumentException("系统未声明HDRVideoMode参数");}
  manager.openCamera("2",new CameraDevice.StateCallback(){public void onOpened(CameraDevice c){if(done){c.close();return;}camera=c;configure();}public void onDisconnected(CameraDevice c){finishProbe(new Exception("disconnected"));}public void onError(CameraDevice c,int error){finishProbe(new Exception("camera "+error));}},worker);
  worker.postDelayed(()->finishProbe(new Exception("bounded timeout")),12000);
 }
 void configure(){try{
  CaptureRequest.Builder request=camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);request.addTarget(previewSurface);request.addTarget(video);request.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,new Range<>(30,30));request.set(CaptureRequest.NOISE_REDUCTION_MODE,noiseMode);request.set(CaptureRequest.CONTROL_AF_MODE,3);request.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,0);request.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,0);request.set(CaptureRequest.SCALER_ROTATE_AND_CROP,0);if(value>=0)request.set(new CaptureRequest.Key<Integer>(LoficControl.NAME,Integer.class),value);
  // Exact key/type/value observed in this ROM's stock Pro Dolby request. No identity spoofing.
  if(stockHdr)request.set(new CaptureRequest.Key<Integer>("org.codeaurora.qcamera3.sessionParameters.HDRVideoMode",Integer.class),1);
  ArrayList<OutputConfiguration> outputs=new ArrayList<>();outputs.add(new OutputConfiguration(previewSurface));OutputConfiguration encoded=new OutputConfiguration(video);encoded.setDynamicRangeProfile(stockSurface?1:2);outputs.add(encoded);outputs.add(new OutputConfiguration(jpeg.getSurface()));
  SessionConfiguration config=new SessionConfiguration(operation,outputs,r->worker.post(r),new CameraCaptureSession.StateCallback(){public void onConfigured(CameraCaptureSession s){if(done){s.close();return;}session=s;try{s.setRepeatingRequest(request.build(),new CameraCaptureSession.CaptureCallback(){public void onCaptureCompleted(CameraCaptureSession s,CaptureRequest q,TotalCaptureResult result){capture(result);}},worker);}catch(Exception error){finishProbe(error);}}public void onConfigureFailed(CameraCaptureSession s){s.close();finishProbe(new Exception("three-stream configuration rejected"));}});config.setSessionParameters(request.build());camera.createCaptureSession(config);
 }catch(Exception error){finishProbe(error);}}
 void capture(TotalCaptureResult result){if(done)return;try{
  Long timestamp=result.get(CaptureResult.SENSOR_TIMESTAMP);if(timestamp==null)throw new IllegalStateException("无传感器时间戳");long now=timestamp;if(firstSensor<0)firstSensor=now;lastSensor=now;frames++;
  JSONObject row=new JSONObject();row.put("frame",frames);row.put("sensorTimestampNs",now);row.put("elapsedMs",(now-firstSensor)/1000000.0);row.put("noiseReductionModeActual",result.get(CaptureResult.NOISE_REDUCTION_MODE));row.put("aeState",result.get(CaptureResult.CONTROL_AE_STATE));row.put("awbState",result.get(CaptureResult.CONTROL_AWB_STATE));row.put("iso",result.get(CaptureResult.SENSOR_SENSITIVITY));row.put("exposureNs",result.get(CaptureResult.SENSOR_EXPOSURE_TIME));LoficControl.result(result,row);timeline.put(row);
  if(frames==1)report.put("firstResult",Diagnostics.metadata(result));
  if(monitor!=null&&!snapshotRequested&&(now-firstSensor)/1000000>=warmupMs+1000){snapshotRequested=true;monitor.colorSnapshot(frame->{try{String file=name.replace(".json","-preview.rgba");try(FileOutputStream out=new FileOutputStream(new File(getExternalFilesDir(null),file))){out.write(frame.rgba);}JSONObject snapshot=new JSONObject();snapshot.put("file",file);snapshot.put("width",frame.width);snapshot.put("height",frame.height);snapshot.put("timestamp",frame.timestamp);snapshot.put("source","separate preview stream before encoder; HLG RGB quantized to 8 bits for inspection");synchronized(report){report.put("previewSnapshot",snapshot);}}catch(Exception error){try{synchronized(report){report.put("previewSnapshotError",error.toString());}}catch(Exception ignored){}}});}
  if(!armed&&(now-firstSensor)/1000000>=warmupMs){armed=true;Bundle sync=new Bundle();sync.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME,0);codec.setParameters(sync);report.put("armedSensorTimestampNs",now);}
  if((now-firstSensor)/1000000>=warmupMs+recordMs){report.put("request",Diagnostics.metadata(result.getRequest()));report.put("result",Diagnostics.metadata(result));report.put("encoderInputAfter",codec.getInputFormat().toString());finishProbe(null);}
 }catch(Exception error){finishProbe(error);}}
 void drainCodec(long timeout)throws Exception{
  MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();int i=codec.dequeueOutputBuffer(info,timeout);
  if(i==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){pendingFormat=codec.getOutputFormat();report.put("encoderFormat",pendingFormat.toString());return;}if(i<0)return;
  try{if(info.size<=0||(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)!=0)return;
   if(firstCodecPts<0){firstCodecPts=info.presentationTimeUs;minimumPts=firstCodecPts+warmupMs*1000L;}lastCodecPts=info.presentationTimeUs;
   if(!armed||info.presentationTimeUs<minimumPts){skippedPackets++;return;}
   if(!writing){if((info.flags&MediaCodec.BUFFER_FLAG_KEY_FRAME)==0||pendingFormat==null){skippedPackets++;return;}if(pendingFormat.getInteger(MediaFormat.KEY_COLOR_TRANSFER)!=MediaFormat.COLOR_TRANSFER_HLG)throw new IllegalStateException("保存前检查失败：实际编码传递函数不是HLG，排除此对照");track=muxer.addTrack(pendingFormat);muxer.start();writing=true;firstPts=info.presentationTimeUs;}
   lastPts=info.presentationTimeUs;info.presentationTimeUs-=firstPts;muxer.writeSampleData(track,codec.getOutputBuffer(i),info);encodedFrames++;
  }finally{codec.releaseOutputBuffer(i,false);}
 }
 Runnable drain=new Runnable(){public void run(){if(done||codec==null)return;try{for(int n=0;n<8;n++)drainCodec(0);}catch(Exception error){finishProbe(error);return;}worker.postDelayed(this,10);}};
 void finishProbe(Exception error){if(done)return;done=true;
  try{if(session!=null)session.stopRepeating();}catch(Exception ignored){}try{if(session!=null)session.close();}catch(Exception ignored){}try{if(camera!=null)camera.close();}catch(Exception ignored){}
  try{if(codec!=null){codec.signalEndOfInputStream();for(int n=0;n<40;n++)drainCodec(10000);}}catch(Exception ignored){}try{if(codec!=null){codec.stop();codec.release();}}catch(Exception ignored){}try{if(muxer!=null){if(writing)muxer.stop();muxer.release();}}catch(Exception ignored){}
  try{if(monitor!=null){report.put("monitorInput",monitor.report());monitor.release();}if(video!=null)video.release();if(preview!=null)preview.close();if(jpeg!=null)jpeg.close();}catch(Exception ignored){}
  try{report.put("frames",frames);report.put("encodedFrames",encodedFrames);report.put("excludedWarmupPackets",skippedPackets);report.put("fps",lastSensor>firstSensor?(frames-1)*1e9/(lastSensor-firstSensor):0);report.put("firstCodecPtsUs",firstCodecPts);report.put("lastCodecPtsUs",lastCodecPts);report.put("encodedFirstPtsUs",firstPts);report.put("encodedLastPtsUs",lastPts);report.put("codecClockAndSensorClockCompared",false);if(error==null&&encodedFrames<30)error=new Exception("编码有效帧不足，不能作为成像对照");report.put("timeline",timeline);if(error!=null)report.put("error",error.toString());try(FileOutputStream out=new FileOutputStream(new File(getExternalFilesDir(null),name))){out.write(report.toString(2).getBytes("UTF-8"));}}catch(Exception ignored){}
  runOnUiThread(()->finish());thread.quitSafely();
 }
 public void onStop(){super.onStop();if(worker!=null&&!done)worker.post(()->finishProbe(new Exception("left foreground")));}
}
